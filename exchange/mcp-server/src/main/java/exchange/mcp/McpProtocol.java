package exchange.mcp;

import com.google.gson.*;
import exchange.sbe.*;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MCP protocol handler implementing JSON-RPC 2.0.
 *
 * Tools:
 *   submit_order   — place a limit or market order
 *   cancel_order   — cancel an open order
 *   get_order_book — current best bid/ask and depth
 *   get_positions  — agent's current positions and P&L
 *   get_account    — agent's balance and equity
 *   get_open_orders — list agent's open orders
 *
 * Resources:
 *   exchange://market-data/{symbol} — real-time market data
 *   exchange://order-book/{symbol}  — order book snapshot
 *   exchange://account              — account summary
 *
 * Notifications (pushed on fills/rejects):
 *   notifications/message — order_filled, order_rejected, order_cancelled
 */
public final class McpProtocol {

    private static final String SERVER_NAME = "machu-picchu-exchange";
    private static final String SERVER_VERSION = "0.1.0";
    private static final long SAT = 100_000_000L;
    private static final Gson GSON = new Gson();

    private final ExchangeClient exchange;
    private final AgentState agent;         // default agent (stdio transport)
    private final AgentStateManager agentManager; // multi-agent (HTTP transport), may be null
    private final McpTransport transport;

    // Latest market data cache
    private final ConcurrentHashMap<Symbol, MarketSnapshot> marketData = new ConcurrentHashMap<>();

    /** Single-agent constructor (stdio backward compat). */
    public McpProtocol(ExchangeClient exchange, AgentState agent, McpTransport transport) {
        this.exchange = exchange;
        this.agent = agent;
        this.agentManager = null;
        this.transport = transport;
    }

    /** Multi-agent constructor (HTTP transport). */
    public McpProtocol(ExchangeClient exchange, AgentStateManager agentManager, McpTransport transport) {
        this.exchange = exchange;
        this.agent = null;
        this.agentManager = agentManager;
        this.transport = transport;
    }

    /**
     * Handle a JSON-RPC 2.0 request and return the full JSON-RPC response.
     * Used by StreamableHttpTransport for synchronous request/response.
     */
    public JsonObject handleRequest(JsonObject msg, AgentState requestAgent) {
        String method = msg.has("method") ? msg.get("method").getAsString() : null;
        JsonElement id = msg.get("id");

        if (method == null) return null;

        try {
            JsonObject result = dispatchMethod(method, msg, requestAgent);

            if (result != null && id != null) {
                JsonObject response = new JsonObject();
                response.addProperty("jsonrpc", "2.0");
                response.add("id", id);
                response.add("result", result);
                return response;
            }
            return null; // notification, no response
        } catch (Exception e) {
            if (id != null) {
                JsonObject response = new JsonObject();
                response.addProperty("jsonrpc", "2.0");
                response.add("id", id);
                JsonObject error = new JsonObject();
                error.addProperty("code", -32603);
                error.addProperty("message", e.getMessage());
                response.add("error", error);
                return response;
            }
            return null;
        }
    }

    /**
     * Handle an incoming JSON-RPC 2.0 message (stdio transport, uses default agent).
     */
    public void handleMessage(JsonObject msg) {
        String method = msg.has("method") ? msg.get("method").getAsString() : null;
        JsonElement id = msg.get("id");

        if (method == null) return;

        try {
            JsonObject result = dispatchMethod(method, msg, agent);

            if (result != null && id != null) {
                sendResponse(id, result);
            }
        } catch (Exception e) {
            if (id != null) {
                sendError(id, -32603, e.getMessage());
            }
        }
    }

    private JsonObject dispatchMethod(String method, JsonObject msg, AgentState requestAgent) {
        return switch (method) {
            case "initialize" -> handleInitialize(msg);
            case "initialized" -> null;
            case "tools/list" -> handleToolsList();
            case "tools/call" -> handleToolsCall(msg, requestAgent);
            case "resources/list" -> handleResourcesList();
            case "resources/read" -> handleResourcesRead(msg, requestAgent);
            case "ping" -> new JsonObject();
            default -> {
                System.err.println("Unknown method: " + method);
                yield null;
            }
        };
    }

    // --- MCP Lifecycle ---

