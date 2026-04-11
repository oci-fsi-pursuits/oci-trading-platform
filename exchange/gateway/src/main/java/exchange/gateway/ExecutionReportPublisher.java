package exchange.gateway;

import exchange.engine.ExecutionListener;
import exchange.engine.OrderBook;
import exchange.sbe.*;
import io.aeron.Publication;
import org.agrona.concurrent.UnsafeBuffer;

import java.nio.ByteBuffer;
import java.util.function.Function;

/**
 * Encodes matching engine events as SBE messages and publishes to Aeron.
 * Also publishes market data snapshots after each fill.
 *
 * Single-threaded — called synchronously by the matching engine during order processing.
 */
public final class ExecutionReportPublisher implements ExecutionListener {

    private static final int BUFFER_SIZE = 512;
    private static final long MAX_BACKPRESSURE_NS = 100_000L; // 100µs
    private static final int HEADER_LENGTH = MessageHeaderEncoder.ENCODED_LENGTH;

    private final Publication execPubIpc;
    private final Publication execPubUdp; // nullable — only set when remote clients configured
    private final Publication marketDataPublication;
    private final Function<Symbol, OrderBook> bookLookup;

    // Reusable encode buffer — single-threaded, no contention
    private final UnsafeBuffer buffer = new UnsafeBuffer(ByteBuffer.allocateDirect(BUFFER_SIZE));
    private final MessageHeaderEncoder headerEncoder = new MessageHeaderEncoder();
    private final ExecutionReportEncoder execEncoder = new ExecutionReportEncoder();
    private final CancelAckEncoder cancelAckEncoder = new CancelAckEncoder();
    private final CancelRejectEncoder cancelRejectEncoder = new CancelRejectEncoder();
    private final MarketDataSnapshotEncoder mdEncoder = new MarketDataSnapshotEncoder();

    private long sequenceNumber;

    public ExecutionReportPublisher(Publication execPubIpc,
                                    Publication execPubUdp,
                                    Publication marketDataPublication,
                                    Function<Symbol, OrderBook> bookLookup) {
        this.execPubIpc = execPubIpc;
        this.execPubUdp = execPubUdp;
        this.marketDataPublication = marketDataPublication;
        this.bookLookup = bookLookup;
    }

    @Override
    public void onFill(long restingOrderId, long aggressorOrderId, int agentId,
                       Symbol symbol, Side side, long fillPrice, long fillQuantity,
                       long restingRemaining, long aggressorRemaining,
                       long aggressorIngestNs, long aggressorPublishNs) {
        long matchNs = System.nanoTime();

        // Aggressor execution report
        encodeExecutionReport(aggressorOrderId, agentId, symbol, side,
                OrderType.NULL_VAL, 0, 0,
                0, aggressorRemaining,
                fillPrice, fillQuantity,
                aggressorRemaining == 0 ? OrderStatus.FILLED : OrderStatus.PARTIALLY_FILLED,
                RejectReason.NONE, aggressorIngestNs, aggressorPublishNs, matchNs);
        offerExec(HEADER_LENGTH + ExecutionReportEncoder.BLOCK_LENGTH);

        // Resting order execution report (opposite side) — ingestNs=0 signals no T1 available
        encodeExecutionReport(restingOrderId, 0, symbol,
                side == Side.BUY ? Side.SELL : Side.BUY,
                OrderType.NULL_VAL, 0, 0,
                0, restingRemaining,
                fillPrice, fillQuantity,
                restingRemaining == 0 ? OrderStatus.FILLED : OrderStatus.PARTIALLY_FILLED,
                RejectReason.NONE, 0, aggressorPublishNs, matchNs);
        offerExec(HEADER_LENGTH + ExecutionReportEncoder.BLOCK_LENGTH);

        publishMarketData(symbol);
    }

    @Override
    public void onOrderPlaced(long orderId, int agentId, Symbol symbol, Side side,
                              long price, long remaining) {
        long now = System.nanoTime();
        encodeExecutionReport(orderId, agentId, symbol, side,
                OrderType.LIMIT, price, remaining,
                0, remaining, 0, 0,
                OrderStatus.NEW, RejectReason.NONE, 0, now, now);
        offerExec(HEADER_LENGTH + ExecutionReportEncoder.BLOCK_LENGTH);

        publishMarketData(symbol);
    }

