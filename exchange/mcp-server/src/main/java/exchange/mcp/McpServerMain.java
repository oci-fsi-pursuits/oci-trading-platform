package exchange.mcp;

import exchange.common.AeronChannels;
import io.aeron.Aeron;

/**
 * MCP (Model Context Protocol) server for the exchange.
 * Exposes trading tools, market data resources, and fill notifications
 * to AI trading agents via JSON-RPC 2.0.
 *
 * Transports:
 *   --stdio         : read/write JSON-RPC on stdin/stdout (default)
 *   --sse <port>    : SSE over HTTP for remote agents
 *
 * Runs co-located with the exchange, sharing Aeron IPC.
 */
public final class McpServerMain {

    public static void main(String[] args) throws Exception {
        String transport = "stdio";
        int ssePort = 3000;
        long startingBalance = 1_000_000_00000000L; // $1M in fixed-point (8 decimals)

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--stdio" -> transport = "stdio";
                case "--sse" -> { transport = "sse"; ssePort = Integer.parseInt(args[++i]); }
                case "--balance" -> startingBalance = (long) (Double.parseDouble(args[++i]) * 100_000_000L);
            }
        }

        Aeron.Context aeronCtx = new Aeron.Context()
                .aeronDirectoryName(AeronChannels.AERON_DIR);

        Aeron aeron = Aeron.connect(aeronCtx);

        ExchangeClient exchangeClient = new ExchangeClient(aeron);
        AgentState agentState = new AgentState(1, startingBalance);

        McpTransport mcpTransport;
        if ("sse".equals(transport)) {
            mcpTransport = new SseTransport(ssePort);
            System.err.println("MCP server listening on SSE port " + ssePort);
        } else {
            mcpTransport = new StdioTransport();
            System.err.println("MCP server ready on stdio");
        }

        McpProtocol protocol = new McpProtocol(exchangeClient, agentState, mcpTransport);

        // Start polling Aeron for exec reports and market data
        exchangeClient.startPolling(protocol);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            exchangeClient.close();
            mcpTransport.close();
            aeron.close();
        }));

        // Run the transport (blocks)
        mcpTransport.run(protocol);
    }
}
