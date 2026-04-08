import { Panel } from './Panel';

export function AgentPanel() {
  return (
    <Panel title="AI Trading Agent">
      <div className="space-y-4">
        <div className="flex items-center gap-2 text-[var(--color-text-dim)]">
          <span className="inline-block w-2 h-2 rounded-full bg-[var(--color-text-dim)]" />
          No agent connected
        </div>

        <div className="bg-[var(--color-bg)] rounded p-3 font-mono text-xs text-[var(--color-text-dim)]">
          <div className="mb-2 text-[var(--color-text)] text-sm">Connect via MCP</div>
          <code className="text-[var(--color-latency)]">
            mcp://localhost:8081/exchange
          </code>
        </div>

        <div className="space-y-2">
          <div className="grid grid-cols-2 gap-2 text-xs">
            <div className="bg-[var(--color-bg)] rounded px-3 py-2">
              <span className="text-[var(--color-text-dim)]">Orders</span>
              <div className="font-mono text-[var(--color-text)]">—</div>
            </div>
            <div className="bg-[var(--color-bg)] rounded px-3 py-2">
              <span className="text-[var(--color-text-dim)]">Fills</span>
              <div className="font-mono text-[var(--color-text)]">—</div>
            </div>
            <div className="bg-[var(--color-bg)] rounded px-3 py-2">
              <span className="text-[var(--color-text-dim)]">P&L</span>
              <div className="font-mono text-[var(--color-text)]">—</div>
            </div>
            <div className="bg-[var(--color-bg)] rounded px-3 py-2">
              <span className="text-[var(--color-text-dim)]">Position</span>
              <div className="font-mono text-[var(--color-text)]">—</div>
            </div>
          </div>
        </div>
      </div>
    </Panel>
  );
}