    private JsonObject handleInitialize(JsonObject msg) {
        JsonObject result = new JsonObject();

        JsonObject serverInfo = new JsonObject();
        serverInfo.addProperty("name", SERVER_NAME);
        serverInfo.addProperty("version", SERVER_VERSION);
        result.add("serverInfo", serverInfo);

        result.addProperty("protocolVersion", "2024-11-05");

        JsonObject capabilities = new JsonObject();
        capabilities.add("tools", new JsonObject());
        capabilities.add("resources", new JsonObject());
        result.add("capabilities", capabilities);

        return result;
    }

    // --- Tools ---

    private JsonObject handleToolsList() {
        JsonObject result = new JsonObject();
        JsonArray tools = new JsonArray();

        tools.add(toolDef("submit_order",
                "Submit a limit or market order to the exchange",
                Map.of(
                        "symbol", prop("string", "Trading pair: BTC-USD or ETH-USD"),
                        "side", prop("string", "BUY or SELL"),
                        "type", prop("string", "LIMIT or MARKET"),
                        "price", prop("number", "Limit price in USD (required for LIMIT orders)"),
                        "quantity", prop("number", "Order quantity (e.g., 0.1 for 0.1 BTC)")
                ),
                new String[]{"symbol", "side", "type", "quantity"}));

        tools.add(toolDef("cancel_order",
                "Cancel an open order by ID",
                Map.of(
                        "order_id", prop("number", "The order ID to cancel"),
                        "symbol", prop("string", "Trading pair: BTC-USD or ETH-USD")
                ),
                new String[]{"order_id", "symbol"}));

        tools.add(toolDef("get_order_book",
                "Get the current best bid/ask for a symbol",
                Map.of("symbol", prop("string", "Trading pair: BTC-USD or ETH-USD")),
                new String[]{"symbol"}));

        tools.add(toolDef("get_positions",
                "Get current positions and unrealized P&L",
                Map.of(), new String[]{}));

        tools.add(toolDef("get_account",
                "Get account balance, equity, and realized P&L",
                Map.of(), new String[]{}));

        tools.add(toolDef("get_open_orders",
                "List all open orders",
                Map.of(), new String[]{}));

        result.add("tools", tools);
        return result;
    }

    private JsonObject handleToolsCall(JsonObject msg, AgentState requestAgent) {
        JsonObject params = msg.getAsJsonObject("params");
        String toolName = params.get("name").getAsString();
        JsonObject args = params.has("arguments") ? params.getAsJsonObject("arguments") : new JsonObject();

        String content = switch (toolName) {
            case "submit_order" -> callSubmitOrder(args, requestAgent);
            case "cancel_order" -> callCancelOrder(args, requestAgent);
            case "get_order_book" -> callGetOrderBook(args);
            case "get_positions" -> callGetPositions(requestAgent);
            case "get_account" -> callGetAccount(requestAgent);
            case "get_open_orders" -> callGetOpenOrders(requestAgent);
            default -> "{\"error\": \"Unknown tool: " + toolName + "\"}";
        };

        JsonObject result = new JsonObject();
        JsonArray contentArr = new JsonArray();
        JsonObject textContent = new JsonObject();
        textContent.addProperty("type", "text");
        textContent.addProperty("text", content);
        contentArr.add(textContent);
        result.add("content", contentArr);
        return result;
    }

    private String callSubmitOrder(JsonObject args, AgentState agent) {
        Symbol symbol = parseSymbol(args.get("symbol").getAsString());
        Side side = args.get("side").getAsString().equalsIgnoreCase("BUY") ? Side.BUY : Side.SELL;
        OrderType orderType = args.get("type").getAsString().equalsIgnoreCase("MARKET")
                ? OrderType.MARKET : OrderType.LIMIT;

        double quantity = args.get("quantity").getAsDouble();
        long quantitySat = (long) (quantity * SAT);

        long priceSat = 0;
        if (orderType == OrderType.LIMIT) {
            if (!args.has("price") || args.get("price").isJsonNull()) {
                return "{\"error\": \"price required for LIMIT orders\"}";
            }
            priceSat = (long) (args.get("price").getAsDouble() * SAT);
        }

        long orderId = agent.nextOrderId();
        agent.trackOrder(orderId, symbol, side, priceSat, quantitySat);

        long result = exchange.submitOrder(orderId, agent.agentId(), symbol, side,
                orderType, priceSat, quantitySat);

        if (result < 0) {
            agent.onOrderRejected(orderId);
            return GSON.toJson(Map.of("status", "rejected", "reason", "backpressure"));
        }

        return GSON.toJson(Map.of(
                "status", "submitted",
                "order_id", orderId,
                "symbol", symbol.name(),
                "side", side.name(),
                "type", orderType.name(),
                "price", priceSat > 0 ? formatPrice(priceSat) : "MARKET",
                "quantity", formatQuantity(quantitySat)
        ));
    }

