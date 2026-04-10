package exchange.feed;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import jakarta.websocket.*;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * WebSocket client for the Coinbase Advanced Trade WebSocket API.
 * Subscribes to the ticker channel for live price updates.
 *
 * Uses CDP (Coinbase Developer Platform) API key authentication with JWT.
 * CDP keys use Ed25519 (EdDSA) signing — Java 21 native support, no extra deps.
 *
 * Reconnects with exponential backoff on disconnect per design doc requirements.
 */
@ClientEndpoint
public final class CoinbaseFeedClient {

    private static final System.Logger LOG = System.getLogger(CoinbaseFeedClient.class.getName());
    private static final int MAX_RECONNECT_DELAY_MS = 30_000;
    private static final Gson GSON = new Gson();
    private static final Base64.Encoder BASE64URL = Base64.getUrlEncoder().withoutPadding();

    private final String wsUrl;
    private final String[] productIds;
    private final LiveFeedPublisher publisher;
    private final String keyId;
    private final PrivateKey edKey;
    private final ScheduledExecutorService reconnectExecutor =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "coinbase-reconnect");
                t.setDaemon(true);
                return t;
            });

    private Session session;
    private int reconnectAttempts;
    private volatile boolean running = true;

    public CoinbaseFeedClient(String wsUrl, String[] productIds,
                              LiveFeedPublisher publisher,
                              String keyId, String privateKeyBase64) throws Exception {
        this.wsUrl = wsUrl;
        this.productIds = productIds;
        this.publisher = publisher;
        this.keyId = keyId;
        this.edKey = buildEd25519Key(Base64.getDecoder().decode(privateKeyBase64));
    }

    public void connect() {
        try {
            WebSocketContainer container = ContainerProvider.getWebSocketContainer();
            container.setDefaultMaxTextMessageBufferSize(65_536);
            session = container.connectToServer(this, URI.create(wsUrl));
            LOG.log(System.Logger.Level.INFO, "Connected to Coinbase WebSocket");
        } catch (Exception e) {
            LOG.log(System.Logger.Level.ERROR, "Failed to connect to Coinbase: {0}", e.getMessage());
            scheduleReconnect();
        }
    }

    @OnOpen
    public void onOpen(Session session) {
        reconnectAttempts = 0;
        LOG.log(System.Logger.Level.INFO, "Coinbase WS open, subscribing to ticker...");

        String jwt = generateJwt();
        if (jwt == null) {
            LOG.log(System.Logger.Level.ERROR, "Failed to generate JWT — cannot subscribe");
            return;
        }

        JsonObject subscribe = new JsonObject();
        subscribe.addProperty("type", "subscribe");
        subscribe.addProperty("channel", "ticker");

        JsonArray products = new JsonArray();
        for (String productId : productIds) {
            products.add(productId);
        }
        subscribe.add("product_ids", products);
        subscribe.addProperty("jwt", jwt);

        try {
            String msg = GSON.toJson(subscribe);
            session.getBasicRemote().sendText(msg);
            LOG.log(System.Logger.Level.INFO, "Subscribed to: {0}", String.join(", ", productIds));
        } catch (IOException e) {
            LOG.log(System.Logger.Level.ERROR, "Failed to send subscribe: {0}", e.getMessage());
        }
    }

    @OnMessage
    public void onMessage(String message) {
        try {
            JsonObject json = GSON.fromJson(message, JsonObject.class);
            String channel = json.has("channel") ? json.get("channel").getAsString() : "";
            String type = json.has("type") ? json.get("type").getAsString() : "";

            if ("ticker".equals(channel)) {
                JsonArray events = json.getAsJsonArray("events");
                if (events == null) return;

                for (var event : events) {
                    JsonObject evt = event.getAsJsonObject();
                    JsonArray tickers = evt.getAsJsonArray("tickers");
                    if (tickers == null) continue;

                    for (var ticker : tickers) {
                        JsonObject tick = ticker.getAsJsonObject();
                        String productId = tick.get("product_id").getAsString();
                        String priceStr = tick.get("price").getAsString();
                        double price = Double.parseDouble(priceStr);

                        publisher.onPrice(productId, price);
                    }
                }
            } else if ("subscriptions".equals(channel)) {
                LOG.log(System.Logger.Level.INFO, "Coinbase subscription confirmed");
            } else if ("error".equals(type)) {
                String msg = json.has("message") ? json.get("message").getAsString() : "unknown";
                String reason = json.has("reason") ? json.get("reason").getAsString() : "";
                LOG.log(System.Logger.Level.ERROR, "Coinbase error: {0} reason={1}", msg, reason);
            }
        } catch (Exception e) {
            LOG.log(System.Logger.Level.WARNING, "Error parsing Coinbase message: {0}", e.getMessage());
        }
    }

    @OnClose
    public void onClose(Session session, CloseReason reason) {
        LOG.log(System.Logger.Level.INFO, "Coinbase WS closed: {0}", reason);
        if (running) {
            scheduleReconnect();
        }
    }

    @OnError
    public void onError(Session session, Throwable error) {
        LOG.log(System.Logger.Level.ERROR, "Coinbase WS error: {0}", error.getMessage());
        if (running) {
            scheduleReconnect();
        }
    }

    /**
     * Generate a JWT for Coinbase CDP WebSocket authentication.
     * Hand-crafted JWT with Ed25519 signing using Java 21 native EdDSA.
     */
    private String generateJwt() {
        try {
            long now = System.currentTimeMillis() / 1000;

            byte[] nonce = new byte[16];
            ThreadLocalRandom.current().nextBytes(nonce);
            String nonceHex = HexFormat.of().formatHex(nonce);

            // Header: {"alg":"EdDSA","kid":"<keyId>","nonce":"<hex>","typ":"JWT"}
            String header = GSON.toJson(new java.util.LinkedHashMap<>() {{
                put("alg", "EdDSA");
                put("kid", keyId);
                put("nonce", nonceHex);
                put("typ", "JWT");
            }});

            // Payload
            String payload = GSON.toJson(new java.util.LinkedHashMap<>() {{
                put("sub", keyId);
                put("iss", "cdp");
                put("aud", new String[]{"cdp_service"});
                put("nbf", now);
                put("exp", now + 120);
            }});

            String headerB64 = BASE64URL.encodeToString(header.getBytes(StandardCharsets.UTF_8));
            String payloadB64 = BASE64URL.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
            String signingInput = headerB64 + "." + payloadB64;

            Signature signer = Signature.getInstance("Ed25519");
            signer.initSign(edKey);
            signer.update(signingInput.getBytes(StandardCharsets.UTF_8));
            byte[] sig = signer.sign();

            return signingInput + "." + BASE64URL.encodeToString(sig);
        } catch (Exception e) {
            LOG.log(System.Logger.Level.ERROR, "JWT generation failed", e);
            return null;
        }
    }

    /**
     * Build an Ed25519 private key from raw 64-byte CDP key material.
     * Format: 32 bytes seed + 32 bytes public key.
     */
    private static PrivateKey buildEd25519Key(byte[] rawKey) throws Exception {
        byte[] seed = Arrays.copyOf(rawKey, 32);

        // Wrap raw 32-byte seed in PKCS#8 DER for Ed25519
        // RFC 8410: OID 1.3.101.112
        byte[] pkcs8Header = {
                0x30, 0x2e,                         // SEQUENCE (46 bytes)
                0x02, 0x01, 0x00,                   // INTEGER 0 (version)
                0x30, 0x05,                         // SEQUENCE (5 bytes)
                0x06, 0x03, 0x2b, 0x65, 0x70,       // OID 1.3.101.112 (Ed25519)
                0x04, 0x22,                         // OCTET STRING (34 bytes)
                0x04, 0x20                          // OCTET STRING (32 bytes) — the seed
        };

        byte[] pkcs8 = new byte[pkcs8Header.length + 32];
        System.arraycopy(pkcs8Header, 0, pkcs8, 0, pkcs8Header.length);
        System.arraycopy(seed, 0, pkcs8, pkcs8Header.length, 32);

        KeyFactory kf = KeyFactory.getInstance("Ed25519");
        return kf.generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
    }

    private void scheduleReconnect() {
        if (!running) return;

        int delayMs = Math.min(1000 * (1 << reconnectAttempts), MAX_RECONNECT_DELAY_MS);
        reconnectAttempts++;
        LOG.log(System.Logger.Level.INFO, "Reconnecting in {0}ms (attempt {1})...", delayMs, reconnectAttempts);

        reconnectExecutor.schedule(this::connect, delayMs, TimeUnit.MILLISECONDS);
    }

    public void close() {
        running = false;
        reconnectExecutor.shutdownNow();
        if (session != null && session.isOpen()) {
            try {
                session.close();
            } catch (IOException e) {
                // shutting down
            }
        }
    }
}
