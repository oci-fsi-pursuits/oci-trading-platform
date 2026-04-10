package exchange.gateway;

import exchange.common.AeronChannels;
import exchange.engine.MatchingEngine;
import io.aeron.Aeron;
import io.aeron.Publication;
import io.aeron.Subscription;
import io.aeron.driver.MediaDriver;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

/**
 * Main entry point for the exchange process. Starts:
 * - Embedded Aeron media driver
 * - Matching engine
 * - Order dispatcher (Aeron → engine)
 * - Execution report publisher (engine → Aeron)
 *
 * Listens for orders on both IPC (co-located ws-bridge) and UDP (remote loadgen).
 * Publishes exec reports on both IPC and UDP.
 * Market data is IPC-only (ws-bridge is co-located).
 */
public final class ExchangeMain {

    private static final AtomicBoolean RUNNING = new AtomicBoolean(true);

    public static void main(String[] args) {
        System.out.println("Machu Picchu Exchange starting...");

        Runtime.getRuntime().addShutdownHook(new Thread(() -> RUNNING.set(false)));

        String remoteHost = getStringArg(args, "--remote-host", null);
        if (remoteHost == null) {
            remoteHost = System.getProperty("exchange.remote.host");
        }

        System.out.println("Aeron directory: " + AeronChannels.AERON_DIR);
        if (remoteHost != null) {
            System.out.println("UDP enabled — remote host: " + remoteHost);
        }

        MediaDriver.Context driverCtx = new MediaDriver.Context()
                .aeronDirectoryName(AeronChannels.AERON_DIR)
                .dirDeleteOnStart(true)
                .dirDeleteOnShutdown(true);

        @SuppressWarnings("try")
        MediaDriver driver = MediaDriver.launchEmbedded(driverCtx);
        try (driver) {
            Aeron.Context aeronCtx = new Aeron.Context()
                    .aeronDirectoryName(AeronChannels.AERON_DIR);

            try (Aeron aeron = Aeron.connect(aeronCtx)) {
                // IPC publications (ws-bridge, co-located consumers)
                Publication execPubIpc = aeron.addPublication(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_EXEC_OUT);
                Publication mdPub = aeron.addPublication(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_MARKET_DATA);

                // IPC subscription for orders (from co-located ws-bridge or local processes)
                Subscription orderSubIpc = aeron.addSubscription(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_ORDER_IN);

                // UDP channels for remote load generator
                Publication execPubUdp = null;
                Subscription orderSubUdp = null;
                if (remoteHost != null) {
                    orderSubUdp = aeron.addSubscription(
                            AeronChannels.udpSubscription(AeronChannels.UDP_PORT_ORDER_IN),
                            AeronChannels.STREAM_ORDER_IN);

                    execPubUdp = aeron.addPublication(
                            AeronChannels.udpPublication(remoteHost, AeronChannels.UDP_PORT_EXEC_OUT),
                            AeronChannels.STREAM_EXEC_OUT);
                }

                // Two-phase init to resolve engine↔publisher circular reference
                MatchingEngine[] engineHolder = new MatchingEngine[1];
                ExecutionReportPublisher publisher = new ExecutionReportPublisher(
                        execPubIpc, execPubUdp, mdPub,
                        symbol -> engineHolder[0].book(symbol));
                MatchingEngine engine = new MatchingEngine(publisher);
                engineHolder[0] = engine;

                OrderDispatcher dispatcher = new OrderDispatcher(engine);

                System.out.println("Exchange ready. Polling for orders...");

                while (RUNNING.get()) {
                    int fragments = orderSubIpc.poll(dispatcher, 100);
                    if (orderSubUdp != null) {
                        fragments += orderSubUdp.poll(dispatcher, 100);
                    }
                    if (fragments == 0) {
                        LockSupport.parkNanos(1_000);
                    }
                }

                System.out.println("Exchange shutting down.");
            }
        }
    }

    private static String getStringArg(String[] args, String name, String defaultValue) {
        for (int i = 0; i < args.length - 1; i++) {
            if (name.equals(args[i])) {
                return args[i + 1];
            }
        }
        return defaultValue;
    }
}
