package exchange.mcp;

import exchange.common.AeronChannels;
import io.aeron.Aeron;

/**
 * MCP (Model Context Protocol) server for the exchange.
 * Exposes trading tools, market data resources, and fill notifications
 * to AI trading agents via JSON-RPC 2.0.
 *
 * Transports:
 *   --stdio          : read/write JSON-RPC on stdin/stdout (single agent)
 *   --http <port>    : Streamable HTTP for remote agents (multi-agent, default port 3000)
 *   --sse <port>     : deprecated SSE over HTTP (single agent)
 *
 * Runs co-located with the exchange, sharing Aeron IPC.
 */
public final class McpServerMain {

    private static final System.Logger LOG = System.getLogger(McpServerMain.class.getName());

    public static void main(String[] args) throws Exception {
        String transport = "stdio";
        int httpPort = 3000;
        long startingBalance = 1_000_000_00000000L; // $1M in fixed-point (8 decimals)
        String apiKey = null;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--stdio" -> transport = "stdio";
                case "--http" -> { transport = "http"; if (i + 1 < args.length && !args[i + 1].startsWith("--")) httpPort = Integer.parseInt(args[++i]); }
                case "--sse" -> { transport = "sse"; httpPort = Integer.parseInt(args[++i]); }
                case "--balance" -> startingBalance = (long) (Double.parseDouble(args[++i]) * 100_000_000L);
                case "--api-key" -> apiKey = args[++i];
            }
        }

        Aeron.Context aeronCtx = new Aeron.Context()
                .aeronDirectoryName(AeronChannels.AERON_DIR);

        Aeron aeron = Aeron.connect(aeronCtx);
        ExchangeClient exchangeClient = new ExchangeClient(aeron);

        McpTransport mcpTransport;
        McpProtocol protocol;

        if ("http".equals(transport)) {
            // Multi-agent mode: load agents from config
            AgentStateManager agentManager = new AgentStateManager();
            agentManager.loadFromClasspath();

            if (agentManager.agentCount() == 0) {
                LOG.log(System.Logger.Level.WARNING, "No agents loaded from agents.json — only pre-configured tokens will work");
            }

            mcpTransport = new StreamableHttpTransport(httpPort, agentManager);
            protocol = new McpProtocol(exchangeClient, agentManager, mcpTransport);
            LOG.log(System.Logger.Level.INFO, "MCP server listening on Streamable HTTP port {0} ({1} agents)",
                    httpPort, agentManager.agentCount());
        } else if ("sse".equals(transport)) {
            // Legacy single-agent SSE mode (deprecated)
            AgentState agentState = new AgentState(1, startingBalance);
            @SuppressWarnings("deprecation")
            var legacyTransport = new SseTransport(httpPort, apiKey);
            mcpTransport = legacyTransport;
            protocol = new McpProtocol(exchangeClient, agentState, mcpTransport);
            LOG.log(System.Logger.Level.WARNING, "SSE transport is deprecated. Use --http instead.");
            LOG.log(System.Logger.Level.INFO, "MCP server listening on SSE port {0}", httpPort);
        } else {
            // Stdio single-agent mode
            AgentState agentState = new AgentState(1, startingBalance);
            mcpTransport = new StdioTransport(apiKey);
            protocol = new McpProtocol(exchangeClient, agentState, mcpTransport);

            if (apiKey != null) {
                LOG.log(System.Logger.Level.INFO, "API key authentication enabled");
            }
            LOG.log(System.Logger.Level.INFO, "MCP server ready on stdio");
        }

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
