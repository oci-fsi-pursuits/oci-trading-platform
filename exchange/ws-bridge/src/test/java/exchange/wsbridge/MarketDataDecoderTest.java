package exchange.wsbridge;

import exchange.sbe.*;
import org.agrona.concurrent.UnsafeBuffer;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MarketDataDecoderTest {

    private static final long SAT = 100_000_000L;
    private static final int HEADER_LENGTH = MessageHeaderEncoder.ENCODED_LENGTH;

    @Test
    void decodesMarketDataToJson() {
        List<String> messages = new ArrayList<>();
        MarketDataDecoder decoder = new MarketDataDecoder(messages::add);

        UnsafeBuffer buffer = new UnsafeBuffer(ByteBuffer.allocate(256));
        MessageHeaderEncoder headerEncoder = new MessageHeaderEncoder();
        MarketDataSnapshotEncoder encoder = new MarketDataSnapshotEncoder();

        encoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        encoder.symbol(Symbol.BTC_USD)
               .bestBidPrice(50_000 * SAT)
               .bestBidQuantity(SAT / 2)      // 0.5
               .bestAskPrice(50_001 * SAT)
               .bestAskQuantity(SAT / 4)      // 0.25
               .lastTradePrice(50_000 * SAT)
               .lastTradeQuantity(SAT / 10)   // 0.1
               .lastTradeNs(12345)
               .sequenceNumber(1)
               .timestampNs(99999);

        decoder.onFragment(buffer, 0, HEADER_LENGTH + MarketDataSnapshotEncoder.BLOCK_LENGTH, null);

        assertEquals(1, messages.size());
        String json = messages.get(0);
        assertTrue(json.contains("\"type\":\"marketData\""));
        assertTrue(json.contains("\"symbol\":\"BTC_USD\""));
        assertTrue(json.contains("\"bestBidPrice\":50000"));
        assertTrue(json.contains("\"bestAskPrice\":50001"));
        assertTrue(json.contains("\"bestBidQuantity\":0.5"));
        assertTrue(json.contains("\"bestAskQuantity\":0.25"));
        assertTrue(json.contains("\"lastTradeQuantity\":0.1"));
    }

    @Test
    void decodesExecutionReportToJson() {
        List<String> messages = new ArrayList<>();
        MarketDataDecoder decoder = new MarketDataDecoder(messages::add);

        UnsafeBuffer buffer = new UnsafeBuffer(ByteBuffer.allocate(256));
        MessageHeaderEncoder headerEncoder = new MessageHeaderEncoder();
        ExecutionReportEncoder encoder = new ExecutionReportEncoder();

        encoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        encoder.orderId(42).agentId(7)
               .symbol(Symbol.ETH_USD).side(Side.BUY)
               .orderType(OrderType.LIMIT)
               .price(3000 * SAT).quantity(SAT)
               .filledQuantity(0).remainingQuantity(0)
               .lastFillPrice(3000 * SAT).lastFillQuantity(SAT)
               .status(OrderStatus.FILLED)
               .rejectReason(RejectReason.NONE)
               .publishNs(1000).matchNs(1500).egressNs(2000)
               .ingestNs(800);

        decoder.onFragment(buffer, 0, HEADER_LENGTH + ExecutionReportEncoder.BLOCK_LENGTH, null);

        assertEquals(1, messages.size());
        String json = messages.get(0);
        assertTrue(json.contains("\"type\":\"execution\""));
        assertTrue(json.contains("\"orderId\":42"));
        assertTrue(json.contains("\"status\":\"FILLED\""));
        assertTrue(json.contains("\"matchLatencyNs\":500"));
        assertTrue(json.contains("\"ingestNs\":800"));
        assertTrue(json.contains("\"publishNs\":1000"));
        assertTrue(json.contains("\"matchNs\":1500"));
        assertTrue(json.contains("\"e2eLatencyNs\":1200"));
    }

    @Test
    void toDecimalFormatsCorrectly() {
        assertEquals("0", MarketDataDecoder.toDecimal(0));
        assertEquals("1", MarketDataDecoder.toDecimal(SAT));
        assertEquals("50000", MarketDataDecoder.toDecimal(50_000 * SAT));
        assertEquals("0.5", MarketDataDecoder.toDecimal(SAT / 2));
        assertEquals("0.25", MarketDataDecoder.toDecimal(SAT / 4));
        assertEquals("0.1", MarketDataDecoder.toDecimal(SAT / 10));
        assertEquals("0.01", MarketDataDecoder.toDecimal(SAT / 100));
        assertEquals("123.456", MarketDataDecoder.toDecimal(123_45600000L));
        assertEquals("-50000", MarketDataDecoder.toDecimal(-50_000 * SAT));
        assertEquals("-0.5", MarketDataDecoder.toDecimal(-SAT / 2));
    }
}
