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
 *
 * When an API key is configured, the {@code MACHU_PICCHU_API_KEY}
 * environment variable must match before the transport will start.
 */
public final class StdioTransport implements McpTransport {

    private static final System.Logger LOG = System.getLogger(StdioTransport.class.getName());
    private static final Gson GSON = new Gson();
    private static final String API_KEY_ENV = "MACHU_PICCHU_API_KEY";

    private final PrintWriter out = new PrintWriter(System.out, true, StandardCharsets.UTF_8);
    private final String apiKey;
    private volatile boolean running = true;

    public StdioTransport(String apiKey) {
        this.apiKey = apiKey;
    }

    @Override
    public void send(JsonObject message) {
        synchronized (out) {
            out.println(GSON.toJson(message));
            out.flush();
        }
    }

    @Override
    public void run(McpProtocol protocol) throws Exception {
        if (apiKey != null) {
            String envKey = System.getenv(API_KEY_ENV);
            if (!apiKey.equals(envKey)) {
                LOG.log(System.Logger.Level.ERROR,
                        "Authentication failed: {0} environment variable is missing or does not match the configured API key",
                        API_KEY_ENV);
                System.exit(1);
            }
        }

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
                LOG.log(System.Logger.Level.ERROR, "Error processing message: {0}", e.getMessage());
            }
        }
    }

    @Override
    public void close() {
        running = false;
    }
}
