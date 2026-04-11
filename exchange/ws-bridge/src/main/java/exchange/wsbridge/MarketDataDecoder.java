package exchange.wsbridge;

import exchange.sbe.*;
import io.aeron.logbuffer.FragmentHandler;
import io.aeron.logbuffer.Header;
import org.agrona.DirectBuffer;

import java.util.function.Consumer;

/**
 * Decodes SBE messages from Aeron and converts to JSON strings for WebSocket broadcast.
 * Handles market data snapshots, execution reports, cancel acks/rejects, and heartbeats.
 */
public final class MarketDataDecoder implements FragmentHandler {

    private static final long FIXED_POINT_SCALE = 100_000_000L;

    private final Consumer<String> jsonSink;
    private final MessageHeaderDecoder headerDecoder = new MessageHeaderDecoder();
    private final MarketDataSnapshotDecoder mdDecoder = new MarketDataSnapshotDecoder();
    private final ExecutionReportDecoder execDecoder = new ExecutionReportDecoder();
    private final HeartbeatDecoder heartbeatDecoder = new HeartbeatDecoder();

    // Reusable StringBuilder — single-threaded, no contention
    private final StringBuilder sb = new StringBuilder(512);

    public MarketDataDecoder(Consumer<String> jsonSink) {
        this.jsonSink = jsonSink;
    }

    @Override
    public void onFragment(DirectBuffer buffer, int offset, int length, Header header) {
        headerDecoder.wrap(buffer, offset);

        switch (headerDecoder.templateId()) {
            case MarketDataSnapshotDecoder.TEMPLATE_ID -> decodeMarketData(buffer, offset);
            case ExecutionReportDecoder.TEMPLATE_ID -> decodeExecReport(buffer, offset);
            case HeartbeatDecoder.TEMPLATE_ID -> decodeHeartbeat(buffer, offset);
            default -> { /* forward compat */ }
        }
    }

    private void decodeMarketData(DirectBuffer buffer, int offset) {
        mdDecoder.wrapAndApplyHeader(buffer, offset, headerDecoder);

        sb.setLength(0);
        sb.append("{\"type\":\"marketData\",\"symbol\":\"").append(mdDecoder.symbol())
          .append("\",\"bestBidPrice\":");
        appendDecimal(sb, mdDecoder.bestBidPrice());
        sb.append(",\"bestBidQuantity\":");
        appendDecimal(sb, mdDecoder.bestBidQuantity());
        sb.append(",\"bestAskPrice\":");
        appendDecimal(sb, mdDecoder.bestAskPrice());
        sb.append(",\"bestAskQuantity\":");
        appendDecimal(sb, mdDecoder.bestAskQuantity());
        sb.append(",\"lastTradePrice\":");
        appendDecimal(sb, mdDecoder.lastTradePrice());
        sb.append(",\"lastTradeQuantity\":");
        appendDecimal(sb, mdDecoder.lastTradeQuantity());
        sb.append(",\"sequenceNumber\":").append(mdDecoder.sequenceNumber())
          .append(",\"timestampNs\":").append(mdDecoder.timestampNs())
          .append('}');
        jsonSink.accept(sb.toString());
    }

    private void decodeExecReport(DirectBuffer buffer, int offset) {
        execDecoder.wrapAndApplyHeader(buffer, offset, headerDecoder);

        sb.setLength(0);
        sb.append("{\"type\":\"execution\",\"orderId\":").append(execDecoder.orderId())
          .append(",\"agentId\":").append(execDecoder.agentId())
          .append(",\"symbol\":\"").append(execDecoder.symbol())
          .append("\",\"side\":\"").append(execDecoder.side())
          .append("\",\"status\":\"").append(execDecoder.status())
          .append("\",\"price\":");
        appendDecimal(sb, execDecoder.price());
        sb.append(",\"quantity\":");
        appendDecimal(sb, execDecoder.quantity());
        sb.append(",\"lastFillPrice\":");
        appendDecimal(sb, execDecoder.lastFillPrice());
        sb.append(",\"lastFillQuantity\":");
        appendDecimal(sb, execDecoder.lastFillQuantity());
        sb.append(",\"remainingQuantity\":");
        appendDecimal(sb, execDecoder.remainingQuantity());
        long matchLatencyNs = Math.max(0, execDecoder.matchNs() - execDecoder.publishNs());
        long ingestNs = execDecoder.ingestNs();
        sb.append(",\"matchLatencyNs\":").append(matchLatencyNs)
          .append(",\"egressNs\":").append(execDecoder.egressNs())
          .append(",\"ingestNs\":").append(ingestNs)
          .append(",\"publishNs\":").append(execDecoder.publishNs())
          .append(",\"matchNs\":").append(execDecoder.matchNs());
        if (ingestNs > 0) {
            sb.append(",\"e2eLatencyNs\":").append(Math.max(0, execDecoder.egressNs() - ingestNs));
        }
        sb.append('}');
        jsonSink.accept(sb.toString());
    }

    private void decodeHeartbeat(DirectBuffer buffer, int offset) {
        heartbeatDecoder.wrapAndApplyHeader(buffer, offset, headerDecoder);

        sb.setLength(0);
        sb.append("{\"type\":\"heartbeat\",\"sourceId\":").append(heartbeatDecoder.sourceId())
          .append(",\"sequenceNumber\":").append(heartbeatDecoder.sequenceNumber())
          .append(",\"timestampNs\":").append(heartbeatDecoder.timestampNs())
          .append('}');
        jsonSink.accept(sb.toString());
    }

    private static final int FRAC_DIGITS = 8;

    /**
     * Append fixed-point int64 (8 decimal places) directly to StringBuilder.
     * Zero allocation — no intermediate String objects, no String.format().
     */
    static void appendDecimal(StringBuilder sb, long fixedPoint) {
        if (fixedPoint == 0) {
            sb.append('0');
            return;
        }

        if (fixedPoint < 0) {
            sb.append('-');
            fixedPoint = -fixedPoint;
        }

        long whole = fixedPoint / FIXED_POINT_SCALE;
        long frac = fixedPoint % FIXED_POINT_SCALE;

        sb.append(whole);

        if (frac == 0) {
            return;
        }

        sb.append('.');

        // Write fractional digits with leading zeros, track last non-zero
        int lastNonZero = sb.length();
        long divisor = FIXED_POINT_SCALE / 10;
        for (int i = 0; i < FRAC_DIGITS; i++) {
            int digit = (int) (frac / divisor);
            sb.append((char) ('0' + digit));
            if (digit != 0) {
                lastNonZero = sb.length();
            }
            frac %= divisor;
            divisor /= 10;
        }

        // Strip trailing zeros
        sb.setLength(lastNonZero);
    }

    /**
     * Convert fixed-point int64 (8 decimal places) to decimal string.
     * Kept for test compatibility.
     */
    static String toDecimal(long fixedPoint) {
        StringBuilder buf = new StringBuilder(24);
        appendDecimal(buf, fixedPoint);
        return buf.toString();
    }
}
