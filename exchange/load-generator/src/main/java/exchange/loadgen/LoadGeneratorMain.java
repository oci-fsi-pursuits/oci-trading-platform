package exchange.loadgen;

import exchange.common.AeronChannels;
import exchange.gateway.OrderEncoder;
import io.aeron.Aeron;
import io.aeron.Publication;
import io.aeron.Subscription;
import io.aeron.driver.MediaDriver;

/**
 * Benchmark harness for the exchange. Connects to a running exchange process
 * via Aeron IPC using the shared directory, or runs everything in one process
 * with --embedded.
 *
 * Phases (from design doc):
 * 1. Warmup (30s) — exercise all code paths, let JIT compile
 * 2. Measurement (60s) — fixed-rate open-loop load, capture latencies
 * 3. Report — print HdrHistogram percentiles
 *
 * Usage:
 *   Start ExchangeMain first, then run LoadGeneratorMain.
 *   Or use --embedded flag to run everything in one process.
 */
public final class LoadGeneratorMain {

    private static final long SAT = 100_000_000L;
    private static final long BTC_MID_PRICE = 65_000L * SAT;
    private static final long BTC_TICK_SIZE = 1L * SAT;     // $1 ticks
    private static final int DEFAULT_RATE = 10_000;           // orders/sec
    private static final int WARMUP_SECONDS = 10;
    private static final int MEASUREMENT_SECONDS = 30;
    private static final int BATCH_SIZE = 100;

    public static void main(String[] args) throws InterruptedException {
        boolean embedded = hasFlag(args, "--embedded");
        int rate = getIntArg(args, "--rate", DEFAULT_RATE);
        int warmupSec = getIntArg(args, "--warmup", WARMUP_SECONDS);
        int measureSec = getIntArg(args, "--duration", MEASUREMENT_SECONDS);

        System.out.printf("Load Generator: rate=%,d/s  warmup=%ds  measure=%ds  embedded=%s%n",
                rate, warmupSec, measureSec, embedded);

        MediaDriver driver = null;
        String aeronDir;

        if (embedded) {
            System.out.println("Starting embedded media driver...");
            driver = MediaDriver.launchEmbedded(new MediaDriver.Context()
                    .aeronDirectoryName(AeronChannels.AERON_DIR)
                    .dirDeleteOnStart(true)
                    .dirDeleteOnShutdown(true));
            aeronDir = driver.aeronDirectoryName();
        } else {
            aeronDir = AeronChannels.AERON_DIR;
            System.out.println("Connecting to exchange at: " + aeronDir);
        }

        Aeron.Context aeronCtx = new Aeron.Context()
                .aeronDirectoryName(aeronDir);

        try (Aeron aeron = Aeron.connect(aeronCtx)) {
            Publication orderPub = aeron.addPublication(
                    AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_ORDER_IN);
            Subscription execSub = aeron.addSubscription(
                    AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_EXEC_OUT);

            OrderEncoder encoder = new OrderEncoder(orderPub);
            LoadGenerator loadGen = new LoadGenerator(encoder, BTC_MID_PRICE, BTC_TICK_SIZE);
            LatencyRecorder recorder = new LatencyRecorder();

            // Wait for publication to connect (with timeout)
            System.out.println("Waiting for exchange connection...");
            long deadline = System.nanoTime() + 10_000_000_000L; // 10s timeout
            while (!orderPub.isConnected()) {
                if (System.nanoTime() > deadline) {
                    System.err.println("ERROR: Timed out waiting for exchange. Is ExchangeMain running?");
                    return;
                }
                Thread.onSpinWait();
            }
            System.out.println("Connected to exchange.");

            long intervalNs = 1_000_000_000L / (rate / BATCH_SIZE);

            // --- Warmup phase ---
            System.out.printf("Warmup: %ds...%n", warmupSec);
            runPhase(loadGen, recorder, execSub, warmupSec, intervalNs);
            recorder.reset();

            // --- Measurement phase ---
            System.out.printf("Measuring: %ds at %,d orders/sec...%n", measureSec, rate);
            runPhase(loadGen, recorder, execSub, measureSec, intervalNs);

            // --- Report ---
            System.out.println();
            recorder.printReport(System.out);
            System.out.printf("Orders sent: %,d  |  Cancels sent: %,d  |  Backpressure: %,d%n",
                    loadGen.ordersSent(), loadGen.cancelsSent(), loadGen.backpressureCount());
        } finally {
            if (driver != null) {
                driver.close();
            }
        }
    }

    private static void runPhase(LoadGenerator loadGen, LatencyRecorder recorder,
                                  Subscription execSub, int durationSec, long intervalNs) {
        long endNs = System.nanoTime() + (durationSec * 1_000_000_000L);
        long nextSendNs = System.nanoTime();

        while (System.nanoTime() < endNs) {
            long now = System.nanoTime();

            // Open-loop: send at fixed rate regardless of responses
            if (now >= nextSendNs) {
                loadGen.sendBatch(BATCH_SIZE);
                nextSendNs += intervalNs;

                // If we fell behind, don't try to catch up (would cause burst)
                if (nextSendNs < now) {
                    nextSendNs = now + intervalNs;
                }
            }

            // Drain execution reports
            execSub.poll(recorder, 100);
        }

        // Final drain
        for (int i = 0; i < 100; i++) {
            if (execSub.poll(recorder, 100) == 0) {
                break;
            }
        }
    }

    private static boolean hasFlag(String[] args, String flag) {
        for (String arg : args) {
            if (flag.equals(arg)) {
                return true;
            }
        }
        return false;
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
