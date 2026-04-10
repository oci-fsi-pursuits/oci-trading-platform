package exchange.loadgen;

import exchange.gateway.OrderEncoder;
import exchange.sbe.OrderType;
import exchange.sbe.Side;
import exchange.sbe.Symbol;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Open-loop synthetic order generator. Sends orders at a fixed rate
 * regardless of backpressure — this is critical for accurate latency
 * measurement (avoids coordinated omission).
 *
 * Workload mix (from design doc):
 * - 60% new limit orders
 * - 20% market orders
 * - 20% cancel requests
 *
 * Price distribution: uniform around a mid-price with configurable spread.
 * Quantity: uniform 0.01–1.0 BTC (or equivalent).
 */
public final class LoadGenerator {

    private static final long SAT = 100_000_000L;
    private static final long MIN_QUANTITY = SAT / 100;    // 0.01
    private static final long MAX_QUANTITY = SAT;           // 1.0
    private static final int PRICE_SPREAD_TICKS = 100;      // +/- 100 ticks from mid

    private final OrderEncoder encoder;
    private final long midPrice;
    private final long tickSize;

    private long nextOrderId = 1;
    private long lastRestingOrderId;
    private long ordersSent;
    private long cancelsSent;
    private long backpressureCount;

    public LoadGenerator(OrderEncoder encoder, long midPrice, long tickSize) {
        this.encoder = encoder;
        this.midPrice = midPrice;
        this.tickSize = tickSize;
    }

    /**
     * Send one batch of orders. Returns the number of messages sent.
     */
    public int sendBatch(int batchSize) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        int sent = 0;

        for (int i = 0; i < batchSize; i++) {
            int roll = rng.nextInt(100);

            if (roll < 60) {
                sent += sendLimitOrder(rng) ? 1 : 0;
            } else if (roll < 80) {
                sent += sendMarketOrder(rng) ? 1 : 0;
            } else {
                sent += sendCancel(rng) ? 1 : 0;
            }
        }

        return sent;
    }

    private boolean sendLimitOrder(ThreadLocalRandom rng) {
        Side side = rng.nextBoolean() ? Side.BUY : Side.SELL;
        Symbol symbol = rng.nextBoolean() ? Symbol.BTC_USD : Symbol.ETH_USD;

        int ticks = rng.nextInt(-PRICE_SPREAD_TICKS, PRICE_SPREAD_TICKS + 1);
        long price = midPrice + (ticks * tickSize);
        if (price <= 0) {
            price = tickSize;
        }

        long quantity = rng.nextLong(MIN_QUANTITY, MAX_QUANTITY + 1);

        long orderId = nextOrderId++;
        long result = encoder.submitOrder(orderId, 0, symbol, side, OrderType.LIMIT, price, quantity);

        if (result >= 0) {
            lastRestingOrderId = orderId;
            ordersSent++;
            return true;
        }
        backpressureCount++;
        return false;
    }

    private boolean sendMarketOrder(ThreadLocalRandom rng) {
        Side side = rng.nextBoolean() ? Side.BUY : Side.SELL;
        Symbol symbol = rng.nextBoolean() ? Symbol.BTC_USD : Symbol.ETH_USD;
        long quantity = rng.nextLong(MIN_QUANTITY, MAX_QUANTITY + 1);

        long orderId = nextOrderId++;
        long result = encoder.submitOrder(orderId, 0, symbol, side, OrderType.MARKET, 0, quantity);

        if (result >= 0) {
            ordersSent++;
            return true;
        }
        backpressureCount++;
        return false;
    }

    private boolean sendCancel(ThreadLocalRandom rng) {
        if (lastRestingOrderId <= 0) {
            return sendLimitOrder(rng);
        }

        // Cancel a recent order (may already be filled — that's realistic)
        long targetId = rng.nextLong(1, lastRestingOrderId + 1);
        Symbol symbol = rng.nextBoolean() ? Symbol.BTC_USD : Symbol.ETH_USD;

        long result = encoder.cancelOrder(targetId, 0, symbol);

        if (result >= 0) {
            cancelsSent++;
            return true;
        }
        backpressureCount++;
        return false;
    }

    public long ordersSent() {
        return ordersSent;
    }

    public long cancelsSent() {
        return cancelsSent;
    }

    public long backpressureCount() {
        return backpressureCount;
    }
}
