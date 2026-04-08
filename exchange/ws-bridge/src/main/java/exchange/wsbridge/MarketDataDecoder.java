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

        String json = "{\"type\":\"marketData\""
                + ",\"symbol\":\"" + mdDecoder.symbol() + "\""
                + ",\"bestBidPrice\":" + toDecimal(mdDecoder.bestBidPrice())
                + ",\"bestBidQuantity\":" + toDecimal(mdDecoder.bestBidQuantity())
                + ",\"bestAskPrice\":" + toDecimal(mdDecoder.bestAskPrice())
                + ",\"bestAskQuantity\":" + toDecimal(mdDecoder.bestAskQuantity())
                + ",\"lastTradePrice\":" + toDecimal(mdDecoder.lastTradePrice())
                + ",\"lastTradeQuantity\":" + toDecimal(mdDecoder.lastTradeQuantity())
                + ",\"sequenceNumber\":" + mdDecoder.sequenceNumber()
                + ",\"timestampNs\":" + mdDecoder.timestampNs()
                + "}";
        jsonSink.accept(json);
    }

    private void decodeExecReport(DirectBuffer buffer, int offset) {
        execDecoder.wrapAndApplyHeader(buffer, offset, headerDecoder);

        String json = "{\"type\":\"execution\""
                + ",\"orderId\":" + execDecoder.orderId()
                + ",\"agentId\":" + execDecoder.agentId()
                + ",\"symbol\":\"" + execDecoder.symbol() + "\""
                + ",\"side\":\"" + execDecoder.side() + "\""
                + ",\"status\":\"" + execDecoder.status() + "\""
                + ",\"price\":" + toDecimal(execDecoder.price())
                + ",\"quantity\":" + toDecimal(execDecoder.quantity())
                + ",\"lastFillPrice\":" + toDecimal(execDecoder.lastFillPrice())
                + ",\"lastFillQuantity\":" + toDecimal(execDecoder.lastFillQuantity())
                + ",\"remainingQuantity\":" + toDecimal(execDecoder.remainingQuantity())
                + ",\"matchLatencyNs\":" + (execDecoder.matchNs() - execDecoder.publishNs())
                + ",\"egressNs\":" + execDecoder.egressNs()
                + "}";
        jsonSink.accept(json);
    }

    private void decodeHeartbeat(DirectBuffer buffer, int offset) {
        heartbeatDecoder.wrapAndApplyHeader(buffer, offset, headerDecoder);

        String json = "{\"type\":\"heartbeat\""
                + ",\"sourceId\":" + heartbeatDecoder.sourceId()
                + ",\"sequenceNumber\":" + heartbeatDecoder.sequenceNumber()
                + ",\"timestampNs\":" + heartbeatDecoder.timestampNs()
                + "}";
        jsonSink.accept(json);
    }

    /**
     * Convert fixed-point int64 (8 decimal places) to decimal string.
     * Avoids BigDecimal allocation on the hot path.
     */
    static String toDecimal(long fixedPoint) {
        if (fixedPoint == 0) {
            return "0";
        }

        boolean negative = fixedPoint < 0;
        long abs = negative ? -fixedPoint : fixedPoint;
        long whole = abs / FIXED_POINT_SCALE;
        long frac = abs % FIXED_POINT_SCALE;

        if (frac == 0) {
            return (negative ? "-" : "") + whole;
        }

        // Format fractional part with leading zeros, strip trailing zeros
        String fracStr = String.format("%08d", frac);
        int lastNonZero = fracStr.length() - 1;
        while (lastNonZero > 0 && fracStr.charAt(lastNonZero) == '0') {
            lastNonZero--;
        }

        return (negative ? "-" : "") + whole + "." + fracStr.substring(0, lastNonZero + 1);
    }
}
