package exchange.mcp;

import exchange.common.AeronChannels;
import exchange.gateway.OrderEncoder;
import exchange.sbe.*;
import io.aeron.Aeron;
import io.aeron.Publication;
import io.aeron.Subscription;
import org.agrona.concurrent.UnsafeBuffer;

import java.util.function.BiConsumer;

/**
 * Aeron bridge between the MCP server and the exchange.
 *
 * Publishes agent orders on stream 1001 (IPC) with agentId set.
 * Subscribes to stream 1002 (exec reports) for fill notifications.
 * Subscribes to stream 1003 (market data) for price snapshots.
 */
public final class ExchangeClient {

    private final Aeron aeron;
    private final Publication orderPub;
    private final Subscription execSub;
    private final Subscription mdSub;
    private final OrderEncoder encoder;

    // SBE decoders (single-threaded, reused)
    private final MessageHeaderDecoder headerDecoder = new MessageHeaderDecoder();
    private final ExecutionReportDecoder execDecoder = new ExecutionReportDecoder();
    private final CancelAckDecoder cancelAckDecoder = new CancelAckDecoder();
    private final CancelRejectDecoder cancelRejectDecoder = new CancelRejectDecoder();
    private final MarketDataSnapshotDecoder mdDecoder = new MarketDataSnapshotDecoder();

    private volatile boolean running = true;
    private Thread pollThread;

    public ExchangeClient(Aeron aeron) {
        this.aeron = aeron;

        this.orderPub = aeron.addPublication(
                AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_ORDER_IN);

        this.execSub = aeron.addSubscription(
                AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_EXEC_OUT);

        this.mdSub = aeron.addSubscription(
                AeronChannels.IPC_CHANNEL, AeronChannels.STREAM_MARKET_DATA);

        this.encoder = new OrderEncoder(orderPub);

        System.err.println("ExchangeClient: pub=stream " + AeronChannels.STREAM_ORDER_IN
                + ", exec=stream " + AeronChannels.STREAM_EXEC_OUT
                + ", md=stream " + AeronChannels.STREAM_MARKET_DATA);
    }

    public boolean isConnected() {
        return orderPub.isConnected();
    }

    /**
     * Submit an order to the exchange.
     * Returns orderId on success, -1 on backpressure.
     */
    public long submitOrder(long orderId, int agentId, Symbol symbol, Side side,
                            OrderType orderType, long price, long quantity) {
        long result = encoder.submitOrder(orderId, agentId, symbol, side, orderType, price, quantity);
        return result >= 0 ? orderId : -1;
    }

    /**
     * Cancel an order on the exchange.
     * Returns true on success, false on backpressure.
     */
    public boolean cancelOrder(long orderId, int agentId, Symbol symbol) {
        return encoder.cancelOrder(orderId, agentId, symbol) >= 0;
    }

    /**
     * Start polling Aeron subscriptions on a background thread.
     * Decoded messages are forwarded to the protocol handler.
     */
    public void startPolling(McpProtocol protocol) {
        pollThread = new Thread(() -> {
            System.err.println("Aeron poll thread started");

            while (running) {
                int execWork = execSub.poll((buffer, offset, length, header) -> {
                    headerDecoder.wrap(buffer, offset);
                    int templateId = headerDecoder.templateId();
                    int hdrLen = headerDecoder.encodedLength();

                    if (templateId == ExecutionReportDecoder.TEMPLATE_ID) {
                        execDecoder.wrap(buffer, offset + hdrLen,
                                ExecutionReportDecoder.BLOCK_LENGTH,
                                ExecutionReportDecoder.SCHEMA_VERSION);
                        protocol.onExecutionReport(execDecoder);
                    } else if (templateId == CancelAckDecoder.TEMPLATE_ID) {
                        cancelAckDecoder.wrap(buffer, offset + hdrLen,
                                CancelAckDecoder.BLOCK_LENGTH,
                                CancelAckDecoder.SCHEMA_VERSION);
                        protocol.onCancelAck(cancelAckDecoder);
                    } else if (templateId == CancelRejectDecoder.TEMPLATE_ID) {
                        cancelRejectDecoder.wrap(buffer, offset + hdrLen,
                                CancelRejectDecoder.BLOCK_LENGTH,
                                CancelRejectDecoder.SCHEMA_VERSION);
                        protocol.onCancelReject(cancelRejectDecoder);
                    }
                }, 100);

                int mdWork = mdSub.poll((buffer, offset, length, header) -> {
                    headerDecoder.wrap(buffer, offset);
                    if (headerDecoder.templateId() == MarketDataSnapshotDecoder.TEMPLATE_ID) {
                        mdDecoder.wrap(buffer, offset + headerDecoder.encodedLength(),
                                MarketDataSnapshotDecoder.BLOCK_LENGTH,
                                MarketDataSnapshotDecoder.SCHEMA_VERSION);
                        protocol.onMarketData(mdDecoder);
                    }
                }, 100);

                if (execWork == 0 && mdWork == 0) {
                    Thread.onSpinWait();
                }
            }
        }, "mcp-aeron-poll");
        pollThread.setDaemon(true);
        pollThread.start();
    }

    public void close() {
        running = false;
        if (pollThread != null) {
            pollThread.interrupt();
        }
    }
}
