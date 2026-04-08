package exchange.wsbridge;

import exchange.common.AeronChannels;
import io.aeron.Aeron;
import io.aeron.Subscription;
import io.aeron.driver.MediaDriver;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.websocket.server.WebSocketUpgradeHandler;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * WS Bridge main: connects Aeron subscriptions to a WebSocket server.
 *
 * Subscribes to:
 * - Stream 1002 (exec reports) via IPC
 * - Stream 1003 (market data) via IPC
 *
 * Serves WebSocket on port 8080 at /ws.
 * Dashboard connects here for real-time data.
 */
public final class WsBridgeMain {

    private static final int WS_PORT = 8080;
    private static final AtomicBoolean RUNNING = new AtomicBoolean(true);

    public static void main(String[] args) throws Exception {
        int port = getIntArg(args, "--port", WS_PORT);
        System.out.printf("WS Bridge starting on port %d...%n", port);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> RUNNING.set(false)));

        // Jetty WebSocket server
        Server server = new Server();
        ServerConnector connector = new ServerConnector(server);
        connector.setPort(port);
        server.addConnector(connector);

        WebSocketUpgradeHandler wsHandler = WebSocketUpgradeHandler.from(server, container -> {
            container.addMapping("/ws", (req, resp, cb) -> new WebSocketBroadcaster());
        });
        server.setHandler(wsHandler);
        server.start();
        System.out.println("WebSocket server ready at ws://localhost:" + port + "/ws");

        // Throttled broadcaster: buffers market data at 60fps
        ThrottledBroadcaster throttle = new ThrottledBroadcaster();
        Thread throttleThread = new Thread(throttle, "ws-throttle");
        throttleThread.setDaemon(true);
        throttleThread.start();

        // Aeron subscriptions
        MediaDriver.Context driverCtx = new MediaDriver.Context()
                .dirDeleteOnStart(true)
                .dirDeleteOnShutdown(true);

        try (MediaDriver driver = MediaDriver.launchEmbedded(driverCtx)) {
            Aeron.Context aeronCtx = new Aeron.Context()
                    .aeronDirectoryName(driver.aeronDirectoryName());

            try (Aeron aeron = Aeron.connect(aeronCtx)) {
                Subscription execSub = aeron.addSubscription(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_EXEC_OUT);
                Subscription mdSub = aeron.addSubscription(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_MARKET_DATA);

                MarketDataDecoder decoder = new MarketDataDecoder(throttle::accept);

                System.out.println("Polling Aeron streams...");
                while (RUNNING.get()) {
                    int fragments = 0;
                    fragments += mdSub.poll(decoder, 100);
                    fragments += execSub.poll(decoder, 100);
                    if (fragments == 0) {
                        Thread.onSpinWait();
                    }
                }
            }
        } finally {
            throttle.stop();
            server.stop();
        }
    }

    private static int getIntArg(String[] args, String name, int defaultValue) {
        for (int i = 0; i < args.length - 1; i++) {
            if (name.equals(args[i])) {
                return Integer.parseInt(args[i + 1]);
            }
        }
        return defaultValue;
    }
}
