package exchange.feed;

import exchange.gateway.OrderEncoder;
import exchange.sbe.OrderType;
import exchange.sbe.Side;
import exchange.sbe.Symbol;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/**
 * Converts live Coinbase price ticks into a stream of limit orders
 * that create a realistic order book around the real market price.
 *
 * For each price update, generates a small batch of buy and sell
 * limit orders spread around the live mid price. This creates
 * natural order book depth that tracks real markets.
 *
 * Order generation runs on a timer thread at a configurable rate
 * (default 50 orders/sec) to avoid overwhelming the matching engine
 * while keeping the book populated.
 */
public final class LiveFeedPublisher {

    private static final System.Logger LOG = System.getLogger(LiveFeedPublisher.class.getName());
    private static final long SAT = 100_000_000L;
    private static final long MIN_QUANTITY = SAT / 100;   // 0.01
    private static final long MAX_QUANTITY = SAT / 10;    // 0.1

    private static final Map<String, Symbol> SYMBOL_MAP = Map.of(
            "BTC-USD", Symbol.BTC_USD,
            "ETH-USD", Symbol.ETH_USD
    );

    // Spread configuration: orders placed within ±0.5% of mid price
    private static final double SPREAD_PCT = 0.005;
    // Number of price levels on each side
    private static final int LEVELS_PER_SIDE = 5;

    private final OrderEncoder encoder;
    private final double ratePerSec;
    private final ConcurrentHashMap<String, Double> latestPrices = new ConcurrentHashMap<>();
    private final AtomicLong nextOrderId = new AtomicLong(1_000_000);
    private final AtomicLong ordersSent = new AtomicLong();
    private final AtomicLong backpressureCount = new AtomicLong();
    private long lastBackpressureLog;

    private volatile boolean running = true;
    private Thread publisherThread;

    public LiveFeedPublisher(OrderEncoder encoder, double ratePerSec) {
        this.encoder = encoder;
        this.ratePerSec = ratePerSec;
        startPublisherThread();
    }

    /**
     * Called by CoinbaseFeedClient when a new price arrives.
     */
    public void onPrice(String productId, double price) {
        Double prev = latestPrices.put(productId, price);
        if (prev == null) {
            LOG.log(System.Logger.Level.INFO, "First price for {0}: ${1}", productId, String.format("%,.2f", price));
        }
    }

    private void startPublisherThread() {
        long intervalNs = (long) (1_000_000_000.0 / ratePerSec);

        publisherThread = new Thread(() -> {
            LOG.log(System.Logger.Level.INFO, "Publisher thread started ({0} orders/sec)", ratePerSec);

            while (running) {
                long start = System.nanoTime();

                for (var entry : latestPrices.entrySet()) {
                    Symbol symbol = SYMBOL_MAP.get(entry.getKey());
                    if (symbol == null) continue;

                    double livePrice = entry.getValue();
                    generateOrders(symbol, livePrice);
                }

                long remaining = intervalNs - (System.nanoTime() - start);
                if (remaining > 0) {
                    LockSupport.parkNanos(remaining);
                }
            }
        }, "live-feed-publisher");
        publisherThread.setDaemon(true);
        publisherThread.start();
    }

    private void generateOrders(Symbol symbol, double livePrice) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        long midPriceSat = toFixedPoint(livePrice);
        long spreadSat = (long) (midPriceSat * SPREAD_PCT);
        long levelStep = spreadSat / LEVELS_PER_SIDE;

        if (levelStep <= 0) {
            levelStep = 1;
        }

        // Generate one order per tick: alternate buy/sell, spread across levels
        Side side = rng.nextBoolean() ? Side.BUY : Side.SELL;
        int level = rng.nextInt(LEVELS_PER_SIDE) + 1;

        long price;
        if (side == Side.BUY) {
            price = midPriceSat - (level * levelStep);
        } else {
            price = midPriceSat + (level * levelStep);
        }

        if (price <= 0) {
            price = levelStep;
        }

        long quantity = rng.nextLong(MIN_QUANTITY, MAX_QUANTITY + 1);
        long orderId = nextOrderId.getAndIncrement();

        long result = encoder.submitOrder(orderId, 0, symbol, side, OrderType.LIMIT, price, quantity);

        if (result >= 0) {
            ordersSent.incrementAndGet();
        } else {
            long count = backpressureCount.incrementAndGet();
            long now = System.currentTimeMillis();
            if (now - lastBackpressureLog > 5000) {
                LOG.log(System.Logger.Level.WARNING, "Aeron backpressure — {0} orders dropped total", count);
                lastBackpressureLog = now;
            }
        }

        // Occasionally send a market order to trigger fills (10% chance)
        if (rng.nextInt(10) == 0) {
            Side mktSide = side == Side.BUY ? Side.SELL : Side.BUY;
            long mktQty = rng.nextLong(MIN_QUANTITY, MIN_QUANTITY * 5);
            long mktOrderId = nextOrderId.getAndIncrement();
            long mktResult = encoder.submitOrder(mktOrderId, 0, symbol, mktSide, OrderType.MARKET, 0, mktQty);
            if (mktResult >= 0) {
                ordersSent.incrementAndGet();
            }
        }
    }

    /**
     * Convert a dollar price to fixed-point with 8 decimal places.
     * e.g., $65,000.50 → 6_500_050_000_000L
     */
    private static long toFixedPoint(double price) {
        return (long) (price * SAT);
    }

    public void stop() {
        running = false;
        if (publisherThread != null) {
            publisherThread.interrupt();
        }
    }

    public long ordersSent() {
        return ordersSent.get();
    }

    public long backpressureCount() {
        return backpressureCount.get();
    }
}
