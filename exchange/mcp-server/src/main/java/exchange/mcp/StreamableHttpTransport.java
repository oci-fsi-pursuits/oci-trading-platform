package exchange.mcp;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import jakarta.servlet.AsyncContext;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.eclipse.jetty.ee10.servlet.ServletContextHandler;
import org.eclipse.jetty.ee10.servlet.ServletHolder;
import org.eclipse.jetty.server.Server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * MCP Streamable HTTP transport (2025-03-26 spec).
 *
 * Endpoints:
 *   POST /mcp    — JSON-RPC request → synchronous JSON-RPC response
 *   GET  /mcp    — SSE stream for server-initiated notifications (fills, market data)
 *   GET  /health — LB health check
 *
 * Auth: Bearer token in Authorization header, validated against AgentStateManager.
 * Session: Mcp-Session-Id header generated on first request per token, 30-min expiry.
 */
public final class StreamableHttpTransport implements McpTransport {

    private static final System.Logger LOG = System.getLogger(StreamableHttpTransport.class.getName());
    private static final Gson GSON = new Gson();
    private static final String BEARER_PREFIX = "Bearer ";
    private static final long SESSION_TIMEOUT_MS = 30 * 60 * 1000L;

    private final Server server;
    private final AgentStateManager agentManager;
    private McpProtocol protocol;

    // Session tracking: sessionId → SessionInfo
    private final ConcurrentHashMap<String, SessionInfo> sessions = new ConcurrentHashMap<>();

    // SSE notification streams: token → list of async contexts
    private final ConcurrentHashMap<String, CopyOnWriteArrayList<AsyncContext>> notificationStreams =
            new ConcurrentHashMap<>();

    public StreamableHttpTransport(int port, AgentStateManager agentManager) throws Exception {
        this.agentManager = agentManager;
        server = new Server(port);

        ServletContextHandler ctx = new ServletContextHandler();
        ctx.setContextPath("/");

        ctx.addServlet(new ServletHolder(new McpServlet()), "/mcp");
        ctx.addServlet(new ServletHolder(new HealthServlet()), "/health");

        server.setHandler(ctx);
    }

    @Override
    public void send(JsonObject message) {
        // Broadcast to all notification streams (used for market data updates).
        // Agent-specific notifications use sendToAgent().
        String data = GSON.toJson(message);
        for (var entry : notificationStreams.entrySet()) {
            for (AsyncContext client : entry.getValue()) {
                writeSseEvent(client, data);
            }
        }
    }

    /**
     * Send a notification to a specific agent's SSE stream(s).
     */
    public void sendToAgent(String token, JsonObject message) {
        var streams = notificationStreams.get(token);
        if (streams == null || streams.isEmpty()) return;

        String data = GSON.toJson(message);
        for (AsyncContext client : streams) {
            writeSseEvent(client, data);
        }
    }

    /**
     * Send a notification to an agent by agent ID.
     */
    public void sendToAgentId(int agentId, JsonObject message) {
        agentManager.getTokenByAgentId(agentId).ifPresent(token -> sendToAgent(token, message));
    }

    private void writeSseEvent(AsyncContext client, String data) {
        try {
            PrintWriter writer = client.getResponse().getWriter();
            writer.write("data: " + data + "\n\n");
            writer.flush();
        } catch (IOException e) {
            // Client disconnected, remove from all stream lists
            notificationStreams.values().forEach(list -> list.remove(client));
        }
    }

    @Override
    public void run(McpProtocol protocol) throws Exception {
        this.protocol = protocol;
        server.start();
        LOG.log(System.Logger.Level.INFO, "Streamable HTTP transport listening on port {0}",
                ((org.eclipse.jetty.server.ServerConnector) server.getConnectors()[0]).getLocalPort());
        server.join();
    }

    @Override
    public void close() {
        try {
            for (var streams : notificationStreams.values()) {
                for (AsyncContext client : streams) {
                    try { client.complete(); } catch (Exception ignored) {}
                }
            }
            server.stop();
        } catch (Exception ignored) {}
    }

    /**
     * Extract and validate Bearer token from request.
     * Returns the token string, or null if auth failed (response already sent).
     */
    private String authenticate(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String header = req.getHeader("Authorization");
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            resp.setStatus(401);
            resp.setContentType("application/json");
            resp.getWriter().write("{\"error\":{\"code\":\"UNAUTHORIZED\",\"message\":\"Missing or malformed Authorization header\"}}");
            return null;
        }

        String token = header.substring(BEARER_PREFIX.length());
        if (agentManager.getByToken(token).isEmpty()) {
            resp.setStatus(403);
            resp.setContentType("application/json");
            resp.getWriter().write("{\"error\":{\"code\":\"FORBIDDEN\",\"message\":\"Unknown agent token\"}}");
            return null;
        }

