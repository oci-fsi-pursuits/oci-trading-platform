import { Panel } from './Panel';
import type { LatencyStats } from '../types/exchange';

interface BenchmarkPanelProps {
  latency: LatencyStats;
}

const COMPETITORS = [
  { name: 'AWS (c5n.metal)', p99: 450_000, color: '#FF9900' },
  { name: 'Azure (HBv4)', p99: 380_000, color: '#0078D4' },
  { name: 'GCP (c3-highmem)', p99: 320_000, color: '#4285F4' },
];

export function BenchmarkPanel({ latency }: BenchmarkPanelProps) {
  const ociP99 = latency.count > 0 ? latency.p99 : null;

  const ociEntry = { name: 'OCI (BM.Optimized3.36)', p99: ociP99 ?? 0, color: '#C74634' };

  const entries = ociP99 !== null
    ? [...COMPETITORS, ociEntry].sort((a, b) => a.p99 - b.p99)
    : [ociEntry, ...COMPETITORS];

  const maxP99 = Math.max(...entries.map(e => e.p99), 1);

  return (
    <Panel title="Competitive Benchmark">
      <div className="space-y-3">
        {entries.map(entry => (
          <div key={entry.name} className="space-y-1">
            <div className="flex justify-between text-xs">
              <span className="text-[var(--color-text)]">{entry.name}</span>
              <span className="font-mono" style={{ color: entry.color }}>
                {entry.p99 > 0 ? formatNs(entry.p99) : '—'}
              </span>
            </div>
            <div className="h-2 bg-[var(--color-bg)] rounded-full overflow-hidden">
              <div
                className="h-full rounded-full transition-all duration-500"
                style={{
                  width: entry.p99 > 0 ? `${(entry.p99 / maxP99) * 100}%` : '0%',
                  backgroundColor: entry.color,
                  opacity: 0.8,
                }}
              />
            </div>
          </div>
        ))}

        <div className="pt-3 border-t border-[var(--color-border)] text-xs text-[var(--color-text-dim)]">
          * Competitor estimates based on published benchmarks.
          OCI value is measured live.
        </div>
      </div>
    </Panel>
  );
}

function formatNs(ns: number): string {
  if (ns < 1_000) return `${ns}ns`;
  if (ns < 1_000_000) return `${(ns / 1_000).toFixed(1)}µs`;
  return `${(ns / 1_000_000).toFixed(2)}ms`;
}
