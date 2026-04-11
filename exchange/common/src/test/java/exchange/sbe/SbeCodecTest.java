package exchange.sbe;

import org.agrona.concurrent.UnsafeBuffer;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Smoke test: encode an OrderEntry, decode it, verify round-trip fidelity.
 * This validates the SBE schema → codegen → runtime pipeline works end to end.
 */
class SbeCodecTest {

    private static final int BUFFER_SIZE = 256;
    private static final long SATOSHI = 100_000_000L; // 10^8

    @Test
    void orderEntryRoundTrip() {
        UnsafeBuffer buffer = new UnsafeBuffer(ByteBuffer.allocate(BUFFER_SIZE));

        // Encode
        MessageHeaderEncoder headerEncoder = new MessageHeaderEncoder();
        OrderEntryEncoder encoder = new OrderEntryEncoder();

        encoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        encoder.orderId(42L)
               .agentId(7)
               .symbol(Symbol.BTC_USD)
               .side(Side.BUY)
               .orderType(OrderType.LIMIT)
               .price(50_000L * SATOSHI)
               .quantity(1L * SATOSHI)
               .ingestNs(1_000_000L)
               .publishNs(1_000_500L);

        // Decode
        MessageHeaderDecoder headerDecoder = new MessageHeaderDecoder();
        OrderEntryDecoder decoder = new OrderEntryDecoder();

        headerDecoder.wrap(buffer, 0);
        assertEquals(OrderEntryEncoder.TEMPLATE_ID, headerDecoder.templateId());
        assertEquals(OrderEntryEncoder.SCHEMA_ID, headerDecoder.schemaId());

        decoder.wrapAndApplyHeader(buffer, 0, headerDecoder);
        assertEquals(42L, decoder.orderId());
        assertEquals(7, decoder.agentId());
        assertEquals(Symbol.BTC_USD, decoder.symbol());
        assertEquals(Side.BUY, decoder.side());
        assertEquals(OrderType.LIMIT, decoder.orderType());
        assertEquals(50_000L * SATOSHI, decoder.price());
        assertEquals(1L * SATOSHI, decoder.quantity());
        assertEquals(1_000_000L, decoder.ingestNs());
        assertEquals(1_000_500L, decoder.publishNs());
    }

    @Test
    void executionReportRoundTrip() {
        UnsafeBuffer buffer = new UnsafeBuffer(ByteBuffer.allocate(BUFFER_SIZE));

        MessageHeaderEncoder headerEncoder = new MessageHeaderEncoder();
        ExecutionReportEncoder encoder = new ExecutionReportEncoder();

        encoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        encoder.orderId(42L)
               .agentId(7)
               .symbol(Symbol.BTC_USD)
               .side(Side.BUY)
               .orderType(OrderType.LIMIT)
               .price(50_000L * SATOSHI)
               .quantity(1L * SATOSHI)
               .filledQuantity(5000_0000L) // 0.5 BTC
               .remainingQuantity(5000_0000L)
               .lastFillPrice(50_000L * SATOSHI)
               .lastFillQuantity(5000_0000L)
               .status(OrderStatus.PARTIALLY_FILLED)
               .rejectReason(RejectReason.NONE)
               .publishNs(1_000_000L)
               .matchNs(1_000_200L)
               .egressNs(1_000_400L)
               .ingestNs(999_800L);

        MessageHeaderDecoder headerDecoder = new MessageHeaderDecoder();
        ExecutionReportDecoder decoder = new ExecutionReportDecoder();

        decoder.wrapAndApplyHeader(buffer, 0, headerDecoder);
        assertEquals(42L, decoder.orderId());
        assertEquals(OrderStatus.PARTIALLY_FILLED, decoder.status());
        assertEquals(RejectReason.NONE, decoder.rejectReason());
        assertEquals(1_000_200L, decoder.matchNs());
        // Matching latency: matchNs - publishNs = 200ns
        assertEquals(200L, decoder.matchNs() - decoder.publishNs());
        // E2E latency: egressNs - ingestNs = 600ns
        assertEquals(999_800L, decoder.ingestNs());
        assertEquals(600L, decoder.egressNs() - decoder.ingestNs());
    }

    @Test
    void marketDataSnapshotRoundTrip() {
        UnsafeBuffer buffer = new UnsafeBuffer(ByteBuffer.allocate(BUFFER_SIZE));

        MessageHeaderEncoder headerEncoder = new MessageHeaderEncoder();
        MarketDataSnapshotEncoder encoder = new MarketDataSnapshotEncoder();

        encoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        encoder.symbol(Symbol.ETH_USD)
               .bestBidPrice(3_000L * SATOSHI)
               .bestBidQuantity(10L * SATOSHI)
               .bestAskPrice(3_001L * SATOSHI)
               .bestAskQuantity(5L * SATOSHI)
               .lastTradePrice(3_000L * SATOSHI)
               .lastTradeQuantity(2L * SATOSHI)
               .lastTradeNs(System.nanoTime())
               .sequenceNumber(1L)
               .timestampNs(System.nanoTime());

        MessageHeaderDecoder headerDecoder = new MessageHeaderDecoder();
        MarketDataSnapshotDecoder decoder = new MarketDataSnapshotDecoder();

        decoder.wrapAndApplyHeader(buffer, 0, headerDecoder);
        assertEquals(Symbol.ETH_USD, decoder.symbol());
        assertEquals(3_000L * SATOSHI, decoder.bestBidPrice());
        assertEquals(3_001L * SATOSHI, decoder.bestAskPrice());
        // Spread = 1 USD in fixed-point
        assertEquals(1L * SATOSHI, decoder.bestAskPrice() - decoder.bestBidPrice());
    }
}
