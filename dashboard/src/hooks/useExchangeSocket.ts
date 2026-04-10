import { useCallback, useEffect, useRef, useState } from 'react';
import type { ExchangeMessage, Execution, LatencyStats, MarketData } from '../types/exchange';

const MAX_TRADES = 100;
const MAX_LATENCY_SAMPLES = 500;
const RECONNECT_INTERVAL_MS = 2000;

interface ExchangeState {
  connected: boolean;
  marketData: Record<string, MarketData>;
  trades: Execution[];
  latency: LatencyStats;
  messageCount: number;
}

export function useExchangeSocket(url: string): ExchangeState {
  const [connected, setConnected] = useState(false);
  const [marketData, setMarketData] = useState<Record<string, MarketData>>({});
  const [trades, setTrades] = useState<Execution[]>([]);
  const [latency, setLatency] = useState<LatencyStats>({
    count: 0, p50: 0, p99: 0, p999: 0, max: 0, samples: [],
  });
  const [messageCount, setMessageCount] = useState(0);

  const wsRef = useRef<WebSocket | null>(null);
  const samplesRef = useRef<number[]>([]);
  const countRef = useRef(0);

  const connect = useCallback(() => {
    if (wsRef.current?.readyState === WebSocket.OPEN) return;

    const ws = new WebSocket(url);
    wsRef.current = ws;

    ws.onopen = () => setConnected(true);
    ws.onclose = () => {
      setConnected(false);
      setTimeout(connect, RECONNECT_INTERVAL_MS);
    };
    ws.onerror = (e) => {
      console.warn('Exchange WS error:', e);
      ws.close();
    };

    ws.onmessage = (event) => {
      let msg: ExchangeMessage;
      try {
        msg = JSON.parse(event.data);
      } catch {
        console.warn('Exchange WS: malformed message', event.data);
        return;
      }
      countRef.current++;
      setMessageCount(countRef.current);

      if (msg.type === 'marketData') {
        setMarketData(prev => ({ ...prev, [msg.symbol]: msg }));
      } else if (msg.type === 'execution') {
        if (msg.status === 'FILLED' || msg.status === 'PARTIALLY_FILLED') {
          setTrades(prev => [msg, ...prev].slice(0, MAX_TRADES));

          const latNs = msg.matchLatencyNs;
          if (latNs > 0) {
            const samples = samplesRef.current;
            samples.push(latNs);
            if (samples.length > MAX_LATENCY_SAMPLES) {
              samples.shift();
            }
            samplesRef.current = samples;

            const sorted = [...samples].sort((a, b) => a - b);
            setLatency({
              count: sorted.length,
              p50: sorted[Math.floor(sorted.length * 0.5)] ?? 0,
              p99: sorted[Math.floor(sorted.length * 0.99)] ?? 0,
              p999: sorted[Math.floor(sorted.length * 0.999)] ?? 0,
              max: sorted[sorted.length - 1] ?? 0,
              samples: sorted,
            });
          }
        }
      }
    };
  }, [url]);

  useEffect(() => {
    connect();
    return () => {
      wsRef.current?.close();
    };
  }, [connect]);

  return { connected, marketData, trades, latency, messageCount };
}