        return token;
    }

    /**
     * Get or create a session for the given token.
     */
    private String getOrCreateSession(String token, HttpServletRequest req) {
        String sessionId = req.getHeader("Mcp-Session-Id");

        if (sessionId != null) {
            SessionInfo session = sessions.get(sessionId);
            if (session != null && session.token.equals(token) && !session.isExpired()) {
                session.touch();
                return sessionId;
            }
        }

        // Create new session
        sessionId = UUID.randomUUID().toString();
        sessions.put(sessionId, new SessionInfo(token));
        return sessionId;
    }

    private static void setCorsHeaders(HttpServletResponse resp) {
        resp.setHeader("Access-Control-Allow-Origin", "*");
        resp.setHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        resp.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization, Mcp-Session-Id");
        resp.setHeader("Access-Control-Expose-Headers", "Mcp-Session-Id");
    }

    // --- Servlets ---

    @SuppressWarnings("serial")
    private class McpServlet extends HttpServlet {

        /**
         * POST /mcp — synchronous JSON-RPC request/response.
         */
        @Override
        protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
            setCorsHeaders(resp);

            String token = authenticate(req, resp);
            if (token == null) return;

            AgentState agent = agentManager.getByToken(token).orElse(null);
            if (agent == null) {
                resp.setStatus(403);
                return;
            }

            String sessionId = getOrCreateSession(token, req);

            // Read request body
            BufferedReader reader = req.getReader();
            StringBuilder body = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                body.append(line);
            }

            try {
                JsonObject request = GSON.fromJson(body.toString(), JsonObject.class);

                // Process request and get response
                JsonObject result = protocol.handleRequest(request, agent);

                resp.setStatus(200);
                resp.setContentType("application/json");
                resp.setCharacterEncoding("UTF-8");
                resp.setHeader("Mcp-Session-Id", sessionId);

                if (result != null) {
                    resp.getWriter().write(GSON.toJson(result));
                } else {
                    // Notification (no response expected)
                    resp.setStatus(202);
                }
            } catch (JsonSyntaxException e) {
                resp.setStatus(400);
                resp.setContentType("application/json");
                JsonObject error = new JsonObject();
                error.addProperty("jsonrpc", "2.0");
                JsonObject errObj = new JsonObject();
                errObj.addProperty("code", -32700);
                errObj.addProperty("message", "Parse error");
                error.add("error", errObj);
                resp.getWriter().write(GSON.toJson(error));
            } catch (Exception e) {
                resp.setStatus(200);
                resp.setContentType("application/json");
                JsonObject error = new JsonObject();
                error.addProperty("jsonrpc", "2.0");
                JsonObject errObj = new JsonObject();
                errObj.addProperty("code", -32603);
                errObj.addProperty("message", e.getMessage());
                error.add("error", errObj);
                resp.getWriter().write(GSON.toJson(error));
            }
        }

        /**
         * GET /mcp — SSE stream for server-initiated notifications.
         */
        @Override
        protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
            setCorsHeaders(resp);

            String accept = req.getHeader("Accept");
            if (accept == null || !accept.contains("text/event-stream")) {
                // Not an SSE request, return server info
                resp.setStatus(200);
                resp.setContentType("application/json");
                resp.getWriter().write("{\"name\":\"machu-picchu-exchange\",\"version\":\"0.2.0\"}");
                return;
            }

            String token = authenticate(req, resp);
            if (token == null) return;

            String sessionId = getOrCreateSession(token, req);

            resp.setContentType("text/event-stream");
            resp.setCharacterEncoding("UTF-8");
            resp.setHeader("Cache-Control", "no-cache");
            resp.setHeader("Connection", "keep-alive");
            resp.setHeader("Mcp-Session-Id", sessionId);

            AsyncContext async = req.startAsync();
            async.setTimeout(0);

            notificationStreams.computeIfAbsent(token, k -> new CopyOnWriteArrayList<>()).add(async);

            // Send initial keepalive
            PrintWriter writer = resp.getWriter();
            writer.write(": connected\n\n");
            writer.flush();
        }

        @Override
        protected void doOptions(HttpServletRequest req, HttpServletResponse resp) {
            setCorsHeaders(resp);
            resp.setStatus(204);
        }
    }

    @SuppressWarnings("serial")
    private class HealthServlet extends HttpServlet {
        @Override
        protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
            resp.setStatus(200);
            resp.setContentType("application/json");
            resp.getWriter().write("{\"status\":\"healthy\",\"agents\":" + agentManager.agentCount() + "}");
        }
    }

    // --- Session tracking ---

    private static final class SessionInfo {
        final String token;
        volatile long lastAccess;

        SessionInfo(String token) {
            this.token = token;
            this.lastAccess = System.currentTimeMillis();
        }

        void touch() {
            lastAccess = System.currentTimeMillis();
        }

        boolean isExpired() {
            return System.currentTimeMillis() - lastAccess > SESSION_TIMEOUT_MS;
        }
    }
}
