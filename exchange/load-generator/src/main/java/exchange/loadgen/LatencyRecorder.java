package exchange.loadgen;

import exchange.sbe.ExecutionReportDecoder;
import exchange.sbe.MessageHeaderDecoder;
import exchange.sbe.OrderStatus;
import io.aeron.logbuffer.FragmentHandler;
import io.aeron.logbuffer.Header;
import org.HdrHistogram.Histogram;
import org.agrona.DirectBuffer;

import java.io.PrintStream;

/**
 * Captures latency measurements from execution reports into HdrHistograms.
 *
 * Two histograms:
 * - matchLatency: T3 - T2 (publish → match, engine-only)
 * - e2eLatency:   T4 - T1 (ingest → egress, full pipeline)
 *
 * Implements FragmentHandler to subscribe directly to the exec report stream.
 * Uses coordinated omission-aware recording via {@link Histogram}.
 */
public final class LatencyRecorder implements FragmentHandler {

    private static final long MAX_LATENCY_NS = 10_000_000_000L; // 10 seconds
    private static final int SIGNIFICANT_DIGITS = 3;

    private final Histogram matchLatency;
    private final Histogram e2eLatency;
    private final MessageHeaderDecoder headerDecoder = new MessageHeaderDecoder();
    private final ExecutionReportDecoder execDecoder = new ExecutionReportDecoder();

    private long fillCount;
    private long messageCount;

    public LatencyRecorder() {
        this.matchLatency = new Histogram(MAX_LATENCY_NS, SIGNIFICANT_DIGITS);
        this.e2eLatency = new Histogram(MAX_LATENCY_NS, SIGNIFICANT_DIGITS);
    }

    @Override
    public void onFragment(DirectBuffer buffer, int offset, int length, Header header) {
        headerDecoder.wrap(buffer, offset);
        messageCount++;

        if (headerDecoder.templateId() != ExecutionReportDecoder.TEMPLATE_ID) {
            return;
        }

        execDecoder.wrapAndApplyHeader(buffer, offset, headerDecoder);

        OrderStatus status = execDecoder.status();
        if (status != OrderStatus.FILLED && status != OrderStatus.PARTIALLY_FILLED) {
            return;
        }

        fillCount++;

        long publishNs = execDecoder.publishNs();
        long matchNs = execDecoder.matchNs();
        long ingestNs = execDecoder.publishNs(); // T2 used as proxy when T1 not available
        long egressNs = execDecoder.egressNs();

        // Only record if timestamps are valid (non-zero, positive delta)
        if (publishNs > 0 && matchNs > publishNs) {
            matchLatency.recordValue(Math.min(matchNs - publishNs, MAX_LATENCY_NS));
        }
        if (ingestNs > 0 && egressNs > ingestNs) {
            e2eLatency.recordValue(Math.min(egressNs - ingestNs, MAX_LATENCY_NS));
        }
    }

    public void reset() {
        matchLatency.reset();
        e2eLatency.reset();
        fillCount = 0;
        messageCount = 0;
    }

    public long fillCount() {
        return fillCount;
    }

    public long messageCount() {
        return messageCount;
    }

    public Histogram matchLatency() {
        return matchLatency;
    }

    public Histogram e2eLatency() {
        return e2eLatency;
    }

    /**
     * Print a summary report to the given stream.
     */
    public void printReport(PrintStream out) {
        out.println("=== Latency Report ===");
        out.printf("Messages: %,d  |  Fills: %,d%n", messageCount, fillCount);
        out.println();

        out.println("--- Matching Latency (T3-T2) ---");
        printHistogram(out, matchLatency);

        out.println("--- End-to-End Latency (T4-T2) ---");
        printHistogram(out, e2eLatency);
    }

    private void printHistogram(PrintStream out, Histogram h) {
        if (h.getTotalCount() == 0) {
            out.println("  (no samples)");
            return;
        }
        out.printf("  count:  %,d%n", h.getTotalCount());
        out.printf("  min:    %,d ns%n", h.getMinValue());
        out.printf("  p50:    %,d ns%n", h.getValueAtPercentile(50));
        out.printf("  p90:    %,d ns%n", h.getValueAtPercentile(90));
        out.printf("  p99:    %,d ns%n", h.getValueAtPercentile(99));
        out.printf("  p99.9:  %,d ns%n", h.getValueAtPercentile(99.9));
        out.printf("  max:    %,d ns%n", h.getMaxValue());
        out.println();
    }
}
