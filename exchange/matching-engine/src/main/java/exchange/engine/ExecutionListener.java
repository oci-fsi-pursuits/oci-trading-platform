package exchange.engine;

import exchange.sbe.OrderStatus;
import exchange.sbe.RejectReason;
import exchange.sbe.Side;
import exchange.sbe.Symbol;

/**
 * Callback interface for matching engine events. The matching engine calls these
 * methods synchronously during order processing. Implementations must not allocate.
 */
public interface ExecutionListener {

    /**
     * A fill occurred between a resting order and an aggressor.
     *
     * @param restingOrderId  the order already on the book
     * @param aggressorOrderId the incoming order that triggered the match
     * @param agentId         agent who owns the aggressor
     * @param symbol          traded symbol
     * @param side            aggressor's side (BUY = aggressor bought from resting SELL)
     * @param fillPrice       price of the fill (resting order's price for limit)
     * @param fillQuantity    quantity filled
     * @param restingRemaining remaining on the resting order after this fill
     * @param aggressorRemaining remaining on the aggressor after this fill
     * @param aggressorIngestNs  T1 timestamp from the aggressor order
     * @param aggressorPublishNs T2 timestamp from the aggressor order
     */
    void onFill(long restingOrderId, long aggressorOrderId, int agentId,
                Symbol symbol, Side side, long fillPrice, long fillQuantity,
                long restingRemaining, long aggressorRemaining,
                long aggressorIngestNs, long aggressorPublishNs);

    /**
     * An order was placed on the book (no immediate match, or partial fill with remainder).
     */
    void onOrderPlaced(long orderId, int agentId, Symbol symbol, Side side,
                       long price, long remaining);

    /**
     * An order was rejected.
     */
    void onOrderRejected(long orderId, int agentId, Symbol symbol, Side side,
                         RejectReason reason);

    /**
     * An order was cancelled.
     */
    void onOrderCancelled(long orderId, int agentId, Symbol symbol);

    /**
     * A cancel request was rejected (order not found).
     */
    void onCancelRejected(long orderId, RejectReason reason);
}
