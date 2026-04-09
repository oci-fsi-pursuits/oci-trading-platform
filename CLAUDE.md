# Machu Picchu — OCI Crypto Exchange Demo

## What This Is

A demo crypto exchange on Oracle Cloud Infrastructure (OCI) using Aeron for ultra-low latency messaging. The goal is to demonstrate OCI's performance and scale advantage over AWS/Azure to enterprise FSI customers. Bullish exchange (Aeron on Google Cloud) is the production reference architecture.

## Status

**Phase: Design / Ideation** — The design doc at `docs/design.md` is the source of truth. We are iterating on the design before writing code. Team members should review, comment, and propose changes to the design doc.

## Design Doc

The full design doc lives at `docs/design.md`. It covers:
- Problem statement and target audience (FSI CTOs)
- OCI shape selection (BM.Optimized3.36 for matching engine, BM.HPC.E5 for load gen)
- 3-phase vertical slice: (1) single-node exchange, (2) Aeron Archive replay, (3) Aeron Cluster failover
- Deployment automation: Terraform + Ansible
- MCP server for trading agent integration
- Success criteria with hard latency targets

## How to Contribute

1. **Check out the branch** and read `docs/design.md`
2. Use `/office-hours` to start a new design session if you want to propose changes
3. Use `/plan-ceo-review` or `/plan-eng-review` to review the design with different lenses
4. Edit `docs/design.md` directly for small changes, or create a new design doc for major alternatives

## Key Architecture Decisions

- **Aeron Cluster** for messaging + consensus (not Kafka, Chronicle Queue)
- **Pure Java** including Aeron media driver (simplicity over marginal µs gains from C media driver)
- **BM.Optimized3.36** for matching engine (3.0 GHz base, RDMA Cluster Network compatible)
- **Two cluster configs:** RDMA same-AD (latency benchmark) + cross-region (failover demo)
- **MCP server** embedded in exchange gateway for trading agent access
- **Terraform + Ansible** for fully automated deployment (no manual clicks)

## Tech Stack

| Component | Technology |
|-----------|-----------|
| Matching Engine | Java 21+, custom CLOB |
| Messaging | Aeron (embedded media driver, Cluster, Archive) |
| Serialization | SBE (Simple Binary Encoding) |
| Market Data | Coinbase Advanced Trade WebSocket API |
| Agent Interface | MCP Server (JSON-RPC 2.0) |
| Dashboard | React + Lightweight Charts + WebSocket |
| Latency Metrics | HdrHistogram |
| Infrastructure | OCI Bare Metal, Cluster Network (RDMA/RoCE v2) |
| IaC | Terraform + Ansible |

## Build & Deploy

No code yet — see `docs/design.md` for the proposed project structure and deployment flow.

## Related Projects

- **Trading Agent** (separate repo) — AI agent that consumes market data and executes trades via the MCP server exposed by this exchange

## Skill routing

When the user's request matches an available skill, ALWAYS invoke it using the Skill
tool as your FIRST action. Do NOT answer directly, do NOT use other tools first.
The skill has specialized workflows that produce better results than ad-hoc answers.

Key routing rules:
- Product ideas, "is this worth building", brainstorming → invoke office-hours
- Bugs, errors, "why is this broken", 500 errors → invoke investigate
- Ship, deploy, push, create PR → invoke ship
- QA, test the site, find bugs → invoke qa
- Code review, check my diff → invoke review
- Update docs after shipping → invoke document-release
- Weekly retro → invoke retro
- Design system, brand → invoke design-consultation
- Visual audit, design polish → invoke design-review
- Architecture review → invoke plan-eng-review
- Save progress, checkpoint, resume → invoke checkpoint
- Code quality, health check → invoke health
