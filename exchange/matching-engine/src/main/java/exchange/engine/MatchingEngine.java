package exchange.engine;

import exchange.sbe.OrderType;
import exchange.sbe.Side;
import exchange.sbe.Symbol;

/**
 * Top-level matching engine. Routes orders to the correct symbol's OrderBook.
 * Single-threaded by design: one thread processes all orders sequentially
 * for deterministic replay.
 */
public final class MatchingEngine {

    private static final int DEFAULT_POOL_SIZE = 1_000_000;

    private final OrderBook btcUsd;
    private final OrderBook ethUsd;
    private final OrderPool pool;

    public MatchingEngine(ExecutionListener listener) {
        this(listener, DEFAULT_POOL_SIZE);
    }

    public MatchingEngine(ExecutionListener listener, int poolSize) {
        this.pool = new OrderPool(poolSize);
        this.btcUsd = new OrderBook(Symbol.BTC_USD, pool, listener);
        this.ethUsd = new OrderBook(Symbol.ETH_USD, pool, listener);
    }

    public void newOrder(long orderId, int agentId, Symbol symbol, Side side,
                         OrderType orderType, long price, long quantity,
                         long ingestNs, long publishNs) {
        book(symbol).newOrder(orderId, agentId, side, orderType, price, quantity, ingestNs, publishNs);
    }

    public void cancelOrder(long orderId, int agentId, Symbol symbol) {
        book(symbol).cancelOrder(orderId, agentId);
    }

    public OrderBook book(Symbol symbol) {
        return switch (symbol) {
            case BTC_USD -> btcUsd;
            case ETH_USD -> ethUsd;
            default -> throw new IllegalArgumentException("Unknown symbol: " + symbol);
        };
    }

    public OrderPool pool() {
        return pool;
    }
}