    private String callCancelOrder(JsonObject args, AgentState agent) {
        long orderId = args.get("order_id").getAsLong();
        Symbol symbol = parseSymbol(args.get("symbol").getAsString());

        boolean sent = exchange.cancelOrder(orderId, agent.agentId(), symbol);
        if (!sent) {
            return GSON.toJson(Map.of("status", "failed", "reason", "backpressure"));
        }

        return GSON.toJson(Map.of("status", "cancel_sent", "order_id", orderId));
    }

    private String callGetOrderBook(JsonObject args) {
        Symbol symbol = parseSymbol(args.get("symbol").getAsString());
        MarketSnapshot snap = marketData.get(symbol);

        if (snap == null) {
            return GSON.toJson(Map.of("status", "no_data", "symbol", symbol.name()));
        }

        return GSON.toJson(Map.of(
                "symbol", symbol.name(),
                "best_bid", formatPrice(snap.bestBidPrice),
                "best_bid_qty", formatQuantity(snap.bestBidQuantity),
                "best_ask", formatPrice(snap.bestAskPrice),
                "best_ask_qty", formatQuantity(snap.bestAskQuantity),
                "spread", formatPrice(snap.bestAskPrice - snap.bestBidPrice),
                "last_trade_price", formatPrice(snap.lastTradePrice),
                "last_trade_qty", formatQuantity(snap.lastTradeQuantity)
        ));
    }

    private String callGetPositions(AgentState agent) {
        JsonObject result = new JsonObject();
        for (var entry : agent.positions().entrySet()) {
            Symbol sym = entry.getKey();
            AgentState.Position pos = entry.getValue();
            MarketSnapshot snap = marketData.get(sym);
            long currentPrice = snap != null ? snap.lastTradePrice : 0;

            JsonObject posJson = new JsonObject();
            posJson.addProperty("quantity", formatQuantity(pos.quantity));
            posJson.addProperty("side", pos.quantity > 0 ? "LONG" : pos.quantity < 0 ? "SHORT" : "FLAT");
            posJson.addProperty("avg_entry_price", formatPrice(pos.averageEntryPrice));
            posJson.addProperty("unrealized_pnl", formatPrice(pos.unrealizedPnl(currentPrice)));
            posJson.addProperty("realized_pnl", formatPrice(pos.realizedPnl));
            posJson.addProperty("current_price", formatPrice(currentPrice));
            result.add(sym.name(), posJson);
        }

        if (result.size() == 0) {
            return "{\"status\": \"no_positions\"}";
        }
        return GSON.toJson(result);
    }

    private String callGetAccount(AgentState agent) {
        long totalUnrealized = 0;
        for (var entry : agent.positions().entrySet()) {
            MarketSnapshot snap = marketData.get(entry.getKey());
            long price = snap != null ? snap.lastTradePrice : 0;
            totalUnrealized += entry.getValue().unrealizedPnl(price);
        }

        return GSON.toJson(Map.of(
                "balance", formatPrice(agent.balance()),
                "equity", formatPrice(agent.balance() + totalUnrealized),
                "unrealized_pnl", formatPrice(totalUnrealized),
                "realized_pnl", formatPrice(agent.realizedPnl()),
                "starting_balance", formatPrice(agent.startingBalance()),
                "open_orders", agent.openOrders().size()
        ));
    }

