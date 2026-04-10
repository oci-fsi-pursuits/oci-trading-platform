package exchange.loadgen;

import exchange.common.AeronChannels;
import exchange.engine.MatchingEngine;
import exchange.gateway.ExecutionReportPublisher;
import exchange.gateway.OrderDispatcher;
import exchange.gateway.OrderEncoder;
import exchange.sbe.OrderType;
import exchange.sbe.Side;
import exchange.sbe.Symbol;
import io.aeron.Aeron;
import io.aeron.Publication;
import io.aeron.Subscription;
import io.aeron.driver.MediaDriver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end integration test: Aeron IPC → Gateway → Engine → Execution Reports.
 * Runs everything in a single process with an embedded media driver.
 */
class IntegrationTest {

    private static final long SAT = 100_000_000L;

    @Test
    void fullPipelineProducesFillsWithLatency() throws Exception {
        MediaDriver.Context driverCtx = new MediaDriver.Context()
                .dirDeleteOnStart(true)
                .dirDeleteOnShutdown(true);

        try (MediaDriver driver = MediaDriver.launchEmbedded(driverCtx)) {
            Aeron.Context aeronCtx = new Aeron.Context()
                    .aeronDirectoryName(driver.aeronDirectoryName());

            try (Aeron aeron = Aeron.connect(aeronCtx)) {
                // Engine-side: subscribe to orders, publish exec reports
                Subscription orderSub = aeron.addSubscription(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_ORDER_IN);
                Publication execPub = aeron.addPublication(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_EXEC_OUT);

                // Wire up matching engine
                MatchingEngine[] engineHolder = new MatchingEngine[1];
                ExecutionReportPublisher publisher = new ExecutionReportPublisher(
                        execPub, null, null, symbol -> engineHolder[0].book(symbol));
                MatchingEngine engine = new MatchingEngine(publisher, 10_000);
                engineHolder[0] = engine;
                OrderDispatcher dispatcher = new OrderDispatcher(engine);

                // Client-side: publish orders, subscribe to exec reports
                Publication orderPub = aeron.addPublication(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_ORDER_IN);
                Subscription execSub = aeron.addSubscription(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_EXEC_OUT);

                OrderEncoder encoder = new OrderEncoder(orderPub);
                LatencyRecorder recorder = new LatencyRecorder();

                // Wait for connections
                while (!orderPub.isConnected() || !execPub.isConnected()) {
                    Thread.onSpinWait();
                }

                // Send a buy, then a sell at the same price — should produce a fill
                encoder.submitOrder(1, 0, Symbol.BTC_USD, Side.BUY,
                        OrderType.LIMIT, 50_000 * SAT, 1 * SAT);

                // Process the buy order on the engine side
                pollUntil(orderSub, dispatcher, 1);

                encoder.submitOrder(2, 0, Symbol.BTC_USD, Side.SELL,
                        OrderType.LIMIT, 50_000 * SAT, 1 * SAT);

                // Process the sell order (triggers match)
                pollUntil(orderSub, dispatcher, 1);

                // Drain execution reports
                int reports = 0;
                long deadline = System.nanoTime() + 1_000_000_000L; // 1s timeout
                while (reports < 1 && System.nanoTime() < deadline) {
                    reports += execSub.poll(recorder, 100);
                }

                // We should have at least one fill
                assertTrue(recorder.fillCount() > 0,
                        "Expected at least one fill, got " + recorder.fillCount());
                assertTrue(recorder.matchLatency().getTotalCount() > 0,
                        "Expected match latency samples");

                long p50 = recorder.matchLatency().getValueAtPercentile(50);
                assertTrue(p50 > 0, "P50 match latency should be > 0ns");

                System.out.printf("Integration test: %d fills, p50 match latency = %,d ns%n",
                        recorder.fillCount(), p50);
            }
        }
    }

    @Test
    void loadGeneratorProducesOrderFlow() throws Exception {
        MediaDriver.Context driverCtx = new MediaDriver.Context()
                .dirDeleteOnStart(true)
                .dirDeleteOnShutdown(true);

        try (MediaDriver driver = MediaDriver.launchEmbedded(driverCtx)) {
            Aeron.Context aeronCtx = new Aeron.Context()
                    .aeronDirectoryName(driver.aeronDirectoryName());

            try (Aeron aeron = Aeron.connect(aeronCtx)) {
                Subscription orderSub = aeron.addSubscription(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_ORDER_IN);
                Publication execPub = aeron.addPublication(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_EXEC_OUT);

                MatchingEngine[] engineHolder = new MatchingEngine[1];
                ExecutionReportPublisher publisher = new ExecutionReportPublisher(
                        execPub, null, null, symbol -> engineHolder[0].book(symbol));
                MatchingEngine engine = new MatchingEngine(publisher, 100_000);
                engineHolder[0] = engine;
                OrderDispatcher dispatcher = new OrderDispatcher(engine);

                Publication orderPub = aeron.addPublication(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_ORDER_IN);
                Subscription execSub = aeron.addSubscription(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_EXEC_OUT);

                OrderEncoder encoder = new OrderEncoder(orderPub);
                LatencyRecorder recorder = new LatencyRecorder();
                LoadGenerator loadGen = new LoadGenerator(encoder, 50_000 * SAT, 1 * SAT);

                while (!orderPub.isConnected() || !execPub.isConnected()) {
                    Thread.onSpinWait();
                }

                // Run for 1 second: send batches + process + drain
                long endNs = System.nanoTime() + 1_000_000_000L;
                while (System.nanoTime() < endNs) {
                    loadGen.sendBatch(10);
                    orderSub.poll(dispatcher, 100);
                    execSub.poll(recorder, 100);
                }

                // Final drain
                for (int i = 0; i < 100; i++) {
                    orderSub.poll(dispatcher, 100);
                    execSub.poll(recorder, 100);
                }

                System.out.printf("Load gen test: %,d orders sent, %,d fills, %,d backpressure%n",
                        loadGen.ordersSent(), recorder.fillCount(), loadGen.backpressureCount());

                assertTrue(loadGen.ordersSent() > 100, "Should have sent many orders");
                assertTrue(recorder.fillCount() > 0, "Should have some fills");
            }
        }
    }

    private void pollUntil(Subscription sub, OrderDispatcher dispatcher, int target) {
        int total = 0;
        long deadline = System.nanoTime() + 1_000_000_000L;
        while (total < target && System.nanoTime() < deadline) {
            total += sub.poll(dispatcher, 10);
        }
    }
}
