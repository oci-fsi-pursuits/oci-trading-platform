package exchange.common;

/**
 * Aeron channel and stream ID constants for the exchange topology.
 *
 * Phase 1 (single node): all IPC channels.
 * Phase 2+: gateway↔engine stay IPC, market data goes UDP multicast.
 */
public final class AeronChannels {

    private AeronChannels() {}

    // --- Shared Aeron directory ---
    // All exchange processes on the same machine must use this directory
    // so they share the same media driver for IPC communication.
    public static final String AERON_DIR = System.getProperty(
            "exchange.aeron.dir",
            System.getProperty("java.io.tmpdir") + "/machu-picchu-aeron");

    // --- Channels ---
    public static final String IPC_CHANNEL = "aeron:ipc";

    // --- UDP Ports ---
    /** UDP port for inbound orders (loadgen/agents → exchange) */
    public static final int UDP_PORT_ORDER_IN = 40001;

    /** UDP port for outbound exec reports (exchange → loadgen/agents) */
    public static final int UDP_PORT_EXEC_OUT = 40002;

    /**
     * Build a UDP channel for subscribing (listening) on a local port.
     * Example: "aeron:udp?endpoint=0.0.0.0:40001"
     */
    public static String udpSubscription(int port) {
        return "aeron:udp?endpoint=0.0.0.0:" + port;
    }

    /**
     * Build a UDP channel for publishing (sending) to a remote host:port.
     * Example: "aeron:udp?endpoint=10.0.1.146:40001"
     */
    public static String udpPublication(String host, int port) {
        return "aeron:udp?endpoint=" + host + ":" + port;
    }

    // --- Stream IDs ---

    /** Gateway → Engine: OrderEntry, CancelRequest */
    public static final int STREAM_ORDER_IN = 1001;

    /** Engine → Gateway: ExecutionReport, CancelAck, CancelReject */
    public static final int STREAM_EXEC_OUT = 1002;

    /** Engine → Dashboard: MarketDataSnapshot */
    public static final int STREAM_MARKET_DATA = 1003;

    /** MCP → Engine: OrderEntry (agent orders) */
    public static final int STREAM_AGENT_ORDER_IN = 1004;

    /** Engine → MCP: PositionUpdate, AccountSnapshot */
    public static final int STREAM_AGENT_DATA_OUT = 1005;

    /** LoadGen → Gateway: OrderEntry (synthetic load) */
    public static final int STREAM_LOADGEN_IN = 1006;
}
