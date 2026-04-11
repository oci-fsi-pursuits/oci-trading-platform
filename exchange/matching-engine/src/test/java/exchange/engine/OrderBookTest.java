package exchange.engine;

import exchange.sbe.OrderType;
import exchange.sbe.RejectReason;
import exchange.sbe.Side;
import exchange.sbe.Symbol;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OrderBookTest {

    private static final long SAT = 100_000_000L; // 10^8
    private static final Symbol SYM = Symbol.BTC_USD;

    private OrderPool pool;
    private RecordingListener listener;
    private OrderBook book;

    @BeforeEach
    void setUp() {
        pool = new OrderPool(1024);
        listener = new RecordingListener();
        book = new OrderBook(SYM, pool, listener);
    }

    // --- Limit order resting ---

    @Test
    void limitBuyRestsOnEmptyBook() {
        book.newOrder(1, 0, Side.BUY, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);

        assertEquals(1, listener.placed.size());
        assertEquals(0, listener.fills.size());
        assertEquals(50_000 * SAT, book.bestBidPrice());
        assertEquals(1 * SAT, book.bestBidQuantity());
        assertEquals(0, book.bestAskPrice());
    }

    @Test
    void limitSellRestsOnEmptyBook() {
        book.newOrder(1, 0, Side.SELL, OrderType.LIMIT, 51_000 * SAT, 2 * SAT, 0, 0);

        assertEquals(1, listener.placed.size());
        assertEquals(51_000 * SAT, book.bestAskPrice());
        assertEquals(2 * SAT, book.bestAskQuantity());
    }

    // --- Exact match ---

    @Test
    void exactMatchFillsBothOrders() {
        book.newOrder(1, 0, Side.BUY, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);
        book.newOrder(2, 0, Side.SELL, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);

        assertEquals(1, listener.fills.size());
        Fill fill = listener.fills.get(0);
        assertEquals(1, fill.restingOrderId);
        assertEquals(2, fill.aggressorOrderId);
        assertEquals(50_000 * SAT, fill.fillPrice);
        assertEquals(1 * SAT, fill.fillQuantity);
        assertEquals(0, fill.restingRemaining);
        assertEquals(0, fill.aggressorRemaining);

        // Book should be empty
        assertEquals(0, book.orderCount());
        assertEquals(0, book.bestBidPrice());
        assertEquals(0, book.bestAskPrice());
    }

    // --- Price improvement ---

    @Test
    void buyerGetsFilledAtSellerPriceWhenBetter() {
        // Seller posts at 49,000 (below the buy limit)
        book.newOrder(1, 0, Side.SELL, OrderType.LIMIT, 49_000 * SAT, 1 * SAT, 0, 0);
        // Buyer willing to pay 50,000 but gets filled at 49,000
        book.newOrder(2, 0, Side.BUY, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);

        assertEquals(1, listener.fills.size());
        assertEquals(49_000 * SAT, listener.fills.get(0).fillPrice);
    }

    // --- Partial fills ---

    @Test
    void partialFillLeavesRemainderOnBook() {
        book.newOrder(1, 0, Side.BUY, OrderType.LIMIT, 50_000 * SAT, 3 * SAT, 0, 0);
        book.newOrder(2, 0, Side.SELL, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);

        assertEquals(1, listener.fills.size());
        assertEquals(1 * SAT, listener.fills.get(0).fillQuantity);
        assertEquals(2 * SAT, listener.fills.get(0).restingRemaining);

        // Resting buy order should still be on the book with 2 BTC remaining
        assertEquals(1, book.orderCount());
        assertEquals(50_000 * SAT, book.bestBidPrice());
        assertEquals(2 * SAT, book.bestBidQuantity());
    }

    @Test
    void aggressorSweepsMultiplePriceLevels() {
        // Three sell orders at different prices
        book.newOrder(1, 0, Side.SELL, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);
        book.newOrder(2, 0, Side.SELL, OrderType.LIMIT, 50_100 * SAT, 1 * SAT, 0, 0);
        book.newOrder(3, 0, Side.SELL, OrderType.LIMIT, 50_200 * SAT, 1 * SAT, 0, 0);

        // Large buy sweeps all three levels
        book.newOrder(4, 0, Side.BUY, OrderType.LIMIT, 50_200 * SAT, 3 * SAT, 0, 0);

        assertEquals(3, listener.fills.size());
        // Filled at ascending prices (best ask first)
        assertEquals(50_000 * SAT, listener.fills.get(0).fillPrice);
        assertEquals(50_100 * SAT, listener.fills.get(1).fillPrice);
        assertEquals(50_200 * SAT, listener.fills.get(2).fillPrice);

        assertEquals(0, book.orderCount());
    }

    // --- Price-time priority ---

    @Test
    void timePriorityAtSamePriceLevel() {
        // Three buys at the same price, order 1 is oldest
        book.newOrder(1, 10, Side.BUY, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);
        book.newOrder(2, 20, Side.BUY, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);
        book.newOrder(3, 30, Side.BUY, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);

        // Sell 1 BTC: should match order 1 (oldest)
        book.newOrder(4, 0, Side.SELL, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);

        assertEquals(1, listener.fills.size());
        assertEquals(1, listener.fills.get(0).restingOrderId);

        // Sell another 1 BTC: should match order 2 (next oldest)
        book.newOrder(5, 0, Side.SELL, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);

        assertEquals(2, listener.fills.size());
        assertEquals(2, listener.fills.get(1).restingOrderId);
    }

    @Test
    void pricePriorityBeforeTimePriority() {
        // Buy at 50,000 (first in time)
        book.newOrder(1, 0, Side.BUY, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);
        // Buy at 50,100 (higher price, should match first)
        book.newOrder(2, 0, Side.BUY, OrderType.LIMIT, 50_100 * SAT, 1 * SAT, 0, 0);

        // Sell matches best bid (50,100) first, even though order 1 was earlier
        book.newOrder(3, 0, Side.SELL, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);

        assertEquals(1, listener.fills.size());
        assertEquals(2, listener.fills.get(0).restingOrderId);
        assertEquals(50_100 * SAT, listener.fills.get(0).fillPrice);
    }

    // --- Market orders ---

    @Test
    void marketBuyFillsAtBestAsk() {
        book.newOrder(1, 0, Side.SELL, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);
        book.newOrder(2, 0, Side.BUY, OrderType.MARKET, 0, 1 * SAT, 0, 0);

        assertEquals(1, listener.fills.size());
        assertEquals(50_000 * SAT, listener.fills.get(0).fillPrice);
    }

    @Test
    void marketOrderRejectedWhenNoLiquidity() {
        book.newOrder(1, 0, Side.BUY, OrderType.MARKET, 0, 1 * SAT, 0, 0);

        assertEquals(0, listener.fills.size());
        assertEquals(1, listener.rejections.size());
        assertEquals(RejectReason.INVALID_QUANTITY, listener.rejections.get(0).reason);
    }

    @Test
    void marketOrderPartialFillRejectsRemainder() {
        book.newOrder(1, 0, Side.SELL, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);
        // Try to market buy 2 BTC but only 1 available
        book.newOrder(2, 0, Side.BUY, OrderType.MARKET, 0, 2 * SAT, 0, 0);

        assertEquals(1, listener.fills.size());
        assertEquals(1 * SAT, listener.fills.get(0).fillQuantity);
        // Remainder rejected
        assertEquals(1, listener.rejections.size());
    }

    // --- Cancels ---

    @Test
    void cancelRestingOrder() {
        book.newOrder(1, 7, Side.BUY, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);
        assertEquals(1, book.orderCount());

        book.cancelOrder(1, 7);

        assertEquals(0, book.orderCount());
        assertEquals(1, listener.cancels.size());
        assertEquals(1, listener.cancels.get(0).orderId);
    }

    @Test
    void cancelNonexistentOrderRejected() {
        book.cancelOrder(999, 0);

        assertEquals(1, listener.cancelRejects.size());
        assertEquals(RejectReason.ORDER_NOT_FOUND, listener.cancelRejects.get(0).reason);
    }

    // --- Validation ---

    @Test
    void zeroQuantityRejected() {
        book.newOrder(1, 0, Side.BUY, OrderType.LIMIT, 50_000 * SAT, 0, 0, 0);

        assertEquals(1, listener.rejections.size());
        assertEquals(RejectReason.INVALID_QUANTITY, listener.rejections.get(0).reason);
    }

    @Test
    void zeroPriceLimitOrderRejected() {
        book.newOrder(1, 0, Side.BUY, OrderType.LIMIT, 0, 1 * SAT, 0, 0);

        assertEquals(1, listener.rejections.size());
        assertEquals(RejectReason.INVALID_PRICE, listener.rejections.get(0).reason);
    }

    // --- No self-crossing ---

    @Test
    void limitOrderDoesNotMatchWhenPricesDoNotCross() {
        book.newOrder(1, 0, Side.BUY, OrderType.LIMIT, 49_000 * SAT, 1 * SAT, 0, 0);
        book.newOrder(2, 0, Side.SELL, OrderType.LIMIT, 51_000 * SAT, 1 * SAT, 0, 0);

        assertEquals(0, listener.fills.size());
        assertEquals(2, book.orderCount());
        assertEquals(49_000 * SAT, book.bestBidPrice());
        assertEquals(51_000 * SAT, book.bestAskPrice());
    }

    // --- Market data accessors ---

    @Test
    void lastTradeUpdatedOnFill() {
        book.newOrder(1, 0, Side.BUY, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);
        book.newOrder(2, 0, Side.SELL, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);

        assertEquals(50_000 * SAT, book.lastTradePrice());
        assertEquals(1 * SAT, book.lastTradeQuantity());
        assertTrue(book.lastTradeNs() > 0);
    }

    // --- Pool exhaustion ---

    @Test
    void poolExhaustionRejectsOrder() {
        OrderPool tinyPool = new OrderPool(1);
        OrderBook tinyBook = new OrderBook(SYM, tinyPool, listener);

        tinyBook.newOrder(1, 0, Side.BUY, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);
        tinyBook.newOrder(2, 0, Side.BUY, OrderType.LIMIT, 50_000 * SAT, 1 * SAT, 0, 0);

        assertEquals(1, listener.rejections.size());
        assertEquals(RejectReason.BACKPRESSURE, listener.rejections.get(0).reason);
    }

    // ======== Test helpers ========

    record Fill(long restingOrderId, long aggressorOrderId, int agentId,
                Symbol symbol, Side side, long fillPrice, long fillQuantity,
                long restingRemaining, long aggressorRemaining,
                long aggressorIngestNs, long aggressorPublishNs) {}

    record Placed(long orderId, int agentId, Symbol symbol, Side side,
                  long price, long remaining) {}

    record Rejection(long orderId, int agentId, Symbol symbol, Side side,
                     RejectReason reason) {}

    record Cancel(long orderId, int agentId, Symbol symbol) {}

    record CancelReject(long orderId, RejectReason reason) {}

    static class RecordingListener implements ExecutionListener {
        final List<Fill> fills = new ArrayList<>();
        final List<Placed> placed = new ArrayList<>();
        final List<Rejection> rejections = new ArrayList<>();
        final List<Cancel> cancels = new ArrayList<>();
        final List<CancelReject> cancelRejects = new ArrayList<>();

        @Override
        public void onFill(long restingOrderId, long aggressorOrderId, int agentId,
                           Symbol symbol, Side side, long fillPrice, long fillQuantity,
                           long restingRemaining, long aggressorRemaining,
                           long aggressorIngestNs, long aggressorPublishNs) {
            fills.add(new Fill(restingOrderId, aggressorOrderId, agentId, symbol, side,
                    fillPrice, fillQuantity, restingRemaining, aggressorRemaining,
                    aggressorIngestNs, aggressorPublishNs));
        }

        @Override
        public void onOrderPlaced(long orderId, int agentId, Symbol symbol, Side side,
                                  long price, long remaining) {
            placed.add(new Placed(orderId, agentId, symbol, side, price, remaining));
        }

        @Override
        public void onOrderRejected(long orderId, int agentId, Symbol symbol, Side side,
                                    RejectReason reason) {
            rejections.add(new Rejection(orderId, agentId, symbol, side, reason));
        }

        @Override
        public void onOrderCancelled(long orderId, int agentId, Symbol symbol) {
            cancels.add(new Cancel(orderId, agentId, symbol));
        }

        @Override
        public void onCancelRejected(long orderId, RejectReason reason) {
            cancelRejects.add(new CancelReject(orderId, reason));
        }
    }
}
