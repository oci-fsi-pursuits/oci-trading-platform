import { useEffect, useState } from 'react';
import { useExchangeSocket } from './hooks/useExchangeSocket';
import { TopBar } from './components/TopBar';
import { BottomBar } from './components/BottomBar';
import { OrderBookPanel } from './components/OrderBookPanel';
import { LatencyPanel } from './components/LatencyPanel';
import { TopologyPanel } from './components/TopologyPanel';
import { TradeTape } from './components/TradeTape';
import { BenchmarkPanel } from './components/BenchmarkPanel';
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
  const { connected, marketData, trades, latency, messageCount } = useExchangeSocket(WS_URL);

  if (hash === '#/status') {
    return (
      <StatusPage
        connected={connected}
        marketData={marketData}
        trades={trades}
        latency={latency}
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
        {/* Top row */}
        <OrderBookPanel data={currentMarketData} />
        <LatencyPanel latency={latency} />
        <TopologyPanel connected={connected} />

        {/* Bottom row */}
        <TradeTape trades={symbolTrades} />
        <BenchmarkPanel latency={latency} />
        <AgentPanel />
      </main>

      <BottomBar latency={latency} />
    </>
  );
}

export default App;
