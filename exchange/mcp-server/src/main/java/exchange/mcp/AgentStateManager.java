package exchange.mcp;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Manages per-agent trading state keyed by Bearer token.
 * Loads pre-issued tokens from agents.json on startup.
 * Unknown tokens are rejected (not auto-provisioned).
 */
public final class AgentStateManager {

    private static final System.Logger LOG = System.getLogger(AgentStateManager.class.getName());
    private static final Gson GSON = new Gson();
    private static final long SAT = 100_000_000L;
    private static final long DEFAULT_BALANCE = 1_000_000L * SAT; // $1M

    private final ConcurrentHashMap<String, AgentState> agentsByToken = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Integer, String> tokensByAgentId = new ConcurrentHashMap<>();
    private final AtomicInteger nextAgentId = new AtomicInteger(1);

    /**
     * Load agents from the classpath resource agents.json.
     */
    public void loadFromClasspath() {
        try (var stream = getClass().getResourceAsStream("/agents.json")) {
            if (stream == null) {
                LOG.log(System.Logger.Level.WARNING, "agents.json not found on classpath, no agents pre-loaded");
                return;
            }
            var reader = new InputStreamReader(stream, StandardCharsets.UTF_8);
            JsonObject config = GSON.fromJson(reader, JsonObject.class);
            loadFromConfig(config);
        } catch (Exception e) {
            LOG.log(System.Logger.Level.ERROR, "Failed to load agents.json: " + e.getMessage());
        }
    }

    /**
     * Load agents from a parsed JSON config object.
     */
    public void loadFromConfig(JsonObject config) {
        long defaultBalance = DEFAULT_BALANCE;
        if (config.has("defaultBalance")) {
            defaultBalance = (long) (config.get("defaultBalance").getAsDouble() * SAT);
        }

        JsonArray agents = config.getAsJsonArray("agents");
        if (agents == null) return;

        for (JsonElement elem : agents) {
            JsonObject agentDef = elem.getAsJsonObject();
            String token = agentDef.get("token").getAsString();
            String name = agentDef.has("name") ? agentDef.get("name").getAsString() : "agent-" + token;
            long balance = agentDef.has("balance")
                    ? (long) (agentDef.get("balance").getAsDouble() * SAT)
                    : defaultBalance;

            int agentId = nextAgentId.getAndIncrement();
            AgentState state = new AgentState(agentId, balance);
            agentsByToken.put(token, state);
            tokensByAgentId.put(agentId, token);

            LOG.log(System.Logger.Level.INFO, "Loaded agent: {0} (id={1}, balance=${2})",
                    name, agentId, String.format("%.2f", balance / (double) SAT));
        }

        LOG.log(System.Logger.Level.INFO, "Loaded {0} agents from config", agentsByToken.size());
    }

    /**
     * Look up an agent by Bearer token. Returns empty for unknown tokens.
     */
    public Optional<AgentState> getByToken(String token) {
        return Optional.ofNullable(agentsByToken.get(token));
    }

    /**
     * Look up an agent by agent ID. Used for routing execution reports.
     */
    public Optional<AgentState> getByAgentId(int agentId) {
        String token = tokensByAgentId.get(agentId);
        if (token == null) return Optional.empty();
        return Optional.ofNullable(agentsByToken.get(token));
    }

    /**
     * Get the token for an agent ID. Used for notification routing.
     */
    public Optional<String> getTokenByAgentId(int agentId) {
        return Optional.ofNullable(tokensByAgentId.get(agentId));
    }

    /**
     * Number of registered agents.
     */
    public int agentCount() {
        return agentsByToken.size();
    }
}
