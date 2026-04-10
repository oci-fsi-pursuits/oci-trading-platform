package exchange.feed;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import exchange.common.AeronChannels;
import exchange.gateway.OrderEncoder;
import io.aeron.Aeron;
import io.aeron.Publication;
import io.aeron.driver.MediaDriver;
import io.aeron.driver.ThreadingMode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Connects to the Coinbase Advanced Trade WebSocket API and converts
 * live market data into orders published to the exchange via Aeron.
 *
 * Modes:
 *   (default)              : co-located with exchange, uses IPC
 *   --embedded             : co-located, launches own embedded media driver
 *   --exchange-host <ip>   : remote mode, uses UDP
 *
 * Authentication (required):
 *   --cdp-key-file <path>  : path to CDP API key JSON (has "id" + "privateKey")
 *   or env COINBASE_CDP_KEY_FILE
 *
 * The feed generates limit orders around the live mid price, creating
 * a realistic order book that tracks real crypto markets.
 */
public final class MarketDataFeedMain {

    private static final System.Logger LOG = System.getLogger(MarketDataFeedMain.class.getName());
    private static final String COINBASE_WS_URL = "wss://advanced-trade-ws.coinbase.com";

    public static void main(String[] args) throws Exception {
        String exchangeHost = null;
        boolean embedded = false;
        double ratePerSec = 50.0;
        String cdpKeyFile = System.getenv("COINBASE_CDP_KEY_FILE");
        String wsUrl = COINBASE_WS_URL;
        String productIdsCsv = null;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--exchange-host" -> exchangeHost = args[++i];
                case "--embedded" -> embedded = true;
                case "--rate" -> ratePerSec = Double.parseDouble(args[++i]);
                case "--cdp-key-file" -> cdpKeyFile = args[++i];
                case "--ws-url" -> wsUrl = args[++i];
                case "--products" -> productIdsCsv = args[++i];
            }
        }

        String[] productIds = productIdsCsv != null
                ? productIdsCsv.split(",")
                : new String[]{"BTC-USD", "ETH-USD"};

        if (cdpKeyFile == null) {
            LOG.log(System.Logger.Level.ERROR, "CDP key file required. Use --cdp-key-file <path> or set COINBASE_CDP_KEY_FILE env var");
            System.exit(1);
        }

        CdpKey cdpKey = loadCdpKey(cdpKeyFile);
        boolean useUdp = exchangeHost != null;

        LOG.log(System.Logger.Level.INFO, "=== Coinbase Live Feed ===");
        LOG.log(System.Logger.Level.INFO, "Mode:       {0}", useUdp ? "UDP -> " + exchangeHost : "IPC (co-located)");
        LOG.log(System.Logger.Level.INFO, "Rate:       {0} orders/sec", ratePerSec);
        LOG.log(System.Logger.Level.INFO, "CDP Key:    {0}...", cdpKey.id.substring(0, 8));
        LOG.log(System.Logger.Level.INFO, "Coinbase:   {0}", wsUrl);
        LOG.log(System.Logger.Level.INFO, "Products:   {0}", String.join(", ", productIds));

        final MediaDriver driver;

        if (useUdp || embedded) {
            MediaDriver.Context driverCtx = new MediaDriver.Context()
                    .aeronDirectoryName(useUdp
                            ? AeronChannels.AERON_DIR + "-feed"
                            : AeronChannels.AERON_DIR)
                    .threadingMode(ThreadingMode.SHARED)
                    .dirDeleteOnStart(true)
                    .dirDeleteOnShutdown(true);

            driver = MediaDriver.launch(driverCtx);
            LOG.log(System.Logger.Level.INFO, "MediaDriver launched: {0}", driverCtx.aeronDirectoryName());
        } else {
            driver = null;
        }

        Aeron.Context aeronCtx = new Aeron.Context()
                .aeronDirectoryName(useUdp
                        ? AeronChannels.AERON_DIR + "-feed"
                        : AeronChannels.AERON_DIR);

        Aeron aeron = Aeron.connect(aeronCtx);

        String channel = useUdp
                ? AeronChannels.udpPublication(exchangeHost, AeronChannels.UDP_PORT_ORDER_IN)
                : AeronChannels.IPC_CHANNEL;

        Publication orderPub = aeron.addPublication(channel, AeronChannels.STREAM_ORDER_IN);

        LOG.log(System.Logger.Level.INFO, "Waiting for Aeron publication to connect...");
        long deadline = System.currentTimeMillis() + 30_000;
        while (!orderPub.isConnected() && System.currentTimeMillis() < deadline) {
            Thread.onSpinWait();
        }

        if (!orderPub.isConnected()) {
            LOG.log(System.Logger.Level.ERROR, "Publication did not connect within 30s");
            System.exit(1);
        }
        LOG.log(System.Logger.Level.INFO, "Aeron publication connected.");

        OrderEncoder encoder = new OrderEncoder(orderPub);
        LiveFeedPublisher feedPublisher = new LiveFeedPublisher(encoder, ratePerSec);

        CoinbaseFeedClient feedClient = new CoinbaseFeedClient(
                wsUrl,
                productIds,
                feedPublisher,
                cdpKey.id,
                cdpKey.privateKey
        );

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            LOG.log(System.Logger.Level.INFO, "Shutting down...");
            feedClient.close();
            feedPublisher.stop();
            aeron.close();
            if (driver != null) {
                driver.close();
            }
        }));

        feedClient.connect();

        // Health check loop — log stats every 30s so operators know the feed is alive
        while (!Thread.currentThread().isInterrupted()) {
            try {
                Thread.sleep(30_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            LOG.log(System.Logger.Level.INFO,
                    "[health] orders_sent={0} backpressure_drops={1} pub_connected={2}",
                    feedPublisher.ordersSent(),
                    feedPublisher.backpressureCount(),
                    orderPub.isConnected());
        }
    }

    private static CdpKey loadCdpKey(String path) throws IOException {
        String json = Files.readString(Path.of(path));
        JsonObject obj = new Gson().fromJson(json, JsonObject.class);

        if (obj == null || !obj.has("id") || !obj.has("privateKey")) {
            throw new IllegalArgumentException(
                    "CDP key file must contain \"id\" and \"privateKey\" fields: " + path);
        }

        String id = obj.get("id").getAsString();
        String privateKey = obj.get("privateKey").getAsString();

        if (id.isBlank() || privateKey.isBlank()) {
            throw new IllegalArgumentException(
                    "CDP key file has empty \"id\" or \"privateKey\": " + path);
        }

        LOG.log(System.Logger.Level.INFO, "Loaded CDP key: {0}", id);
        return new CdpKey(id, privateKey);
    }

    private record CdpKey(String id, String privateKey) {}
}
