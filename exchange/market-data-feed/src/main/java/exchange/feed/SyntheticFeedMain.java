package exchange.feed;

import exchange.common.AeronChannels;
import exchange.gateway.OrderEncoder;
import io.aeron.Aeron;
import io.aeron.Publication;
import io.aeron.driver.MediaDriver;
import io.aeron.driver.ThreadingMode;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.LockSupport;

/**
 * Synthetic market data generator for offline demos and customer distributions.
 *
 * Produces realistic BTC and ETH price movements using geometric Brownian motion
 * (GBM) with configurable volatility and micro-structure noise. Feeds prices into
 * the same {@link LiveFeedPublisher} pipeline used by the live Coinbase feed.
 *
 * No API keys or internet connection required.
 */
public final class SyntheticFeedMain {

    private static final System.Logger LOG = System.getLogger(SyntheticFeedMain.class.getName());

    private static final double DEFAULT_BTC_PRICE = 65_000.0;
    private static final double DEFAULT_ETH_PRICE = 3_500.0;
    private static final double BTC_ANNUAL_VOL = 0.60;
    private static final double ETH_ANNUAL_VOL = 0.75;
    private static final double SECONDS_PER_YEAR = 252.0 * 6.5 * 3600.0;
    private static final double MICRO_NOISE_PCT = 0.0001;

    public static void main(String[] args) throws Exception {
        String exchangeHost = null;
        boolean embedded = false;
        double ratePerSec = 50.0;
        double btcPrice = DEFAULT_BTC_PRICE;
        double ethPrice = DEFAULT_ETH_PRICE;
        long tickIntervalMs = 1000;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--exchange-host" -> exchangeHost = args[++i];
                case "--embedded" -> embedded = true;
                case "--rate" -> ratePerSec = Double.parseDouble(args[++i]);
                case "--start-btc" -> btcPrice = Double.parseDouble(args[++i]);
                case "--start-eth" -> ethPrice = Double.parseDouble(args[++i]);
                case "--tick-interval" -> tickIntervalMs = Long.parseLong(args[++i]);
            }
        }

        boolean useUdp = exchangeHost != null;

        LOG.log(System.Logger.Level.INFO, "=== Synthetic Market Data Feed ===");
        LOG.log(System.Logger.Level.INFO, "Mode:       {0}", useUdp ? "UDP -> " + exchangeHost : "IPC (co-located)");
        LOG.log(System.Logger.Level.INFO, "Rate:       {0} orders/sec", ratePerSec);
        LOG.log(System.Logger.Level.INFO, "BTC start:  ${0}", String.format("%,.2f", btcPrice));
        LOG.log(System.Logger.Level.INFO, "ETH start:  ${0}", String.format("%,.2f", ethPrice));
        LOG.log(System.Logger.Level.INFO, "Tick:       {0} ms", tickIntervalMs);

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
            LockSupport.parkNanos(1_000_000);
        }

        if (!orderPub.isConnected()) {
            LOG.log(System.Logger.Level.ERROR, "Publication did not connect within 30s");
            System.exit(1);
        }
        LOG.log(System.Logger.Level.INFO, "Aeron publication connected.");

        OrderEncoder encoder = new OrderEncoder(orderPub);
        LiveFeedPublisher feedPublisher = new LiveFeedPublisher(encoder, ratePerSec);

        // Capture effectively-final copies for the generator thread
        final double startBtc = btcPrice;
        final double startEth = ethPrice;
        final long tickNs = tickIntervalMs * 1_000_000L;

        Thread generatorThread = new Thread(() -> {
            double currentBtc = startBtc;
            double currentEth = startEth;
            double dt = (tickNs / 1_000_000_000.0) / SECONDS_PER_YEAR;

            LOG.log(System.Logger.Level.INFO, "Synthetic price generator started");

            while (!Thread.currentThread().isInterrupted()) {
                long tickStart = System.nanoTime();

                currentBtc = nextPrice(currentBtc, BTC_ANNUAL_VOL, dt);
                currentEth = nextPrice(currentEth, ETH_ANNUAL_VOL, dt);

                feedPublisher.onPrice("BTC-USD", currentBtc);
                feedPublisher.onPrice("ETH-USD", currentEth);

                long remaining = tickNs - (System.nanoTime() - tickStart);
                if (remaining > 0) {
                    LockSupport.parkNanos(remaining);
                }
            }
        }, "synthetic-price-gen");
        generatorThread.setDaemon(true);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            LOG.log(System.Logger.Level.INFO, "Shutting down...");
            generatorThread.interrupt();
            feedPublisher.stop();
            aeron.close();
            if (driver != null) {
                driver.close();
            }
        }));

        generatorThread.start();

        // Health check loop — log stats every 30s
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

    /**
     * Advance a price by one tick using geometric Brownian motion with micro-structure noise.
     *
     * GBM: S(t+dt) = S(t) * exp((mu - sigma^2/2)*dt + sigma*sqrt(dt)*Z)
     * where mu=0 (no drift for demo) and Z ~ N(0,1).
     * Micro-noise adds a small uniform jitter to simulate bid/ask bounce.
     */
    private static double nextPrice(double current, double annualVol, double dt) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();

        double z = rng.nextGaussian();
        double diffusion = annualVol * Math.sqrt(dt) * z;
        double drift = -0.5 * annualVol * annualVol * dt;
        double newPrice = current * Math.exp(drift + diffusion);

        // Micro-structure noise: uniform jitter within ±0.01%
        double noise = 1.0 + (rng.nextDouble() * 2.0 - 1.0) * MICRO_NOISE_PCT;
        newPrice *= noise;

        // Floor at $1 to avoid nonsensical prices
        return Math.max(newPrice, 1.0);
    }
}
