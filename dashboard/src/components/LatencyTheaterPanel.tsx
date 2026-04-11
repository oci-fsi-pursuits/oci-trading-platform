import { useState } from 'react';
import { Panel } from './Panel';
import type { LatencyStats } from '../types/exchange';

interface LatencyTheaterPanelProps {
  matchingLatency: LatencyStats;
  e2eLatency: LatencyStats;
  latestTimestamps: {
    ingestNs: number;
    publishNs: number;
    matchNs: number;
    egressNs: number;
  };
}

const PIPELINE_STAGES = [
  { label: 'Ingest', tag: 'T1', key: 'ingestNs' as const },
  { label: 'Publish', tag: 'T2', key: 'publishNs' as const },
  { label: 'Match', tag: 'T3', key: 'matchNs' as const },
  { label: 'Egress', tag: 'T4', key: 'egressNs' as const },
];

/** Log-scale histogram buckets from 1µs to 10ms (20 buckets) */
function buildLogBuckets(): number[] {
  const MIN_NS = 1_000;
  const MAX_NS = 10_000_000;
  const BUCKET_COUNT = 20;
  const logMin = Math.log10(MIN_NS);
  const logMax = Math.log10(MAX_NS);
  const step = (logMax - logMin) / BUCKET_COUNT;
  const edges: number[] = [];
  for (let i = 0; i <= BUCKET_COUNT; i++) {
    edges.push(Math.pow(10, logMin + step * i));
  }
  return edges;
}

const BUCKET_EDGES = buildLogBuckets();
const BUCKET_COUNT = BUCKET_EDGES.length - 1;

function bucketize(samples: number[]): number[] {
  const counts = new Array(BUCKET_COUNT).fill(0) as number[];
  for (const s of samples) {
    let placed = false;
    for (let i = 0; i < BUCKET_COUNT; i++) {
      if (s < BUCKET_EDGES[i + 1]) {
        counts[i]++;
        placed = true;
        break;
      }
    }
    if (!placed) counts[BUCKET_COUNT - 1]++;
  }
  return counts;
}

function formatBucketLabel(ns: number): string {
  if (ns < 1_000) return `${Math.round(ns)}ns`;
  if (ns < 1_000_000) return `${(ns / 1_000).toFixed(0)}µs`;
  return `${(ns / 1_000_000).toFixed(0)}ms`;
}

export function LatencyTheaterPanel({
  matchingLatency,
  e2eLatency,
  latestTimestamps,
}: LatencyTheaterPanelProps) {
  const [activeTab, setActiveTab] = useState<'matching' | 'e2e'>('matching');
  const hasData = matchingLatency.count > 0;

  return (
    <Panel title="Latency Theater" className="col-span-2">
      {!hasData ? (
        <div className="text-[var(--color-text-dim)] text-center py-8">
          Waiting for trade data...
        </div>
      ) : (
        <div className="grid grid-cols-3 gap-6">
          {/* Left: Pipeline diagram */}
          <PipelineDiagram timestamps={latestTimestamps} />

          {/* Center: Dual gauges */}
          <div className="flex flex-col gap-4 justify-center">
            <LatencyGauge
              label="Matching Latency"
              subtitle="T3 − T2"
              stats={matchingLatency}
              color="var(--color-latency)"
            />
            <LatencyGauge
              label="End-to-End Latency"
              subtitle="T4 − T1"
              stats={e2eLatency}
              color="var(--color-oracle-red)"
              isSecondary
            />
            <div className="text-center font-mono text-xs text-[var(--color-text-dim)]">
              {matchingLatency.count.toLocaleString()} samples
            </div>
          </div>

          {/* Right: Histogram */}
          <div className="flex flex-col gap-3">
            <div className="flex gap-1">
              <TabButton
                label="Matching"
                isActive={activeTab === 'matching'}
                onClick={() => setActiveTab('matching')}
              />
              <TabButton
                label="E2E"
                isActive={activeTab === 'e2e'}
                onClick={() => setActiveTab('e2e')}
              />
            </div>
            <LogHistogram
              samples={activeTab === 'matching' ? matchingLatency.samples : e2eLatency.samples}
              color={activeTab === 'matching' ? 'var(--color-latency)' : 'var(--color-oracle-red)'}
            />
          </div>
        </div>
      )}
    </Panel>
  );
}

