package exchange.engine;

import exchange.sbe.OrderType;
import exchange.sbe.RejectReason;
import exchange.sbe.Side;
import exchange.sbe.Symbol;

import org.agrona.collections.Long2ObjectHashMap;

import java.util.Map;
import java.util.TreeMap;

/**
 * Price-time priority Central Limit Order Book for a single symbol.
 *
 * Bids sorted descending (best bid = highest price).
 * Asks sorted ascending (best ask = lowest price).
 *
 * Hot path (newOrder matching loop) is zero-allocation after warmup:
 * - Order objects come from a pre-allocated pool
 * - PriceLevels are cached and reused
 * - TreeMap entries are the only JDK allocation (acceptable for price levels,
 *   which are far fewer than orders)
 *
 * The orderId→Order lookup uses a HashMap. For a demo targeting <100µs P99
 * at 100k orders/sec this is fine. A production system would use a long-keyed
 * open-addressing map (Agrona Long2ObjectHashMap) to avoid boxing. We can
 * swap that in during the benchmark spike if needed.
 */
public final class OrderBook {

    private static final int DEFAULT_LEVEL_POOL_SIZE = 4096;

    private final Symbol symbol;
    private final OrderPool pool;
    private final PriceLevelPool levelPool;
    private final ExecutionListener listener;

    // Bids: descending price (highest first). Key = price.
    private final TreeMap<Long, PriceLevel> bids = new TreeMap<>((a, b) -> Long.compare(b, a));

    // Asks: ascending price (lowest first). Key = price.
    private final TreeMap<Long, PriceLevel> asks = new TreeMap<>();

    // Fast cancel lookup: orderId → Order (open-addressing, no Long autoboxing)
    private final Long2ObjectHashMap<Order> orderIndex = new Long2ObjectHashMap<>();

    private long lastTradePrice;
    private long lastTradeQuantity;
    private long lastTradeNs;

    public OrderBook(Symbol symbol, OrderPool pool, ExecutionListener listener) {
        this(symbol, pool, new PriceLevelPool(DEFAULT_LEVEL_POOL_SIZE), listener);
    }

    public OrderBook(Symbol symbol, OrderPool pool, PriceLevelPool levelPool,
                     ExecutionListener listener) {
        this.symbol = symbol;
        this.pool = pool;
        this.levelPool = levelPool;
        this.listener = listener;
    }

    /**
     * Submit a new order. Attempts to match immediately, then rests any remainder
     * on the book (for LIMIT orders). MARKET orders that can't fully fill are rejected.
     */
    public void newOrder(long orderId, int agentId, Side side, OrderType orderType,
                         long price, long quantity, long ingestNs, long publishNs) {
        if (quantity <= 0) {
            listener.onOrderRejected(orderId, agentId, symbol, side, RejectReason.INVALID_QUANTITY);
            return;
        }
        if (orderType == OrderType.LIMIT && price <= 0) {
            listener.onOrderRejected(orderId, agentId, symbol, side, RejectReason.INVALID_PRICE);
            return;
        }

        Order aggressor = pool.acquire();
        if (aggressor == null) {
            listener.onOrderRejected(orderId, agentId, symbol, side, RejectReason.BACKPRESSURE);
            return;
        }

        aggressor.set(orderId, agentId, symbol, side, orderType, price, quantity, ingestNs, publishNs);

        match(aggressor);

        if (aggressor.remaining > 0) {
            if (orderType == OrderType.MARKET) {
                // Market order couldn't fully fill: reject remainder
                listener.onOrderRejected(orderId, agentId, symbol, side, RejectReason.INVALID_QUANTITY);
                pool.release(aggressor);
            } else {
                // Rest the limit order on the book
                placeOnBook(aggressor);
                listener.onOrderPlaced(orderId, agentId, symbol, side, price, aggressor.remaining);
            }
        } else {
            pool.release(aggressor);
        }
    }