    private String callGetOpenOrders(AgentState agent) {
        JsonArray orders = new JsonArray();
        for (var order : agent.openOrders().values()) {
            JsonObject o = new JsonObject();
            o.addProperty("order_id", order.orderId);
            o.addProperty("symbol", order.symbol.name());
            o.addProperty("side", order.side.name());
            o.addProperty("price", formatPrice(order.price));
            o.addProperty("quantity", formatQuantity(order.quantity));
            o.addProperty("remaining", formatQuantity(order.remaining));
            orders.add(o);
        }

        JsonObject result = new JsonObject();
        result.addProperty("count", orders.size());
        result.add("orders", orders);
        return GSON.toJson(result);
    }

    // --- Resources ---

    private JsonObject handleResourcesList() {
        JsonObject result = new JsonObject();
        JsonArray resources = new JsonArray();

        resources.add(resourceDef("exchange://market-data/BTC-USD",
                "BTC-USD Market Data", "Real-time bid/ask/last trade", "application/json"));
        resources.add(resourceDef("exchange://market-data/ETH-USD",
                "ETH-USD Market Data", "Real-time bid/ask/last trade", "application/json"));
        resources.add(resourceDef("exchange://account",
                "Account Summary", "Balance, equity, P&L", "application/json"));

        result.add("resources", resources);
        return result;
    }

    private JsonObject handleResourcesRead(JsonObject msg, AgentState requestAgent) {
        JsonObject params = msg.getAsJsonObject("params");
        String uri = params.get("uri").getAsString();

        String content;
        if (uri.startsWith("exchange://market-data/")) {
            String symbolStr = uri.substring("exchange://market-data/".length());
            JsonObject args = new JsonObject();
            args.addProperty("symbol", symbolStr);
            content = callGetOrderBook(args);
        } else if ("exchange://account".equals(uri)) {
            content = callGetAccount(requestAgent);
        } else {
            content = "{\"error\": \"Unknown resource: " + uri + "\"}";
        }

        JsonObject result = new JsonObject();
        JsonArray contents = new JsonArray();
        JsonObject item = new JsonObject();
        item.addProperty("uri", uri);
        item.addProperty("mimeType", "application/json");
        item.addProperty("text", content);
        contents.add(item);
        result.add("contents", contents);
        return result;
    }

    // --- Aeron Callbacks (called from poll thread) ---

    void onExecutionReport(ExecutionReportDecoder exec) {
        int agentId = exec.agentId();

        // Find the agent state for this execution report
        AgentState targetAgent = resolveAgent(agentId);
        if (targetAgent == null) return;

        OrderStatus status = exec.status();
        long orderId = exec.orderId();

        if (status == OrderStatus.FILLED || status == OrderStatus.PARTIALLY_FILLED) {
            targetAgent.onFill(orderId, exec.symbol(), exec.side(),
                    exec.lastFillPrice(), exec.lastFillQuantity(), exec.remainingQuantity());

            sendNotificationToAgent(agentId, "notifications/message", Map.of(
                    "type", "order_filled",
                    "order_id", orderId,
                    "symbol", exec.symbol().name(),
                    "side", exec.side().name(),
                    "fill_price", formatPrice(exec.lastFillPrice()),
                    "fill_quantity", formatQuantity(exec.lastFillQuantity()),
                    "remaining", formatQuantity(exec.remainingQuantity()),
                    "status", status.name()
            ));
        } else if (status == OrderStatus.REJECTED) {
            targetAgent.onOrderRejected(orderId);
            sendNotificationToAgent(agentId, "notifications/message", Map.of(
                    "type", "order_rejected",
                    "order_id", orderId,
                    "reason", exec.rejectReason().name()
            ));
        } else if (status == OrderStatus.NEW) {
            sendNotificationToAgent(agentId, "notifications/message", Map.of(
                    "type", "order_placed",
                    "order_id", orderId,
                    "symbol", exec.symbol().name(),
                    "side", exec.side().name()
            ));
        }
    }

    void onCancelAck(CancelAckDecoder ack) {
        // CancelAck doesn't carry agentId; use default agent for stdio,
        // or broadcast to all for HTTP (agents ignore unknown orderIds)
        if (agent != null) {
            agent.onCancelAck(ack.orderId());
        }

        JsonObject notification = new JsonObject();
        notification.addProperty("jsonrpc", "2.0");
        notification.addProperty("method", "notifications/message");
        notification.add("params", GSON.toJsonTree(Map.of(
                "type", "order_cancelled",
                "order_id", ack.orderId(),
                "symbol", ack.symbol().name()
        )));
        transport.send(notification);
    }

