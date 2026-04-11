package exchange.mcp;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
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
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * MCP SSE transport (DEPRECATED — use {@link StreamableHttpTransport} instead).
 *
 * Agents connect via HTTP:
 *   GET  /sse      — SSE stream for server→client messages
 *   POST /message  — client→server JSON-RPC requests
 *
 * When an API key is configured, both endpoints require
 * an {@code Authorization: Bearer <key>} header.
 *
 * @deprecated SSE transport is deprecated per MCP spec (sunset June 2026).
 *             Use {@code --http} flag with StreamableHttpTransport for new deployments.
 */
@Deprecated
public final class SseTransport implements McpTransport {

    private static final System.Logger LOG = System.getLogger(SseTransport.class.getName());
    private static final Gson GSON = new Gson();
    private static final String BEARER_PREFIX = "Bearer ";

    private final Server server;
    private final CopyOnWriteArrayList<AsyncContext> clients = new CopyOnWriteArrayList<>();
    private final String apiKey;
    private McpProtocol protocol;

    public SseTransport(int port, String apiKey) throws Exception {
        this.apiKey = apiKey;
        server = new Server(port);

        ServletContextHandler ctx = new ServletContextHandler();
        ctx.setContextPath("/");

        ctx.addServlet(new ServletHolder(new SseServlet()), "/sse");
        ctx.addServlet(new ServletHolder(new MessageServlet()), "/message");

        server.setHandler(ctx);
    }

    @Override
    public void send(JsonObject message) {
        String data = GSON.toJson(message);
        for (AsyncContext client : clients) {
            try {
                PrintWriter writer = client.getResponse().getWriter();
                writer.write("data: " + data + "\n\n");
                writer.flush();
            } catch (IOException e) {
                clients.remove(client);
            }
        }
    }

    @Override
    public void run(McpProtocol protocol) throws Exception {
        this.protocol = protocol;
        server.start();
        server.join();
    }

    @Override
    public void close() {
        try {
            for (AsyncContext client : clients) {
                client.complete();
            }
            server.stop();
        } catch (Exception e) {
            // shutting down
        }
    }

    /**
     * Validates the Bearer token on the request when auth is enabled.
     * Returns true if the request is authorized, false if a 401 was sent.
     */
    private boolean checkAuth(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        if (apiKey == null) {
            return true;
        }

        String header = req.getHeader("Authorization");
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            LOG.log(System.Logger.Level.WARNING, "Rejected request: missing or malformed Authorization header");
            sendUnauthorized(resp, "Missing or malformed Authorization header");
            return false;
        }

        String token = header.substring(BEARER_PREFIX.length());
        if (!apiKey.equals(token)) {
            LOG.log(System.Logger.Level.WARNING, "Rejected request: invalid API key");
            sendUnauthorized(resp, "Invalid API key");
            return false;
        }

        return true;
    }

    private static void sendUnauthorized(HttpServletResponse resp, String message) throws IOException {
        resp.setStatus(401);
        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");
        resp.getWriter().write("{\"error\":{\"code\":\"UNAUTHORIZED\",\"message\":\"" + message + "\"}}");
    }

    @SuppressWarnings("serial")
    private class SseServlet extends HttpServlet {
        @Override
        protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
            if (!checkAuth(req, resp)) {
                return;
            }

            resp.setContentType("text/event-stream");
            resp.setCharacterEncoding("UTF-8");
            resp.setHeader("Cache-Control", "no-cache");
            resp.setHeader("Connection", "keep-alive");
            resp.setHeader("Access-Control-Allow-Origin", "*");

            AsyncContext async = req.startAsync();
            async.setTimeout(0);
            clients.add(async);

            // Send endpoint info
            PrintWriter writer = resp.getWriter();
            writer.write("event: endpoint\ndata: /message\n\n");
            writer.flush();
        }
    }

    @SuppressWarnings("serial")
    private class MessageServlet extends HttpServlet {
        @Override
        protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
            resp.setHeader("Access-Control-Allow-Origin", "*");

            if (!checkAuth(req, resp)) {
                return;
            }

            BufferedReader reader = req.getReader();
            StringBuilder body = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                body.append(line);
            }

            try {
                JsonObject request = GSON.fromJson(body.toString(), JsonObject.class);
                if (protocol != null) {
                    protocol.handleMessage(request);
                }
                resp.setStatus(202);
            } catch (Exception e) {
                resp.setStatus(400);
                resp.getWriter().write("{\"error\":\"" + e.getMessage() + "\"}");
            }
        }

        @Override
        protected void doOptions(HttpServletRequest req, HttpServletResponse resp) {
            resp.setHeader("Access-Control-Allow-Origin", "*");
            resp.setHeader("Access-Control-Allow-Methods", "POST, OPTIONS");
            resp.setHeader("Access-Control-Allow-Headers", "Content-Type, Authorization");
            resp.setStatus(204);
        }
    }
}
