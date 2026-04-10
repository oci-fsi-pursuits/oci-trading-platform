# Design Tokens

Reference for anyone building new panels or extending the dashboard.

## Colors

| Token | Hex | Usage |
|-------|-----|-------|
| `bg-main` | `#0a0a0f` | Page background |
| `bg-panel` | `#12121a` | Panel backgrounds |
| `bg-hover` | `#1a1a25` | Hover / active states |
| `border` | `#2a2a3a` | Panel and divider borders |
| `oracle-red` | `#C74634` | Brand accent |
| `bid-green` | `#00C853` | Bids, positive deltas |
| `ask-red` | `#FF1744` | Asks, negative deltas |
| `latency-cyan` | `#00BCD4` | Latency metrics, highlights |
| `warning-amber` | `#FFC107` | Warnings, caution states |
| `text-primary` | `#e0e0e8` | Default body text |
| `text-dim` | `#6b6b80` | Secondary / muted text |
| `text-bright` | `#ffffff` | Emphasis, active labels |
| `aws` | `#FF9900` | AWS in cost comparison |
| `azure` | `#0078D4` | Azure in cost comparison |
| `gcp` | `#4285F4` | GCP in cost comparison |

## Typography

| Role | Family | Weight | Notes |
|------|--------|--------|-------|
| Data / numbers | JetBrains Mono | 400, 700 | All prices, quantities, latencies |
| Labels / UI | Inter (variable) | 400-700 | Fallback: `system-ui` |

- Source: `@fontsource` via jsDelivr CDN
- `font-display: swap`
- `-webkit-font-smoothing: antialiased`

## Layout

| Element | Value |
|---------|-------|
| Grid | `grid-cols-3 grid-rows-2 gap-4` (3x2) |
| Min viewport width | 1280px (desktop only) |
| Top bar height | `h-12` |
| Bottom bar height | `h-8` |
| Panel corner radius | `rounded-lg` |
| Panel border | 1px solid `#2a2a3a` |
| Panel header padding | `px-4 py-2` |
| Panel content padding | `p-4` |
| Panel title style | `text-xs font-medium uppercase tracking-wider` |

## Components

| Component | Tech | Purpose |
|-----------|------|---------|
| Panel | Custom wrapper | Reusable card with title header + content area |
| TopBar | Custom | Branding, symbol selector, connection status |
| BottomBar | Custom | Cost comparison strip, system health |
| Dialog | Radix UI | Modal overlays |
| Select | Radix UI | Dropdowns |
| Tooltip | Radix UI | Hover hints |
| Price chart | Lightweight Charts | Candlestick / line visualization |

## Interaction States

| State | Visual |
|-------|--------|
| Connected | Green dot (static) |
| Reconnecting | Red dot + `animate-pulse` |
| Symbol active | Background + border + bright text |
| Symbol inactive | Dim text, hover brightens |
| Button disabled | `opacity-50 cursor-not-allowed` |

## Design Philosophy

- Bloomberg Terminal meets Apple keynote
- Institutional, not SaaS
- Dark theme, data-dense
- Monospace numbers, terminal aesthetic
- No card grids, no purple gradients, no centered-everything
