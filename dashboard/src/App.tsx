import { useEffect, useState } from 'react';
import { useExchangeSocket } from './hooks/useExchangeSocket';
import { TopBar } from './components/TopBar';
import { BottomBar } from './components/BottomBar';
import { OrderBookPanel } from './components/OrderBookPanel';
import { LatencyTheaterPanel } from './components/LatencyTheaterPanel';
import { TopologyPanel } from './components/TopologyPanel';
import { TradeTape } from './components/TradeTape';
import { AgentPanel } from './components/AgentPanel';
import { StatusPage } from './components/StatusPage';

const WS_URL = `ws://${window.location.host}/ws`;

function useHash(): string {
  const [hash, setHash] = useState(window.location.hash);
  useEffect(() => {
    const onHashChange = () => setHash(window.location.hash);
    window.addEventListener('hashchange', onHashChange);
    return () => window.removeEventListener('hashchange', onHashChange);
  }, []);
  return hash;
}

function App() {
  const hash = useHash();
  const [symbol, setSymbol] = useState('BTC_USD');
  const {
    connected,
    marketData,
    trades,
    matchingLatency,
    e2eLatency,
    messageCount,
    latestTimestamps,
  } = useExchangeSocket(WS_URL);

  if (hash === '#/status') {
    return (
      <StatusPage
        connected={connected}
        marketData={marketData}
        trades={trades}
        latency={matchingLatency}
      />
    );
  }

  const symbolTrades = trades.filter(t => t.symbol === symbol);
  const currentMarketData = marketData[symbol];

  return (
    <>
      <TopBar
        connected={connected}
        messageCount={messageCount}
        symbol={symbol}
        onSymbolChange={setSymbol}
      />

      <main className="flex-1 p-4 grid grid-cols-3 grid-rows-2 gap-4 min-h-0">
        {/* Top row: Latency Theater (2 cols) + Order Book (1 col) */}
        <LatencyTheaterPanel
          matchingLatency={matchingLatency}
          e2eLatency={e2eLatency}
          latestTimestamps={latestTimestamps}
        />
        <OrderBookPanel data={currentMarketData} />

        {/* Bottom row: Trade Tape + Topology + Agent */}
        <TradeTape trades={symbolTrades} />
        <TopologyPanel connected={connected} />
        <AgentPanel />
      </main>

      <BottomBar latency={matchingLatency} />
    </>
  );
}

export default App;
