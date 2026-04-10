import { Panel } from './Panel';
import type { LatencyStats } from '../types/exchange';

interface LatencyPanelProps {
  latency: LatencyStats;
}

export function LatencyPanel({ latency }: LatencyPanelProps) {
  const hasData = latency.count > 0;

  return (
    <Panel title="Latency Metrics">
      {!hasData ? (
        <div className="text-[var(--color-text-dim)]">
          Measuring...
        </div>
      ) : (
        <div className="space-y-4">
          {/* Headline P99 */}
          <div className="text-center">
            <div className="text-xs text-[var(--color-text-dim)] uppercase tracking-wider mb-1">
              Matching Latency P99
            </div>
            <div className="font-mono text-5xl font-bold text-[var(--color-latency)]">
              {formatNs(latency.p99)}
            </div>
            <div className="font-mono text-sm text-[var(--color-text-dim)] mt-1">
              {latency.count.toLocaleString()} samples
            </div>
          </div>

          {/* Percentile breakdown */}
          <div className="grid grid-cols-2 gap-3">
            <PercentileCard label="P50" value={latency.p50} />
            <PercentileCard label="P99" value={latency.p99} />
            <PercentileCard label="P99.9" value={latency.p999} />
            <PercentileCard label="Max" value={latency.max} />
          </div>

          {/* Histogram bar chart */}
          <div className="pt-2">
            <LatencyHistogram samples={latency.samples} />
          </div>
        </div>
      )}
    </Panel>
  );
}

function PercentileCard({ label, value }: { label: string; value: number }) {
  return (
    <div className="bg-[var(--color-bg)] rounded px-3 py-2">
      <div className="text-xs text-[var(--color-text-dim)]">{label}</div>
      <div className="font-mono text-sm text-[var(--color-latency)]">{formatNs(value)}</div>
    </div>
  );
}

function LatencyHistogram({ samples }: { samples: number[] }) {
  if (samples.length === 0) return null;

  const BUCKETS = 20;
  const max = samples[samples.length - 1] ?? 1;
  const bucketSize = max / BUCKETS;

  const counts = new Array(BUCKETS).fill(0) as number[];
  for (const s of samples) {
    const idx = Math.min(Math.floor(s / bucketSize), BUCKETS - 1);
    counts[idx]++;
  }

  const maxCount = Math.max(...counts);

  return (
    <div className="flex items-end gap-px h-16">
      {counts.map((count, i) => (
        <div
          key={i}
          className="flex-1 bg-[var(--color-latency)] rounded-t opacity-70"
          style={{ height: `${maxCount > 0 ? (count / maxCount) * 100 : 0}%` }}
          title={`${formatNs(i * bucketSize)}–${formatNs((i + 1) * bucketSize)}: ${count}`}
        />
      ))}
    </div>
  );
}

function formatNs(ns: number): string {
  if (ns < 1_000) return `${ns}ns`;
  if (ns < 1_000_000) return `${(ns / 1_000).toFixed(1)}µs`;
  return `${(ns / 1_000_000).toFixed(2)}ms`;
}
