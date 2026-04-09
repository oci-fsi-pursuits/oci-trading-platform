package exchange.mcp;

import exchange.sbe.Side;
import exchange.sbe.Symbol;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Tracks an agent's trading state: positions, orders, and P&L.
 * Updated by execution reports from the exchange.
 */
public final class AgentState {

    private static final long SAT = 100_000_000L;

    private final int agentId;
    private final long startingBalance;
    private final AtomicLong nextOrderId = new AtomicLong(2_000_000);

    // Position per symbol: signed quantity (positive=long, negative=short)
    private final ConcurrentHashMap<Symbol, Position> positions = new ConcurrentHashMap<>();

    // Open orders: orderId → order info
    private final ConcurrentHashMap<Long, OpenOrder> openOrders = new ConcurrentHashMap<>();

    // Realized P&L accumulator
    private volatile long realizedPnl;

    public AgentState(int agentId, long startingBalance) {
        this.agentId = agentId;
        this.startingBalance = startingBalance;
    }

    public int agentId() {
        return agentId;
    }

    public long nextOrderId() {
        return nextOrderId.getAndIncrement();
    }

    public void trackOrder(long orderId, Symbol symbol, Side side, long price, long quantity) {
        openOrders.put(orderId, new OpenOrder(orderId, symbol, side, price, quantity));
    }

    /**
     * Process a fill against this agent's position.
     */
    public void onFill(long orderId, Symbol symbol, Side side,
                       long fillPrice, long fillQuantity, long remainingQuantity) {
        Position pos = positions.computeIfAbsent(symbol, s -> new Position());
        pos.applyFill(side, fillPrice, fillQuantity);

        OpenOrder order = openOrders.get(orderId);
        if (order != null) {
            order.remaining -= fillQuantity;
            if (order.remaining <= 0) {
                openOrders.remove(orderId);
            }
        }
    }

    public void onOrderRejected(long orderId) {
        openOrders.remove(orderId);
    }

    public void onCancelAck(long orderId) {
        openOrders.remove(orderId);
    }

    public Map<Symbol, Position> positions() {
        return positions;
    }

    public Map<Long, OpenOrder> openOrders() {
        return openOrders;
    }

    public long balance() {
        return startingBalance + realizedPnl;
    }

    public long startingBalance() {
        return startingBalance;
    }

    public long realizedPnl() {
        return realizedPnl;
    }

    /**
     * Position for a single symbol.
     */
    public static final class Position {
        volatile long quantity; // signed: positive=long, negative=short
        volatile long averageEntryPrice;
        volatile long realizedPnl;

        void applyFill(Side side, long fillPrice, long fillQuantity) {
            long signedQty = side == Side.BUY ? fillQuantity : -fillQuantity;

            if (quantity == 0) {
                quantity = signedQty;
                averageEntryPrice = fillPrice;
            } else if ((quantity > 0 && signedQty > 0) || (quantity < 0 && signedQty < 0)) {
                // Adding to existing position — weighted average entry
                long absOld = Math.abs(quantity);
                long totalQty = absOld + fillQuantity;
                if (totalQty > 0) {
                    averageEntryPrice = (averageEntryPrice * absOld + fillPrice * fillQuantity) / totalQty;
                }
                quantity += signedQty;
            } else {
                // Reducing or flipping position
                long closedQty = Math.min(Math.abs(quantity), fillQuantity);
                long pnlPerUnit = fillPrice - averageEntryPrice;
                if (quantity < 0) pnlPerUnit = -pnlPerUnit;
                realizedPnl += pnlPerUnit * closedQty / SAT;

                quantity += signedQty;
                if (quantity == 0) {
                    averageEntryPrice = 0;
                }
            }
        }

        public long unrealizedPnl(long currentPrice) {
            if (quantity == 0 || currentPrice == 0) return 0;
            long pnlPerUnit = currentPrice - averageEntryPrice;
            if (quantity < 0) pnlPerUnit = -pnlPerUnit;
            return pnlPerUnit * Math.abs(quantity) / SAT;
        }
    }

    /**
     * Mutable open order tracker.
     */
    public static final class OpenOrder {
        public final long orderId;
        public final Symbol symbol;
        public final Side side;
        public final long price;
        public final long quantity;
        public long remaining;

        public OpenOrder(long orderId, Symbol symbol, Side side, long price, long quantity) {
            this.orderId = orderId;
            this.symbol = symbol;
            this.side = side;
            this.price = price;
            this.quantity = quantity;
            this.remaining = quantity;
        }
    }
}
