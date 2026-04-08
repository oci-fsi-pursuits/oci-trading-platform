package exchange.loadgen;

import exchange.sbe.*;
import org.agrona.concurrent.UnsafeBuffer;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.*;

class LatencyRecorderTest {

    private static final int HEADER_LENGTH = MessageHeaderEncoder.ENCODED_LENGTH;

    @Test
    void recordsMatchLatencyFromFill() {
        LatencyRecorder recorder = new LatencyRecorder();

        UnsafeBuffer buffer = new UnsafeBuffer(ByteBuffer.allocate(256));
        MessageHeaderEncoder headerEncoder = new MessageHeaderEncoder();
        ExecutionReportEncoder encoder = new ExecutionReportEncoder();

        long publishNs = 1_000_000L;
        long matchNs = 1_000_500L;    // 500ns matching latency
        long egressNs = 1_001_000L;    // 1µs end-to-end

        encoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        encoder.orderId(1).agentId(0)
               .symbol(Symbol.BTC_USD).side(Side.BUY)
               .orderType(OrderType.LIMIT)
               .price(0).quantity(0)
               .filledQuantity(0).remainingQuantity(0)
               .lastFillPrice(0).lastFillQuantity(0)
               .status(OrderStatus.FILLED)
               .rejectReason(RejectReason.NONE)
               .publishNs(publishNs)
               .matchNs(matchNs)
               .egressNs(egressNs);

        recorder.onFragment(buffer, 0, HEADER_LENGTH + ExecutionReportEncoder.BLOCK_LENGTH, null);

        assertEquals(1, recorder.fillCount());
        assertEquals(1, recorder.messageCount());
        assertEquals(1, recorder.matchLatency().getTotalCount());
        assertEquals(500, recorder.matchLatency().getValueAtPercentile(50));
    }

    @Test
    void ignoresNonFillMessages() {
        LatencyRecorder recorder = new LatencyRecorder();

        UnsafeBuffer buffer = new UnsafeBuffer(ByteBuffer.allocate(256));
        MessageHeaderEncoder headerEncoder = new MessageHeaderEncoder();
        ExecutionReportEncoder encoder = new ExecutionReportEncoder();

        encoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        encoder.orderId(1).agentId(0)
               .symbol(Symbol.BTC_USD).side(Side.BUY)
               .orderType(OrderType.LIMIT)
               .price(0).quantity(0)
               .filledQuantity(0).remainingQuantity(0)
               .lastFillPrice(0).lastFillQuantity(0)
               .status(OrderStatus.NEW)
               .rejectReason(RejectReason.NONE)
               .publishNs(0).matchNs(0).egressNs(0);

        recorder.onFragment(buffer, 0, HEADER_LENGTH + ExecutionReportEncoder.BLOCK_LENGTH, null);

        assertEquals(0, recorder.fillCount());
        assertEquals(1, recorder.messageCount());
        assertEquals(0, recorder.matchLatency().getTotalCount());
    }

    @Test
    void ignoresNonExecutionReportTemplates() {
        LatencyRecorder recorder = new LatencyRecorder();

        UnsafeBuffer buffer = new UnsafeBuffer(ByteBuffer.allocate(256));
        MessageHeaderEncoder headerEncoder = new MessageHeaderEncoder();
        CancelAckEncoder encoder = new CancelAckEncoder();

        encoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        encoder.orderId(1).symbol(Symbol.BTC_USD).timestampNs(0);

        recorder.onFragment(buffer, 0, HEADER_LENGTH + CancelAckEncoder.BLOCK_LENGTH, null);

        assertEquals(0, recorder.fillCount());
        assertEquals(1, recorder.messageCount());
    }

    @Test
    void resetClearsAll() {
        LatencyRecorder recorder = new LatencyRecorder();

        UnsafeBuffer buffer = new UnsafeBuffer(ByteBuffer.allocate(256));
        MessageHeaderEncoder headerEncoder = new MessageHeaderEncoder();
        ExecutionReportEncoder encoder = new ExecutionReportEncoder();

        encoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        encoder.orderId(1).agentId(0)
               .symbol(Symbol.BTC_USD).side(Side.BUY)
               .orderType(OrderType.LIMIT)
               .price(0).quantity(0)
               .filledQuantity(0).remainingQuantity(0)
               .lastFillPrice(0).lastFillQuantity(0)
               .status(OrderStatus.FILLED)
               .rejectReason(RejectReason.NONE)
               .publishNs(1000).matchNs(2000).egressNs(3000);

        recorder.onFragment(buffer, 0, HEADER_LENGTH + ExecutionReportEncoder.BLOCK_LENGTH, null);
        assertEquals(1, recorder.fillCount());

        recorder.reset();
        assertEquals(0, recorder.fillCount());
        assertEquals(0, recorder.messageCount());
        assertEquals(0, recorder.matchLatency().getTotalCount());
    }
}
