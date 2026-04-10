import type { LatencyStats } from '../types/exchange';

interface BottomBarProps {
  latency: LatencyStats;
}

export function BottomBar({ latency }: BottomBarProps) {
  const ociCost = latency.count > 0 ? '$0.0012' : '—';

  return (
    <footer className="h-8 border-t border-[var(--color-border)] bg-[var(--color-bg-panel)] flex items-center justify-between px-4 text-xs">
      <div className="flex items-center gap-6 font-mono">
        <span className="text-[var(--color-text-dim)]">Cost per trade:</span>
        <span>
          <span className="text-[var(--color-oracle-red)]">OCI</span>
          <span className="text-[var(--color-text)] ml-1">{ociCost}</span>
        </span>
        <span>
          <span className="text-[#FF9900]">AWS</span>
          <span className="text-[var(--color-text)] ml-1">$0.0034</span>
        </span>
        <span>
          <span className="text-[#0078D4]">Azure</span>
          <span className="text-[var(--color-text)] ml-1">$0.0029</span>
        </span>
      </div>

      <div className="flex items-center gap-2 text-[var(--color-text-dim)]">
        <span className="inline-block w-1.5 h-1.5 rounded-full bg-[var(--color-bid)]" />
        System healthy
      </div>
    </footer>
  );
}
