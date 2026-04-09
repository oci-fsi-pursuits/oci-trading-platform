package exchange.mcp;

import com.google.gson.JsonObject;

/**
 * Abstraction over MCP transport (stdio or SSE).
 */
public interface McpTransport {

    /** Send a JSON-RPC response or notification to the client. */
    void send(JsonObject message);

    /** Run the transport's read loop (blocks). */
    void run(McpProtocol protocol) throws Exception;

    /** Shut down the transport. */
    void close();
}
