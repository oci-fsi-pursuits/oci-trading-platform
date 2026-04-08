package exchange.engine;

import exchange.sbe.OrderType;
import exchange.sbe.Side;
import exchange.sbe.Symbol;

/**
 * Mutable order on the book. Pre-allocated in an object pool to avoid GC on the hot path.
 * Fields are package-private for direct access from OrderBook (no getters on hot path).
 */
public final class Order {

    long orderId;
    int agentId;
    Symbol symbol;
    Side side;
    OrderType orderType;
    long price;       // fixed-point, 8 dp
    long quantity;    // original quantity
    long remaining;   // remaining unfilled quantity
    long ingestNs;    // T1
    long publishNs;   // T2

    // Intrusive linked list for price level (avoids node allocation)
    Order next;
    Order prev;

    public void reset() {
        orderId = 0;
        agentId = 0;
        symbol = null;
        side = null;
        orderType = null;
        price = 0;
        quantity = 0;
        remaining = 0;
        ingestNs = 0;
        publishNs = 0;
        next = null;
        prev = null;
    }

    public void set(long orderId, int agentId, Symbol symbol, Side side,
                    OrderType orderType, long price, long quantity,
                    long ingestNs, long publishNs) {
        this.orderId = orderId;
        this.agentId = agentId;
        this.symbol = symbol;
        this.side = side;
        this.orderType = orderType;
        this.price = price;
        this.quantity = quantity;
        this.remaining = quantity;
        this.ingestNs = ingestNs;
        this.publishNs = publishNs;
        this.next = null;
        this.prev = null;
    }
}
