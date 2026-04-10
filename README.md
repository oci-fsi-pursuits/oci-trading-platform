# Machu Picchu — OCI Crypto Exchange Demo

A demo crypto exchange on Oracle Cloud Infrastructure using [Aeron](https://aeron.io/) for ultra-low latency messaging. Built to demonstrate OCI's performance advantage over AWS/Azure to enterprise financial services customers.

## What This Is

- **Matching engine** — Java CLOB (Central Limit Order Book) with BTC-USD and ETH-USD pairs
- **Live market data** — Coinbase websocket feed normalized through Aeron transport
- **Hard benchmarks** — P50/P99/P999 latency with deterministic replay via Aeron Archive
- **Failover demo** — Multi-region Aeron Cluster with a "kill button" that proves zero-order-loss recovery
- **RDMA showcase** — OCI Cluster Network with RoCE v2 for sub-5µs state replication
- **Trading agent interface** — MCP server for AI agents to submit orders and consume market data
- **Fully automated** — Terraform + Ansible from zero to running exchange

## Status

**Design phase** — no code yet. The design doc at [`docs/design.md`](docs/design.md) is the source of truth.

## Getting Started with gstack

This project uses [gstack](https://github.com/garrytan/gstack) skills for design iteration, code review, and deployment. Install gstack first, then use the skills below.

### Install gstack

```bash
# Global install (recommended)
cd ~/.claude/skills
git clone https://github.com/garrytan/gstack.git
cd gstack && ./setup
```

### Clone and explore

```bash
git clone git@github.com:oci-fsi-pursuits/oci-trading-platform.git
cd oci-trading-platform
git checkout jimmycal/office-hours
```

### Design iteration

Start a new design session to propose changes or explore alternatives:

```
/office-hours
```

gstack will discover the existing design doc at `docs/design.md` and offer to build on it or start fresh.

### Review the design

Run structured reviews from different perspectives:

```
/plan-eng-review      # Architecture, data flow, edge cases, test coverage
/plan-ceo-review      # Scope, strategy, 10-star product thinking
/plan-design-review   # UI/UX gaps in the dashboard
```

### When ready to implement

```
/plan-eng-review      # Lock in the implementation plan
# ... write code ...
/qa                   # QA test the running exchange
/ship                 # Create a PR with changelog
```

## Architecture

```
Coinbase WS → Ingest Gateway → [Aeron] → Matching Engine → [Aeron] → Dashboard
                                  ↓                            ↓
                            Aeron Archive                 MCP Server
                            (replay)                   (trading agents)
```

### OCI Infrastructure

| Role | Shape | Why |
|------|-------|-----|
| Matching Engine | BM.Optimized3.36 | 3.0 GHz base, RDMA-capable |
| Load Generator | BM.HPC.E5 | 144 cores for synthetic order generation |
| Dashboard | VM.Standard.E5.8 | VM is sufficient, saves cost |

### Three-Phase Build

1. **Single-node exchange** — live order book + latency dashboard on one bare-metal instance
2. **Aeron Archive + replay** — deterministic benchmarks, offline demo capability
3. **Aeron Cluster + failover** — RDMA latency showcase + cross-region kill button

See [`docs/design.md`](docs/design.md) for full details.

## Contributing

1. Read [`docs/design.md`](docs/design.md)
2. Check out the branch: `git checkout jimmycal/office-hours`
3. Use `/office-hours` to start a design session or edit `docs/design.md` directly
4. Push your changes and open a PR

## Tech Stack

| Component | Technology |
|-----------|-----------|
| Matching Engine | Java 21+, custom CLOB |
| Messaging | Aeron (Cluster, Archive) |
| Serialization | SBE (Simple Binary Encoding) |
| Market Data | Coinbase Advanced Trade WebSocket |
| Agent Interface | MCP Server (JSON-RPC 2.0) |
| Dashboard | React + Lightweight Charts |
| Infrastructure | OCI Bare Metal + RDMA Cluster Network |
| IaC | Terraform + Ansible |

## Related

- [Bullish Exchange](https://bullish.com) — production reference running Aeron on Google Cloud
- [Aeron](https://github.com/real-logic/aeron) — high-performance messaging
- [exchange-core](https://github.com/exchange-core/exchange-core) — Java matching engine (evaluated as potential starting point)