    void onCancelReject(CancelRejectDecoder reject) {
        JsonObject notification = new JsonObject();
        notification.addProperty("jsonrpc", "2.0");
        notification.addProperty("method", "notifications/message");
        notification.add("params", GSON.toJsonTree(Map.of(
                "type", "cancel_rejected",
                "order_id", reject.orderId(),
                "reason", reject.reason().name()
        )));
        transport.send(notification);
    }

    /**
     * Resolve agent by ID: checks multi-agent manager first, falls back to default.
     */
    private AgentState resolveAgent(int agentId) {
        if (agentManager != null) {
            return agentManager.getByAgentId(agentId).orElse(null);
        }
        return (agent != null && agent.agentId() == agentId) ? agent : null;
    }

    /**
     * Route notification to the correct agent's transport stream.
     */
    private void sendNotificationToAgent(int agentId, String method, Map<String, Object> data) {
        JsonObject notification = new JsonObject();
        notification.addProperty("jsonrpc", "2.0");
        notification.addProperty("method", method);
        notification.add("params", GSON.toJsonTree(data));

        if (transport instanceof StreamableHttpTransport httpTransport) {
            httpTransport.sendToAgentId(agentId, notification);
        } else {
            transport.send(notification);
        }
    }

    void onMarketData(MarketDataSnapshotDecoder md) {
        marketData.put(md.symbol(), new MarketSnapshot(
                md.bestBidPrice(), md.bestBidQuantity(),
                md.bestAskPrice(), md.bestAskQuantity(),
                md.lastTradePrice(), md.lastTradeQuantity()
        ));
    }

    // --- Helpers ---

    private void sendResponse(JsonElement id, JsonObject result) {
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        response.add("id", id);
        response.add("result", result);
        transport.send(response);
    }

    private void sendError(JsonElement id, int code, String message) {
        JsonObject response = new JsonObject();
        response.addProperty("jsonrpc", "2.0");
        response.add("id", id);
        JsonObject error = new JsonObject();
        error.addProperty("code", code);
        error.addProperty("message", message);
        response.add("error", error);
        transport.send(response);
    }

    private static Symbol parseSymbol(String s) {
        return switch (s.toUpperCase().replace("-", "_")) {
            case "BTC_USD", "BTCUSD" -> Symbol.BTC_USD;
            case "ETH_USD", "ETHUSD" -> Symbol.ETH_USD;
            default -> throw new IllegalArgumentException("Unknown symbol: " + s);
        };
    }

    private static String formatPrice(long fixedPoint) {
        return String.format("%.2f", fixedPoint / (double) SAT);
    }

    private static String formatQuantity(long fixedPoint) {
        return String.format("%.8f", fixedPoint / (double) SAT);
    }

    private static JsonObject toolDef(String name, String description,
                                      Map<String, JsonObject> properties, String[] required) {
        JsonObject tool = new JsonObject();
        tool.addProperty("name", name);
        tool.addProperty("description", description);

        JsonObject inputSchema = new JsonObject();
        inputSchema.addProperty("type", "object");

        JsonObject props = new JsonObject();
        for (var entry : properties.entrySet()) {
            props.add(entry.getKey(), entry.getValue());
        }
        inputSchema.add("properties", props);

        JsonArray req = new JsonArray();
        for (String r : required) {
            req.add(r);
        }
        inputSchema.add("required", req);

        tool.add("inputSchema", inputSchema);
        return tool;
    }

    private static JsonObject prop(String type, String description) {
        JsonObject p = new JsonObject();
        p.addProperty("type", type);
        p.addProperty("description", description);
        return p;
    }

    private static JsonObject resourceDef(String uri, String name,
                                          String description, String mimeType) {
        JsonObject r = new JsonObject();
        r.addProperty("uri", uri);
        r.addProperty("name", name);
        r.addProperty("description", description);
        r.addProperty("mimeType", mimeType);
        return r;
    }

    record MarketSnapshot(long bestBidPrice, long bestBidQuantity,
                           long bestAskPrice, long bestAskQuantity,
                           long lastTradePrice, long lastTradeQuantity) {
    }
}
