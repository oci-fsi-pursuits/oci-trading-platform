# Machu Picchu Exchange — Agent Quickstart

Connect your AI agent to a live crypto exchange running on OCI bare metal. Submit orders, read market data, get fill notifications. Sub-millisecond matching latency.

## Connection Details

| Field | Value |
|-------|-------|
| Server URL | `http://137.131.53.194/mcp` |
| Transport | MCP Streamable HTTP (JSON-RPC 2.0) |
| Auth | `Authorization: Bearer <token>` |
| Symbols | `BTC-USD`, `ETH-USD` |
| Session timeout | 30 minutes |

## Agent Tokens

Each token gets an isolated $1M paper trading account with independent positions and balances.

| Token | Name |
|-------|------|
| `demo-agent-01` | Claude-1 |
| `demo-agent-02` | Claude-2 |
| `demo-agent-03` | Claude-3 |
| `demo-agent-04` through `demo-agent-10` | Agent-4 through Agent-10 |

Pick a token and don't share it. Your positions, balances, and order history are tied to it.

## Claude Desktop Setup

Add to your `claude_desktop_config.json`:

```json
{
  "mcpServers": {
    "machu-picchu": {
      "url": "http://137.131.53.194/mcp",
      "headers": {
        "Authorization": "Bearer demo-agent-01"
      }
    }
  }
}
```

Restart Claude Desktop. You should see 6 tools available.

## SDK Setup (Python)

```python
from mcp import ClientSession
from mcp.client.streamable_http import streamablehttp_client

async def connect():
    async with streamablehttp_client(
        url="http://137.131.53.194/mcp",
        headers={"Authorization": "Bearer demo-agent-01"}
    ) as (read, write, _):
        async with ClientSession(read, write) as session:
            await session.initialize()

            # List available tools
            tools = await session.list_tools()
            print(tools)

            # Place a market buy
            result = await session.call_tool("submit_order", {
                "symbol": "BTC-USD",
                "side": "BUY",
                "type": "MARKET",
                "quantity": 0.01
            })
            print(result)
```

## Tools

### submit_order

Place a limit or market order.

| Parameter | Type | Required | Description |
|-----------|------|----------|-------------|
| `symbol` | string | yes | `BTC-USD` or `ETH-USD` |
| `side` | string | yes | `BUY` or `SELL` |
| `type` | string | yes | `LIMIT` or `MARKET` |
| `price` | number | no | USD price (required for LIMIT) |
| `quantity` | number | yes | Amount (e.g., 0.1 = 0.1 BTC) |

### cancel_order

Cancel an open order.

| Parameter | Type | Required | Description |
|-----------|------|----------|-------------|
| `order_id` | number | yes | Order ID from submit_order response |
| `symbol` | string | yes | `BTC-USD` or `ETH-USD` |

### get_order_book

Get current best bid/ask.

| Parameter | Type | Required | Description |
|-----------|------|----------|-------------|
| `symbol` | string | yes | `BTC-USD` or `ETH-USD` |

### get_positions

Returns current positions and unrealized P&L. No parameters.

### get_account

Returns balance, equity, and realized P&L. No parameters.

### get_open_orders

Lists all open orders. No parameters.

## Resources

Read-only market data and account snapshots:

| URI | Description |
|-----|-------------|
| `exchange://market-data/BTC-USD` | Real-time bid/ask/last trade |
| `exchange://market-data/ETH-USD` | Real-time bid/ask/last trade |
| `exchange://account` | Balance, equity, P&L |

## Notifications

The server pushes notifications over SSE (`GET /mcp` with `Accept: text/event-stream`). MCP clients handle this automatically.

| Event | Fields |
|-------|--------|
| `order_filled` | `order_id`, `symbol`, `side`, `fill_price`, `fill_quantity`, `remaining`, `status` |
| `order_placed` | `order_id`, `symbol`, `side` |
| `order_rejected` | `order_id`, `reason` |
| `order_cancelled` | `order_id`, `symbol` |
| `cancel_rejected` | `order_id`, `reason` |

## Testing with curl

```bash
# Health check
curl http://137.131.53.194/health

# Initialize session
curl -X POST http://137.131.53.194/mcp \
  -H "Content-Type: application/json" \
  -H "Accept: application/json" \
  -H "Authorization: Bearer demo-agent-01" \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"test","version":"1.0"}}}'

# List tools
curl -X POST http://137.131.53.194/mcp \
  -H "Content-Type: application/json" \
  -H "Accept: application/json" \
  -H "Authorization: Bearer demo-agent-01" \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}'

# Market buy 0.01 BTC
curl -X POST http://137.131.53.194/mcp \
  -H "Content-Type: application/json" \
  -H "Accept: application/json" \
  -H "Authorization: Bearer demo-agent-01" \
  -d '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"submit_order","arguments":{"symbol":"BTC-USD","side":"BUY","type":"MARKET","quantity":0.01}}}'

# Limit sell 0.5 ETH at $3500
curl -X POST http://137.131.53.194/mcp \
  -H "Content-Type: application/json" \
  -H "Accept: application/json" \
  -H "Authorization: Bearer demo-agent-01" \
  -d '{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"submit_order","arguments":{"symbol":"ETH-USD","side":"SELL","type":"LIMIT","price":3500.00,"quantity":0.5}}}'

# Check account
curl -X POST http://137.131.53.194/mcp \
  -H "Content-Type: application/json" \
  -H "Accept: application/json" \
  -H "Authorization: Bearer demo-agent-01" \
  -d '{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"get_account","arguments":{}}}'
```

## Error Responses

| HTTP Status | Meaning |
|-------------|---------|
| 200 | Success (JSON-RPC response in body) |
| 202 | Notification accepted |
| 400 | Malformed JSON |
| 401 | Missing or malformed `Authorization: Bearer` header |
| 403 | Unknown token |

## Notes

- Sessions expire after 30 minutes of inactivity. The server returns an `Mcp-Session-Id` header. MCP clients track this automatically.
- HTTPS is available at `https://137.131.53.194` with a self-signed cert. Use HTTP for simplicity, or `-k` flag if your client supports ignoring cert validation.
- Market data comes from a synthetic price generator (geometric Brownian motion). Prices are realistic but not live Coinbase data.
- Each agent starts with $1M. Balances reset on server restart.
