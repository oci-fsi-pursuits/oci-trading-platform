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

    private static final String COINBASE_WS_URL = "wss://advanced-trade-ws.coinbase.com";

    public static void main(String[] args) throws Exception {
        String exchangeHost = null;
        boolean embedded = false;
        double ratePerSec = 50.0;
        String cdpKeyFile = System.getenv("COINBASE_CDP_KEY_FILE");

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--exchange-host" -> exchangeHost = args[++i];
                case "--embedded" -> embedded = true;
                case "--rate" -> ratePerSec = Double.parseDouble(args[++i]);
                case "--cdp-key-file" -> cdpKeyFile = args[++i];
            }
        }

        if (cdpKeyFile == null) {
            System.err.println("ERROR: CDP key file required.");
            System.err.println("  --cdp-key-file <path/to/cdp_api_key.json>");
            System.err.println("  or set COINBASE_CDP_KEY_FILE env var");
            System.exit(1);
        }

        CdpKey cdpKey = loadCdpKey(cdpKeyFile);
        boolean useUdp = exchangeHost != null;

        System.out.println("=== Coinbase Live Feed ===");
        System.out.println("Mode:       " + (useUdp ? "UDP → " + exchangeHost : "IPC (co-located)"));
        System.out.println("Rate:       " + ratePerSec + " orders/sec");
        System.out.println("CDP Key:    " + cdpKey.id.substring(0, 8) + "...");
        System.out.println("Coinbase:   " + COINBASE_WS_URL);
        System.out.println();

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
            System.out.println("MediaDriver launched: " + driverCtx.aeronDirectoryName());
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

        System.out.println("Waiting for Aeron publication to connect...");
        long deadline = System.currentTimeMillis() + 30_000;
        while (!orderPub.isConnected() && System.currentTimeMillis() < deadline) {
            Thread.onSpinWait();
        }

        if (!orderPub.isConnected()) {
            System.err.println("ERROR: Publication did not connect within 30s");
            System.exit(1);
        }
        System.out.println("Aeron publication connected.");

        OrderEncoder encoder = new OrderEncoder(orderPub);
        LiveFeedPublisher feedPublisher = new LiveFeedPublisher(encoder, ratePerSec);

        CoinbaseFeedClient feedClient = new CoinbaseFeedClient(
                COINBASE_WS_URL,
                new String[]{"BTC-USD", "ETH-USD"},
                feedPublisher,
                cdpKey.id,
                cdpKey.privateKey
        );

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("\nShutting down...");
            feedClient.close();
            feedPublisher.stop();
            aeron.close();
            if (driver != null) {
                driver.close();
            }
        }));

        feedClient.connect();

        // Keep main thread alive — feed publisher runs on its own timer thread
        Thread.currentThread().join();
    }

    private static CdpKey loadCdpKey(String path) throws IOException {
        String json = Files.readString(Path.of(path));
        JsonObject obj = new Gson().fromJson(json, JsonObject.class);

        String id = obj.get("id").getAsString();
        String privateKey = obj.get("privateKey").getAsString();

        System.out.println("Loaded CDP key: " + id);
        return new CdpKey(id, privateKey);
    }

    private record CdpKey(String id, String privateKey) {}
}
