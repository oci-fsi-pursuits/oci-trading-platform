import { Panel } from './Panel';

interface TopologyPanelProps {
  connected: boolean;
}

export function TopologyPanel({ connected }: TopologyPanelProps) {
  return (
    <Panel title="Network Topology">
      <div className="flex flex-col items-center gap-4">
        {/* Simple 3-node cluster visualization */}
        <svg viewBox="0 0 200 120" className="w-full max-w-xs">
          {/* Lines between nodes */}
          <line x1="100" y1="20" x2="40" y2="90" stroke="#2a2a3a" strokeWidth="1.5" />
          <line x1="100" y1="20" x2="160" y2="90" stroke="#2a2a3a" strokeWidth="1.5" />
          <line x1="40" y1="90" x2="160" y2="90" stroke="#2a2a3a" strokeWidth="1.5" />

          {/* Leader node */}
          <circle cx="100" cy="20" r="12" fill="none" stroke={connected ? '#00C853' : '#FF1744'} strokeWidth="2" />
          <circle cx="100" cy="20" r="5" fill={connected ? '#00C853' : '#FF1744'} />
          <text x="100" y="48" textAnchor="middle" fill="#6b6b80" fontSize="8" fontFamily="Inter">
            LEADER
          </text>

          {/* Follower 1 */}
          <circle cx="40" cy="90" r="10" fill="none" stroke="#2a2a3a" strokeWidth="1.5" />
          <circle cx="40" cy="90" r="4" fill="#6b6b80" />
          <text x="40" y="110" textAnchor="middle" fill="#6b6b80" fontSize="8" fontFamily="Inter">
            FOLLOWER
          </text>

          {/* Follower 2 */}
          <circle cx="160" cy="90" r="10" fill="none" stroke="#2a2a3a" strokeWidth="1.5" />
          <circle cx="160" cy="90" r="4" fill="#6b6b80" />
          <text x="160" y="110" textAnchor="middle" fill="#6b6b80" fontSize="8" fontFamily="Inter">
            FOLLOWER
          </text>
        </svg>

        <div className="text-xs text-[var(--color-text-dim)]">
          Phase 1: Single-node mode
        </div>

        {/* Kill Leader button placeholder (Phase 3) */}
        <button
          disabled
          className="px-4 py-2 rounded border border-[var(--color-border)] text-xs text-[var(--color-text-dim)] cursor-not-allowed opacity-50"
          aria-label="Kill Leader Node — available in Phase 3"
        >
          Kill Leader Node (Phase 3)
        </button>
      </div>
    </Panel>
  );
}