    @Override
    public void onOrderRejected(long orderId, int agentId, Symbol symbol, Side side,
                                RejectReason reason) {
        long now = System.nanoTime();
        encodeExecutionReport(orderId, agentId, symbol, side,
                OrderType.NULL_VAL, 0, 0,
                0, 0, 0, 0,
                OrderStatus.REJECTED, reason, 0, now, now);
        offerExec(HEADER_LENGTH + ExecutionReportEncoder.BLOCK_LENGTH);
    }

    @Override
    public void onOrderCancelled(long orderId, int agentId, Symbol symbol) {
        cancelAckEncoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        cancelAckEncoder.orderId(orderId)
                .symbol(symbol)
                .timestampNs(System.nanoTime());
        offerExec(HEADER_LENGTH + CancelAckEncoder.BLOCK_LENGTH);

        publishMarketData(symbol);
    }

    @Override
    public void onCancelRejected(long orderId, RejectReason reason) {
        cancelRejectEncoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        cancelRejectEncoder.orderId(orderId)
                .symbol(Symbol.NULL_VAL)
                .reason(reason)
                .timestampNs(System.nanoTime());
        offerExec(HEADER_LENGTH + CancelRejectEncoder.BLOCK_LENGTH);
    }

    private void encodeExecutionReport(long orderId, int agentId, Symbol symbol, Side side,
                                       OrderType orderType, long price, long quantity,
                                       long filledQuantity, long remainingQuantity,
                                       long lastFillPrice, long lastFillQuantity,
                                       OrderStatus status, RejectReason reason,
                                       long ingestNs, long publishNs, long matchNs) {
        execEncoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        execEncoder.orderId(orderId)
                .agentId(agentId)
                .symbol(symbol)
                .side(side)
                .orderType(orderType)
                .price(price)
                .quantity(quantity)
                .filledQuantity(filledQuantity)
                .remainingQuantity(remainingQuantity)
                .lastFillPrice(lastFillPrice)
                .lastFillQuantity(lastFillQuantity)
                .status(status)
                .rejectReason(reason)
                .publishNs(publishNs)
                .matchNs(matchNs)
                .egressNs(System.nanoTime())
                .ingestNs(ingestNs);
    }

    private void publishMarketData(Symbol symbol) {
        if (marketDataPublication == null) {
            return;
        }

        OrderBook book = bookLookup.apply(symbol);
        mdEncoder.wrapAndApplyHeader(buffer, 0, headerEncoder);
        mdEncoder.symbol(symbol)
                .bestBidPrice(book.bestBidPrice())
                .bestBidQuantity(book.bestBidQuantity())
                .bestAskPrice(book.bestAskPrice())
                .bestAskQuantity(book.bestAskQuantity())
                .lastTradePrice(book.lastTradePrice())
                .lastTradeQuantity(book.lastTradeQuantity())
                .lastTradeNs(book.lastTradeNs())
                .sequenceNumber(++sequenceNumber)
                .timestampNs(System.nanoTime());
        offerBestEffort(marketDataPublication, HEADER_LENGTH + MarketDataSnapshotEncoder.BLOCK_LENGTH);
    }

    private void offerExec(int length) {
        offer(execPubIpc, length);
        if (execPubUdp != null) {
            offer(execPubUdp, length);
        }
    }

    /**
     * Retry with bounded spin for exec reports. 100µs ceiling keeps P99 in µs range.
     */
    private void offer(Publication publication, int length) {
        long result = publication.offer(buffer, 0, length);
        if (result < 0) {
            long deadline = System.nanoTime() + MAX_BACKPRESSURE_NS;
            while (result < 0 && System.nanoTime() < deadline) {
                Thread.onSpinWait();
                result = publication.offer(buffer, 0, length);
            }
        }
    }

    /**
     * Fire-and-forget for market data. Single attempt, no retry.
     * Market data is published at high frequency so dropping one snapshot is fine.
     */
    private void offerBestEffort(Publication publication, int length) {
        publication.offer(buffer, 0, length);
    }
}
