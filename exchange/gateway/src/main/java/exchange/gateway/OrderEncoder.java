package exchange.gateway;

import exchange.sbe.*;
import io.aeron.Publication;
import org.agrona.concurrent.UnsafeBuffer;

import java.nio.ByteBuffer;

/**
 * Encodes OrderEntry and CancelRequest messages and publishes to Aeron.
 * Used by the load generator and any external order source.
 */
public final class OrderEncoder {

    private static final int BUFFER_SIZE = 256;
    private static final int HEADER_LENGTH = MessageHeaderEncoder.ENCODED_LENGTH;

    private final Publication publication;
    private final UnsafeBuffer buffer = new UnsafeBuffer(ByteBuffer.allocateDirect(BUFFER_SIZE));
    private final MessageHeaderEncoder headerEncoder = new MessageHeaderEncoder();
    private final OrderEntryEncoder orderEntryEncoder = new OrderEntryEncoder();
    private final CancelRequestEncoder cancelRequestEncoder = new CancelRequestEncoder();

    public OrderEncoder(Publication publication) {
        this.publication = publication;
    }

    /**
     * Encode and publish an order entry. Returns the Aeron offer result.
     */
    public long submitOrder(long orderId, int agentId, Symbol symbol, Side side,
                            OrderType orderType, long price, long quantity) {
        long ingestNs = System.nanoTime();

        orderEntryEncoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        orderEntryEncoder.orderId(orderId)
                .agentId(agentId)
                .symbol(symbol)
                .side(side)
                .orderType(orderType)
                .price(price)
                .quantity(quantity)
                .ingestNs(ingestNs)
                .publishNs(System.nanoTime());

        return publication.offer(buffer, 0, HEADER_LENGTH + OrderEntryEncoder.BLOCK_LENGTH);
    }

    /**
     * Encode and publish a cancel request. Returns the Aeron offer result.
     */
    public long cancelOrder(long orderId, int agentId, Symbol symbol) {
        cancelRequestEncoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        cancelRequestEncoder.orderId(orderId)
                .agentId(agentId)
                .symbol(symbol)
                .timestampNs(System.nanoTime());

        return publication.offer(buffer, 0, HEADER_LENGTH + CancelRequestEncoder.BLOCK_LENGTH);
    }
}
