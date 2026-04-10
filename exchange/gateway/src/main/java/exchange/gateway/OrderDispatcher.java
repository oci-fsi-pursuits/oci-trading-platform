package exchange.gateway;

import exchange.engine.MatchingEngine;
import exchange.sbe.*;
import io.aeron.logbuffer.FragmentHandler;
import io.aeron.logbuffer.Header;
import org.agrona.DirectBuffer;

/**
 * Decodes incoming SBE messages from Aeron and dispatches to the matching engine.
 * Implements FragmentHandler for direct use with Aeron Subscription.poll().
 *
 * Single-threaded: one instance per engine thread. No synchronization needed.
 */
public final class OrderDispatcher implements FragmentHandler {

    private final MatchingEngine engine;

    // Flyweight decoders — reused per message, zero allocation
    private final MessageHeaderDecoder headerDecoder = new MessageHeaderDecoder();
    private final OrderEntryDecoder orderEntryDecoder = new OrderEntryDecoder();
    private final CancelRequestDecoder cancelRequestDecoder = new CancelRequestDecoder();

    public OrderDispatcher(MatchingEngine engine) {
        this.engine = engine;
    }

    @Override
    public void onFragment(DirectBuffer buffer, int offset, int length, Header header) {
        headerDecoder.wrap(buffer, offset);

        int templateId = headerDecoder.templateId();
        int headerLength = headerDecoder.encodedLength();

        switch (templateId) {
            case OrderEntryDecoder.TEMPLATE_ID -> dispatchOrderEntry(buffer, offset, headerLength);
            case CancelRequestDecoder.TEMPLATE_ID -> dispatchCancelRequest(buffer, offset, headerLength);
            default -> { /* unknown message — ignore for forward compat */ }
        }
    }

    private void dispatchOrderEntry(DirectBuffer buffer, int offset, int headerLength) {
        orderEntryDecoder.wrap(buffer, offset + headerLength,
                orderEntryDecoder.sbeBlockLength(), orderEntryDecoder.sbeSchemaVersion());

        // Re-stamp T2 (publishNs) on receipt — ensures nanoTime() is from this JVM,
        // critical for accurate cross-process latency measurement.
        engine.newOrder(
                orderEntryDecoder.orderId(),
                orderEntryDecoder.agentId(),
                orderEntryDecoder.symbol(),
                orderEntryDecoder.side(),
                orderEntryDecoder.orderType(),
                orderEntryDecoder.price(),
                orderEntryDecoder.quantity(),
                orderEntryDecoder.ingestNs(),
                System.nanoTime()
        );
    }

    private void dispatchCancelRequest(DirectBuffer buffer, int offset, int headerLength) {
        cancelRequestDecoder.wrap(buffer, offset + headerLength,
                cancelRequestDecoder.sbeBlockLength(), cancelRequestDecoder.sbeSchemaVersion());

        engine.cancelOrder(
                cancelRequestDecoder.orderId(),
                cancelRequestDecoder.agentId(),
                cancelRequestDecoder.symbol()
        );
    }
}
