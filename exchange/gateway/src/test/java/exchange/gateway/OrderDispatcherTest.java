package exchange.gateway;

import exchange.engine.MatchingEngine;
import exchange.engine.OrderBook;
import exchange.sbe.*;
import org.agrona.concurrent.UnsafeBuffer;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests the SBE decode → engine dispatch pipeline without Aeron transport.
 * Encodes messages into a buffer, then feeds them to the dispatcher.
 */
class OrderDispatcherTest {

    private static final long SAT = 100_000_000L;
    private static final int HEADER_LENGTH = MessageHeaderEncoder.ENCODED_LENGTH;

    @Test
    void dispatchesOrderEntryToEngine() {
        RecordingListener listener = new RecordingListener();
        MatchingEngine engine = new MatchingEngine(listener, 1024);
        OrderDispatcher dispatcher = new OrderDispatcher(engine);

        // Encode an order into a buffer
        UnsafeBuffer buffer = new UnsafeBuffer(ByteBuffer.allocate(256));
        MessageHeaderEncoder headerEncoder = new MessageHeaderEncoder();
        OrderEntryEncoder encoder = new OrderEntryEncoder();

        encoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        encoder.orderId(1)
               .agentId(0)
               .symbol(Symbol.BTC_USD)
               .side(Side.BUY)
               .orderType(OrderType.LIMIT)
               .price(50_000 * SAT)
               .quantity(1 * SAT)
               .ingestNs(1000)
               .publishNs(2000);

        int length = HEADER_LENGTH + OrderEntryEncoder.BLOCK_LENGTH;

        // Feed to dispatcher as if it came from Aeron
        dispatcher.onFragment(buffer, 0, length, null);

        // Verify order was dispatched to engine and placed on book
        assertEquals(1, listener.events.size());
        assertEquals("PLACED:1", listener.events.get(0));

        OrderBook book = engine.book(Symbol.BTC_USD);
        assertEquals(50_000 * SAT, book.bestBidPrice());
    }

    @Test
    void dispatchesCancelRequestToEngine() {
        RecordingListener listener = new RecordingListener();
        MatchingEngine engine = new MatchingEngine(listener, 1024);
        OrderDispatcher dispatcher = new OrderDispatcher(engine);

        UnsafeBuffer buffer = new UnsafeBuffer(ByteBuffer.allocate(256));
        MessageHeaderEncoder headerEncoder = new MessageHeaderEncoder();

        // First, place an order directly
        OrderEntryEncoder orderEncoder = new OrderEntryEncoder();
        orderEncoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        orderEncoder.orderId(1).agentId(5).symbol(Symbol.ETH_USD)
                .side(Side.SELL).orderType(OrderType.LIMIT)
                .price(3000 * SAT).quantity(2 * SAT)
                .ingestNs(0).publishNs(0);
        dispatcher.onFragment(buffer, 0, HEADER_LENGTH + OrderEntryEncoder.BLOCK_LENGTH, null);

        assertEquals(1, engine.book(Symbol.ETH_USD).orderCount());

        // Now cancel it via SBE message
        CancelRequestEncoder cancelEncoder = new CancelRequestEncoder();
        cancelEncoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        cancelEncoder.orderId(1).agentId(5).symbol(Symbol.ETH_USD).timestampNs(0);
        dispatcher.onFragment(buffer, 0, HEADER_LENGTH + CancelRequestEncoder.BLOCK_LENGTH, null);

        assertEquals(0, engine.book(Symbol.ETH_USD).orderCount());
        assertEquals("CANCELLED:1", listener.events.get(1));
    }

    @Test
    void unknownTemplateIdIsIgnored() {
        RecordingListener listener = new RecordingListener();
        MatchingEngine engine = new MatchingEngine(listener, 1024);
        OrderDispatcher dispatcher = new OrderDispatcher(engine);

        // Write a header with a bogus template ID
        UnsafeBuffer buffer = new UnsafeBuffer(ByteBuffer.allocate(64));
        MessageHeaderEncoder headerEncoder = new MessageHeaderEncoder();
        headerEncoder.wrap(buffer, 0);
        headerEncoder.blockLength((short) 0)
                .templateId((short) 999)
                .schemaId(OrderEntryEncoder.SCHEMA_ID)
                .version(OrderEntryEncoder.SCHEMA_VERSION);

        // Should not throw
        dispatcher.onFragment(buffer, 0, HEADER_LENGTH, null);
        assertTrue(listener.events.isEmpty());
    }

    /**
     * Minimal listener that records events as strings for easy assertion.
     */
    static class RecordingListener implements exchange.engine.ExecutionListener {
        final List<String> events = new ArrayList<>();

        @Override
        public void onFill(long restingOrderId, long aggressorOrderId, int agentId,
                           Symbol symbol, Side side, long fillPrice, long fillQuantity,
                           long restingRemaining, long aggressorRemaining,
                           long aggressorIngestNs, long aggressorPublishNs) {
            events.add("FILL:" + restingOrderId + "x" + aggressorOrderId);
        }

        @Override
        public void onOrderPlaced(long orderId, int agentId, Symbol symbol, Side side,
                                  long price, long remaining) {
            events.add("PLACED:" + orderId);
        }

        @Override
        public void onOrderRejected(long orderId, int agentId, Symbol symbol, Side side,
                                    exchange.sbe.RejectReason reason) {
            events.add("REJECTED:" + orderId + ":" + reason);
        }

        @Override
        public void onOrderCancelled(long orderId, int agentId, Symbol symbol) {
            events.add("CANCELLED:" + orderId);
        }

        @Override
        public void onCancelRejected(long orderId, exchange.sbe.RejectReason reason) {
            events.add("CANCEL_REJECTED:" + orderId);
        }
    }
}
