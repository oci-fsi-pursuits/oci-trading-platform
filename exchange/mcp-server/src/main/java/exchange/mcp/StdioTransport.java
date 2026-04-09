package exchange.mcp;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

/**
 * MCP stdio transport. Reads JSON-RPC messages from stdin,
 * writes responses to stdout. Diagnostics go to stderr.
 */
public final class StdioTransport implements McpTransport {

    private static final Gson GSON = new Gson();
    private final PrintWriter out = new PrintWriter(System.out, true, StandardCharsets.UTF_8);
    private volatile boolean running = true;

    @Override
    public void send(JsonObject message) {
        synchronized (out) {
            out.println(GSON.toJson(message));
            out.flush();
        }
    }

    @Override
    public void run(McpProtocol protocol) throws Exception {
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(System.in, StandardCharsets.UTF_8));

        String line;
        while (running && (line = reader.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty()) continue;

            try {
                JsonObject request = GSON.fromJson(line, JsonObject.class);
                protocol.handleMessage(request);
            } catch (Exception e) {
                System.err.println("Error processing message: " + e.getMessage());
            }
        }
    }

    @Override
    public void close() {
        running = false;
    }
}