function PipelineDiagram({ timestamps }: {
  timestamps: { ingestNs: number; publishNs: number; matchNs: number; egressNs: number };
}) {
  const stages = PIPELINE_STAGES;
  const ts = timestamps;

  const deltas = [
    ts.publishNs > 0 && ts.ingestNs > 0 ? ts.publishNs - ts.ingestNs : null,
    ts.matchNs > 0 && ts.publishNs > 0 ? ts.matchNs - ts.publishNs : null,
    ts.egressNs > 0 && ts.matchNs > 0 ? ts.egressNs - ts.matchNs : null,
  ];

  return (
    <div className="flex flex-col gap-2">
      <div className="flex items-center justify-between gap-1">
        {stages.map((stage, i) => (
          <div key={stage.tag} className="flex items-center gap-1 flex-1">
            {/* Node */}
            <div className="flex flex-col items-center min-w-[48px]">
              <div
                className="w-8 h-8 rounded-full border-2 flex items-center justify-center text-[10px] font-mono font-bold"
                style={{
                  borderColor: stage.tag === 'T3' ? 'var(--color-latency)' : 'var(--color-border)',
                  color: stage.tag === 'T3' ? 'var(--color-latency)' : 'var(--color-text-dim)',
                }}
              >
                {stage.tag}
              </div>
              <span className="text-[9px] text-[var(--color-text-dim)] mt-0.5">
                {stage.label}
              </span>
            </div>

            {/* Arrow + delta */}
            {i < stages.length - 1 && (
              <div className="flex-1 flex flex-col items-center">
                <div
                  className="w-full h-px"
                  style={{
                    background: i === 1 ? 'var(--color-latency)' : 'var(--color-border)',
                  }}
                />
                <span
                  className="font-mono text-[9px] mt-0.5"
                  style={{
                    color: i === 1 ? 'var(--color-latency)' : 'var(--color-text-dim)',
                  }}
                >
                  {deltas[i] != null ? formatNs(Math.max(0, deltas[i])) : '—'}
                </span>
              </div>
            )}
          </div>
        ))}
      </div>

      {/* Legend */}
      <div className="flex gap-4 mt-2 text-[10px]">
        <div className="flex items-center gap-1">
          <div className="w-3 h-1 rounded" style={{ background: 'var(--color-latency)' }} />
          <span className="text-[var(--color-text-dim)]">Matching (T3−T2)</span>
        </div>
        <div className="flex items-center gap-1">
          <div className="w-3 h-1 rounded" style={{ background: 'var(--color-oracle-red)' }} />
          <span className="text-[var(--color-text-dim)]">End-to-End (T4−T1)</span>
        </div>
      </div>
    </div>
  );
}

function LatencyGauge({
  label,
  subtitle,
  stats,
  color,
  isSecondary = false,
}: {
  label: string;
  subtitle: string;
  stats: LatencyStats;
  color: string;
  isSecondary?: boolean;
}) {
  return (
    <div className="text-center">
      <div className="text-[10px] text-[var(--color-text-dim)] uppercase tracking-wider">
        {label}
        <span className="ml-1 opacity-60">({subtitle})</span>
      </div>
      <div
        className={`font-mono font-bold ${isSecondary ? 'text-2xl' : 'text-4xl'}`}
        style={{ color }}
      >
        {stats.count > 0 ? formatNs(stats.p99) : '—'}
      </div>
      <div className="flex justify-center gap-4 mt-1">
        <MiniStat label="P50" value={stats.p50} color={color} />
        <MiniStat label="P99.9" value={stats.p999} color={color} />
      </div>
    </div>
  );
}

function MiniStat({ label, value, color }: { label: string; value: number; color: string }) {
  return (
    <div className="text-center">
      <div className="text-[9px] text-[var(--color-text-dim)]">{label}</div>
      <div className="font-mono text-xs" style={{ color, opacity: 0.8 }}>
        {value > 0 ? formatNs(value) : '—'}
      </div>
    </div>
  );
}

function TabButton({
  label,
  isActive,
  onClick,
}: {
  label: string;
  isActive: boolean;
  onClick: () => void;
}) {
  return (
    <button
      onClick={onClick}
      className={`px-2 py-1 text-[10px] font-mono uppercase tracking-wider rounded transition-colors ${
        isActive
          ? 'bg-[var(--color-bg)] text-[var(--color-text)]'
          : 'text-[var(--color-text-dim)] hover:text-[var(--color-text)]'
      }`}
      type="button"
    >
      {label}
    </button>
  );
}

function LogHistogram({ samples, color }: { samples: number[]; color: string }) {
  if (samples.length === 0) {
    return (
      <div className="h-20 flex items-center justify-center text-[var(--color-text-dim)] text-xs">
        No data
      </div>
    );
  }

  const counts = bucketize(samples);
  const maxCount = Math.max(...counts);

  return (
    <div>
      <div className="flex items-end gap-px h-20">
        {counts.map((count, i) => (
          <div
            key={i}
            className="flex-1 rounded-t transition-[height] duration-200"
            style={{
              height: `${maxCount > 0 ? (count / maxCount) * 100 : 0}%`,
              background: color,
              opacity: 0.7,
            }}
            title={`${formatBucketLabel(BUCKET_EDGES[i])}–${formatBucketLabel(BUCKET_EDGES[i + 1])}: ${count}`}
          />
        ))}
      </div>
      <div className="flex justify-between mt-1">
        {[0, Math.floor(BUCKET_COUNT / 2), BUCKET_COUNT - 1].map((i) => (
          <span key={i} className="text-[8px] font-mono text-[var(--color-text-dim)]">
            {formatBucketLabel(BUCKET_EDGES[i])}
          </span>
        ))}
      </div>
      {/* 100µs threshold line label */}
      <div className="text-[8px] font-mono text-[var(--color-text-dim)] text-right mt-0.5 opacity-60">
        Target: &lt;100µs P99
      </div>
    </div>
  );
}

function formatNs(ns: number): string {
  if (ns < 1_000) return `${ns}ns`;
  if (ns < 1_000_000) return `${(ns / 1_000).toFixed(1)}µs`;
  return `${(ns / 1_000_000).toFixed(2)}ms`;
}