    /**
     * Cancel an existing resting order.
     */
    public void cancelOrder(long orderId, int agentId) {
        Order order = orderIndex.get(orderId);
        if (order == null) {
            listener.onCancelRejected(orderId, RejectReason.ORDER_NOT_FOUND);
            return;
        }

        removeFromBook(order);
        listener.onOrderCancelled(orderId, order.agentId, order.symbol);
        pool.release(order);
    }

    private void match(Order aggressor) {
        TreeMap<Long, PriceLevel> oppositeSide =
                (aggressor.side == Side.BUY) ? asks : bids;

        while (aggressor.remaining > 0 && !oppositeSide.isEmpty()) {
            Map.Entry<Long, PriceLevel> bestEntry = oppositeSide.firstEntry();
            PriceLevel level = bestEntry.getValue();

            // Price check: BUY aggressor must have price >= best ask,
            // SELL aggressor must have price <= best bid.
            // MARKET orders skip the price check (accept any price).
            if (aggressor.orderType == OrderType.LIMIT) {
                if (aggressor.side == Side.BUY && aggressor.price < level.price) {
                    break;
                }
                if (aggressor.side == Side.SELL && aggressor.price > level.price) {
                    break;
                }
            }

            // Walk the level FIFO (time priority)
            Order resting = level.head;
            while (resting != null && aggressor.remaining > 0) {
                Order nextResting = resting.next; // save before potential removal

                long fillQty = Math.min(aggressor.remaining, resting.remaining);
                long fillPrice = resting.price; // fill at resting order's price

                aggressor.remaining -= fillQty;
                resting.remaining -= fillQty;
                level.totalQuantity -= fillQty;

                lastTradePrice = fillPrice;
                lastTradeQuantity = fillQty;
                lastTradeNs = System.nanoTime();

                listener.onFill(resting.orderId, aggressor.orderId, aggressor.agentId,
                        symbol, aggressor.side, fillPrice, fillQty,
                        resting.remaining, aggressor.remaining,
                        aggressor.ingestNs, aggressor.publishNs);

                if (resting.remaining == 0) {
                    level.removeOrder(resting);
                    orderIndex.remove(resting.orderId);
                    pool.release(resting);
                }

                resting = nextResting;
            }

            if (level.isEmpty()) {
                oppositeSide.pollFirstEntry();
                levelPool.release(level);
            }
        }
    }

    private void placeOnBook(Order order) {
        TreeMap<Long, PriceLevel> side =
                (order.side == Side.BUY) ? bids : asks;

        PriceLevel level = side.get(order.price);
        if (level == null) {
            level = levelPool.acquire(order.price);
            side.put(order.price, level);
        }
        level.addOrder(order);
        orderIndex.put(order.orderId, order);
    }

    private void removeFromBook(Order order) {
        TreeMap<Long, PriceLevel> side =
                (order.side == Side.BUY) ? bids : asks;

        PriceLevel level = side.get(order.price);
        if (level != null) {
            level.removeOrder(order);
            if (level.isEmpty()) {
                side.remove(order.price);
                levelPool.release(level);
            }
        }
        orderIndex.remove(order.orderId);
    }

    // --- Accessors for market data snapshot ---

    public Symbol symbol() {
        return symbol;
    }

    public long bestBidPrice() {
        return bids.isEmpty() ? 0 : bids.firstKey();
    }

    public long bestBidQuantity() {
        return bids.isEmpty() ? 0 : bids.firstEntry().getValue().totalQuantity;
    }

    public long bestAskPrice() {
        return asks.isEmpty() ? 0 : asks.firstKey();
    }

    public long bestAskQuantity() {
        return asks.isEmpty() ? 0 : asks.firstEntry().getValue().totalQuantity;
    }

    public long lastTradePrice() {
        return lastTradePrice;
    }

    public long lastTradeQuantity() {
        return lastTradeQuantity;
    }

    public long lastTradeNs() {
        return lastTradeNs;
    }

    public int bidLevelCount() {
        return bids.size();
    }

    public int askLevelCount() {
        return asks.size();
    }

    public int orderCount() {
        return orderIndex.size();
    }
}
