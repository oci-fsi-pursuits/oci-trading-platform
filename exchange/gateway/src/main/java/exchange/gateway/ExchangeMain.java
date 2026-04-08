package exchange.gateway;

import exchange.common.AeronChannels;
import exchange.engine.MatchingEngine;
import io.aeron.Aeron;
import io.aeron.Publication;
import io.aeron.Subscription;
import io.aeron.driver.MediaDriver;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Main entry point for the exchange process. Starts:
 * - Embedded Aeron media driver
 * - Matching engine
 * - Order dispatcher (Aeron → engine)
 * - Execution report publisher (engine → Aeron)
 *
 * Single-threaded engine loop: poll orders, process, publish results.
 */
public final class ExchangeMain {

    private static final AtomicBoolean RUNNING = new AtomicBoolean(true);

    public static void main(String[] args) {
        System.out.println("Machu Picchu Exchange starting...");

        Runtime.getRuntime().addShutdownHook(new Thread(() -> RUNNING.set(false)));

        System.out.println("Aeron directory: " + AeronChannels.AERON_DIR);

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
                Publication execPub = aeron.addPublication(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_EXEC_OUT);
                Publication mdPub = aeron.addPublication(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_MARKET_DATA);

                Subscription orderSub = aeron.addSubscription(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_ORDER_IN);

                // Two-phase init to resolve engine↔publisher circular reference
                MatchingEngine[] engineHolder = new MatchingEngine[1];
                ExecutionReportPublisher publisher = new ExecutionReportPublisher(
                        execPub, mdPub, symbol -> engineHolder[0].book(symbol));
                MatchingEngine engine = new MatchingEngine(publisher);
                engineHolder[0] = engine;

                OrderDispatcher dispatcher = new OrderDispatcher(engine);

                System.out.println("Exchange ready. Polling for orders...");

                while (RUNNING.get()) {
                    int fragments = orderSub.poll(dispatcher, 100);
                    if (fragments == 0) {
                        Thread.onSpinWait();
                    }
                }

                System.out.println("Exchange shutting down.");
            }
        }
    }
}
