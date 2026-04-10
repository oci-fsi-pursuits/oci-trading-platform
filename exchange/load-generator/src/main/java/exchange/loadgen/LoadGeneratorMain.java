package exchange.loadgen;

import exchange.common.AeronChannels;
import exchange.gateway.OrderEncoder;
import io.aeron.Aeron;
import io.aeron.Publication;
import io.aeron.Subscription;
import io.aeron.driver.MediaDriver;

/**
 * Benchmark harness for the exchange.
 *
 * Two modes:
 * - IPC (default): shares Aeron media driver with a co-located exchange
 * - UDP (--exchange-host): sends orders over UDP to a remote exchange
 *
 * Phases:
 * 1. Warmup — exercise all code paths, let JIT compile
 * 2. Measurement — fixed-rate open-loop load, capture latencies
 * 3. Report — print HdrHistogram percentiles
 */
public final class LoadGeneratorMain {

    private static final long SAT = 100_000_000L;
    private static final long BTC_MID_PRICE = 65_000L * SAT;
    private static final long BTC_TICK_SIZE = 1L * SAT;
    private static final int DEFAULT_RATE = 10_000;
    private static final int WARMUP_SECONDS = 10;
    private static final int MEASUREMENT_SECONDS = 30;
    private static final int BATCH_SIZE = 100;

    public static void main(String[] args) throws InterruptedException {
        boolean embedded = hasFlag(args, "--embedded");
        String exchangeHost = getStringArg(args, "--exchange-host", null);
        int rate = getIntArg(args, "--rate", DEFAULT_RATE);
        int warmupSec = getIntArg(args, "--warmup", WARMUP_SECONDS);
        int measureSec = getIntArg(args, "--duration", MEASUREMENT_SECONDS);

        boolean useUdp = exchangeHost != null;

        System.out.printf("Load Generator: rate=%,d/s  warmup=%ds  measure=%ds  transport=%s%n",
                rate, warmupSec, measureSec, useUdp ? "UDP→" + exchangeHost : "IPC");

        MediaDriver driver = null;

        if (embedded || useUdp) {
            // UDP mode always needs its own media driver (separate host)
            // Embedded IPC mode also needs its own driver
            System.out.println("Starting embedded media driver...");
            driver = MediaDriver.launchEmbedded(new MediaDriver.Context()
                    .aeronDirectoryName(AeronChannels.AERON_DIR)
                    .dirDeleteOnStart(true)
                    .dirDeleteOnShutdown(true));
        }

        String aeronDir = driver != null ? driver.aeronDirectoryName() : AeronChannels.AERON_DIR;

        Aeron.Context aeronCtx = new Aeron.Context()
                .aeronDirectoryName(aeronDir);

        try (Aeron aeron = Aeron.connect(aeronCtx)) {
            Publication orderPub;
            Subscription execSub;

            if (useUdp) {
                // UDP: send orders to exchange host, receive exec reports on local port
                String orderChannel = AeronChannels.udpPublication(
                        exchangeHost, AeronChannels.UDP_PORT_ORDER_IN);
                String execChannel = AeronChannels.udpSubscription(
                        AeronChannels.UDP_PORT_EXEC_OUT);

                System.out.println("Order pub channel: " + orderChannel);
                System.out.println("Exec sub channel:  " + execChannel);

                orderPub = aeron.addPublication(orderChannel, AeronChannels.STREAM_ORDER_IN);
                execSub = aeron.addSubscription(execChannel, AeronChannels.STREAM_EXEC_OUT);
            } else {
                // IPC: shared media driver with co-located exchange
                orderPub = aeron.addPublication(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_ORDER_IN);
                execSub = aeron.addSubscription(
                        AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_EXEC_OUT);
            }

            OrderEncoder encoder = new OrderEncoder(orderPub);
            LoadGenerator loadGen = new LoadGenerator(encoder, BTC_MID_PRICE, BTC_TICK_SIZE);
            LatencyRecorder recorder = new LatencyRecorder();

            // Wait for publication to connect
            System.out.println("Waiting for exchange connection...");
            long deadline = System.nanoTime() + 30_000_000_000L; // 30s for UDP (handshake takes longer)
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

            if (now >= nextSendNs) {
                loadGen.sendBatch(BATCH_SIZE);
                nextSendNs += intervalNs;

                if (nextSendNs < now) {
                    nextSendNs = now + intervalNs;
                }
            }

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

    private static String getStringArg(String[] args, String name, String defaultValue) {
        for (int i = 0; i < args.length - 1; i++) {
            if (name.equals(args[i])) {
                return args[i + 1];
            }
        }
        return defaultValue;
    }
}
