import { useCallback, useEffect, useRef, useState } from 'react';

// ---------- helpers ----------
const money = (n) => (n == null ? '–' : '₹' + Number(n).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }));
const pct = (n) => (n == null ? '–' : (n >= 0 ? '+' : '') + Number(n).toFixed(2) + '%');
const tone = (n) => (n > 0 ? 'gain' : n < 0 ? 'loss' : '');

async function api(path, token, options = {}) {
  const res = await fetch(path, {
    ...options,
    headers: { 'Content-Type': 'application/json', ...(token && { Authorization: `Bearer ${token}` }) },
  });
  const text = await res.text();
  if (!res.ok) {
    let message = res.statusText;
    try { message = JSON.parse(text).message || message; } catch { /* body was not JSON */ }
    const err = new Error(message || `Request failed (${res.status})`);
    err.status = res.status;
    throw err;
  }
  try { return JSON.parse(text); } catch { return text; } // login returns a bare token string
}

// Live prices from the backend WebSocket (/ws/prices). The first message authenticates with the JWT; the
// server then sends only prices for symbols this user holds or has alerts on. Reconnects automatically.
function useLivePrices(token, onAuthFail) {
  const [prices, setPrices] = useState({}); // symbol -> { price, dir }
  const [connected, setConnected] = useState(false);
  useEffect(() => {
    setPrices({}); // a different user must never see the previous user's prices
    let socket, timer, stopped = false;
    const connect = () => {
      const scheme = window.location.protocol === 'https:' ? 'wss' : 'ws';
      socket = new WebSocket(`${scheme}://${window.location.host}/ws/prices`);
      socket.onopen = () => socket.send(JSON.stringify({ type: 'auth', token }));
      socket.onmessage = (e) => {
        const msg = JSON.parse(e.data);
        if (msg.type === 'ready') { setConnected(true); return; }
        if (msg.symbol == null) return;
        const { symbol, price } = msg;
        setPrices((prev) => {
          const before = prev[symbol]?.price;
          const dir = before == null || price === before ? prev[symbol]?.dir : price > before ? 'up' : 'down';
          return { ...prev, [symbol]: { price, dir, tick: (prev[symbol]?.tick || 0) + 1 } };
        });
      };
      socket.onclose = (e) => {
        setConnected(false);
        if (e.code === 1008) { if (!stopped) onAuthFail(); return; } // token rejected: reconnecting cannot help
        if (!stopped) timer = setTimeout(connect, 2000);
      };
    };
    connect();
    return () => { stopped = true; clearTimeout(timer); socket?.close(); };
  }, [token, onAuthFail]);
  return { prices, connected };
}

// Symbol field with suggestions from GET /api/stocks/search (Yahoo). Shows Indian listings (.NS first, then .BO).
function SymbolInput({ value, onChange, search, placeholder }) {
  const [items, setItems] = useState([]);
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(-1);
  const latest = useRef(0);      // ignores responses that arrive after a newer search
  const justPicked = useRef(false); // choosing a suggestion must not trigger another search

  useEffect(() => {
    if (justPicked.current) { justPicked.current = false; return; }
    const q = value.trim();
    if (q.length < 2) { setItems([]); return; }
    const id = ++latest.current;
    const timer = setTimeout(async () => {
      try {
        const results = await search(q);
        if (id !== latest.current) return;
        const indian = results.filter((r) => /\.(NS|BO)$/.test(r.symbol))
          .sort((a, b) => Number(b.symbol.endsWith('.NS')) - Number(a.symbol.endsWith('.NS')));
        setItems(indian.slice(0, 8)); setActive(-1); setOpen(true);
      } catch { if (id === latest.current) setItems([]); }
    }, 300);
    return () => clearTimeout(timer);
  }, [value]); // eslint-disable-line react-hooks/exhaustive-deps

  const pick = (item) => { justPicked.current = true; onChange(item.symbol); setOpen(false); setItems([]); };
  const onKeyDown = (e) => {
    if (!open || items.length === 0) return;
    if (e.key === 'ArrowDown') { e.preventDefault(); setActive((a) => Math.min(a + 1, items.length - 1)); }
    else if (e.key === 'ArrowUp') { e.preventDefault(); setActive((a) => Math.max(a - 1, 0)); }
    else if (e.key === 'Enter' && active >= 0) { e.preventDefault(); pick(items[active]); }
    else if (e.key === 'Escape') setOpen(false);
  };

  return (
    <div className="suggest-wrap">
      <input placeholder={placeholder} value={value} required autoComplete="off"
        onChange={(e) => { onChange(e.target.value); setOpen(true); }}
        onKeyDown={onKeyDown} onBlur={() => setOpen(false)} onFocus={() => items.length && setOpen(true)} />
      {open && items.length > 0 && (
        <ul className="suggest">
          {items.map((item, i) => (
            <li key={item.symbol} className={i === active ? 'active' : ''}
              onMouseDown={(e) => { e.preventDefault(); pick(item); }}>
              <span><strong>{item.symbol}</strong> <small>{item.name}</small></span>
              <small>{item.exchange}</small>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

// ---------- login ----------
function Login({ onToken }) {
  const [mode, setMode] = useState('login');
  const [form, setForm] = useState({ name: '', email: '', password: '' });
  const [error, setError] = useState('');
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value });

  const submit = async (e) => {
    e.preventDefault();
    setError('');
    try {
      if (mode === 'register') await api('/api/auth/register', null, { method: 'POST', body: JSON.stringify(form) });
      onToken(await api('/api/auth/login', null, { method: 'POST', body: JSON.stringify({ email: form.email, password: form.password }) }));
    } catch (err) { setError(err.message); }
  };

  return (
    <form className="panel login" onSubmit={submit}>
      <h1>Trading Intelligence Platform</h1>
      <p className="empty">{mode === 'login' ? 'Sign in to see your portfolio.' : 'Create an account.'}</p>
      {mode === 'register' && <input placeholder="Name" value={form.name} onChange={set('name')} required />}
      <input type="email" placeholder="Email" value={form.email} onChange={set('email')} required />
      <input type="password" placeholder="Password" value={form.password} onChange={set('password')} required />
      <div className="row">
        <button type="submit">{mode === 'login' ? 'Sign in' : 'Register'}</button>
        <button type="button" className="ghost" onClick={() => setMode(mode === 'login' ? 'register' : 'login')}>
          {mode === 'login' ? 'New here?' : 'Have an account?'}
        </button>
      </div>
      {error && <p className="err">{error}</p>}
    </form>
  );
}

// ---------- charts ----------
// Click any symbol to open its price history (GET /api/charts/{symbol}?range=...). The server serves it from Yahoo
// through a shared cache; the live WebSocket price, when there is one, replaces the last bar's close.
const RANGES = [['1d', '1D'], ['5d', '5D'], ['1mo', '1M'], ['6mo', '6M'], ['1y', '1Y'], ['5y', '5Y']];
const plain = (n) => Number(n).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });

// Axis label for one bar, in the exchange's time zone (the server sends it, normally Asia/Kolkata).
function axisTime(seconds, range, timeZone) {
  const opts = range === '1d' ? { hour: '2-digit', minute: '2-digit', hour12: false }
    : range === '5d' ? { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit', hour12: false }
    : range === '5y' ? { month: 'short', year: 'numeric' }
    : range === '1mo' ? { day: 'numeric', month: 'short' }
    : { day: 'numeric', month: 'short', year: '2-digit' };
  return new Intl.DateTimeFormat('en-IN', { timeZone: timeZone || 'Asia/Kolkata', ...opts }).format(new Date(seconds * 1000));
}

// Full label for the bar under the pointer: date and time for intraday ranges, date only for daily and weekly bars.
function detailTime(seconds, range, timeZone) {
  const intraday = range === '1d' || range === '5d';
  return new Intl.DateTimeFormat('en-IN', {
    timeZone: timeZone || 'Asia/Kolkata', weekday: 'short', day: 'numeric', month: 'short', year: 'numeric',
    ...(intraday && { hour: '2-digit', minute: '2-digit', hour12: false }),
  }).format(new Date(seconds * 1000));
}

function SymbolLink({ symbol, onOpen }) {
  return <button type="button" className="linklike" title={`Open chart for ${symbol}`} onClick={() => onOpen(symbol)}>{symbol}</button>;
}

function ChartModal({ symbol, buyPrice, prices, call, onClose }) {
  const [range, setRange] = useState('1d');
  const [chart, setChart] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [hover, setHover] = useState(null); // index of the bar under the pointer
  const svgRef = useRef(null);

  useEffect(() => {
    let current = true; // ignore an answer that arrives after the range or symbol has changed
    setLoading(true); setError(''); setHover(null);
    call(`/api/charts/${encodeURIComponent(symbol)}?range=${range}`)
      .then((data) => { if (current) { setChart(data); setLoading(false); } })
      .catch((err) => { if (current) { setChart(null); setError(err.message); setLoading(false); } });
    return () => { current = false; };
  }, [call, symbol, range]);

  useEffect(() => {
    const onKey = (e) => { if (e.key === 'Escape') onClose(); };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);

  // The live price replaces the close (and widens the high or low) of the newest bar.
  const live = prices[symbol]?.price;
  const bars = chart?.points ?? [];
  const points = bars.length && live != null
    ? [...bars.slice(0, -1), { ...bars[bars.length - 1], close: live,
        high: Math.max(bars[bars.length - 1].high, live), low: Math.min(bars[bars.length - 1].low, live) }]
    : bars;

  const last = points.length ? points[points.length - 1].close : null;
  const base = chart?.previousClose ?? (points.length ? points[0].close : null);
  const change = last != null && base != null ? last - base : null;
  const changePct = change != null && base ? (change / base) * 100 : null;
  const color = change == null || change >= 0 ? 'var(--gain)' : 'var(--loss)';
  const rangeLabel = RANGES.find(([value]) => value === range)[1];

  // Drawing area: equal spacing per bar, so overnight and weekend gaps do not leave holes.
  const W = 640, H = 260, pad = { top: 12, right: 66, bottom: 24, left: 8 };
  const innerW = W - pad.left - pad.right, innerH = H - pad.top - pad.bottom;
  const showBuy = Number.isFinite(buyPrice) && buyPrice > 0;
  const closes = points.map((p) => p.close);
  let lo = Math.min(...closes, ...(showBuy ? [buyPrice] : []));
  let hi = Math.max(...closes, ...(showBuy ? [buyPrice] : []));
  if (hi === lo) { lo -= 1; hi += 1; }
  const margin = (hi - lo) * 0.06; lo -= margin; hi += margin;
  const x = (i) => pad.left + (points.length === 1 ? innerW / 2 : (i / (points.length - 1)) * innerW);
  const y = (v) => pad.top + (1 - (v - lo) / (hi - lo)) * innerH;
  const line = points.map((p, i) => `${i ? 'L' : 'M'}${x(i).toFixed(1)},${y(p.close).toFixed(1)}`).join(' ');
  const area = `${line} L${x(points.length - 1).toFixed(1)},${pad.top + innerH} L${x(0).toFixed(1)},${pad.top + innerH} Z`;

  const onMove = (e) => {
    const rect = svgRef.current?.getBoundingClientRect();
    if (!rect || !rect.width || points.length === 0) return;
    const px = ((e.clientX - rect.left) / rect.width) * W;
    const index = Math.round(((px - pad.left) / innerW) * (points.length - 1));
    setHover(Math.min(points.length - 1, Math.max(0, index)));
  };

  const shown = points.length ? points[hover ?? points.length - 1] : null;
  const high = points.length ? Math.max(...points.map((p) => p.high)) : null;
  const low = points.length ? Math.min(...points.map((p) => p.low)) : null;

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal panel" role="dialog" aria-label={`${symbol} chart`} onClick={(e) => e.stopPropagation()}>
        <div className="modal-head">
          <div>
            <h2>{symbol}</h2>
            {last != null && (
              <div className="num price-line">
                {money(last)}
                {change != null && <span className={tone(change)}> {change >= 0 ? '+' : ''}{plain(change)} ({pct(changePct)})</span>}
                <small>{rangeLabel} change</small>
              </div>)}
          </div>
          <button type="button" className="ghost" aria-label="Close chart" onClick={onClose}>✕</button>
        </div>

        <div className="tabs">
          {RANGES.map(([value, label]) => (
            <button key={value} type="button" className={value === range ? 'tab active' : 'tab'} onClick={() => setRange(value)}>{label}</button>))}
        </div>

        {error && <p className="err">{error}</p>}
        {loading && !chart && <p className="empty">Loading chart…</p>}
        {points.length > 0 && (
          <div className={loading ? 'chart-box dim' : 'chart-box'}>
            <svg ref={svgRef} viewBox={`0 0 ${W} ${H}`} role="img" aria-label={`${symbol} price chart, ${rangeLabel}`}
              onPointerMove={onMove} onPointerLeave={() => setHover(null)}>
              <defs>
                <linearGradient id="chart-fill" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0" style={{ stopColor: color, stopOpacity: 0.25 }} />
                  <stop offset="1" style={{ stopColor: color, stopOpacity: 0 }} />
                </linearGradient>
              </defs>
              {[hi, (hi + lo) / 2, lo].map((v) => (
                <g key={v}>
                  <line className="grid-line" x1={pad.left} x2={W - pad.right} y1={y(v)} y2={y(v)} />
                  <text className="chart-axis" x={W - pad.right + 6} y={y(v) + 4}>{plain(v)}</text>
                </g>))}
              {[0, Math.floor((points.length - 1) / 2), points.length - 1].map((i, n) => (
                <text key={n} className="chart-axis" y={H - 6} x={x(i)} textAnchor={n === 0 ? 'start' : n === 2 ? 'end' : 'middle'}>
                  {axisTime(points[i].time, range, chart.timezone)}
                </text>))}
              {showBuy && (
                <g>
                  <line className="buy-line" x1={pad.left} x2={W - pad.right} y1={y(buyPrice)} y2={y(buyPrice)} />
                  <text className="chart-axis" x={pad.left + 4} y={y(buyPrice) - 4}>Your buy {plain(buyPrice)}</text>
                </g>)}
              {points.length > 1 && <path d={area} fill="url(#chart-fill)" />}
              {points.length > 1 && <path className="chart-line" d={line} fill="none" style={{ stroke: color }} />}
              <circle className="chart-dot" cx={x(points.length - 1)} cy={y(last)} r="3.5" style={{ fill: color }} />
              {hover != null && (
                <g>
                  <line className="cross" x1={x(hover)} x2={x(hover)} y1={pad.top} y2={pad.top + innerH} />
                  <circle cx={x(hover)} cy={y(points[hover].close)} r="4" style={{ fill: color }} />
                </g>)}
            </svg>
          </div>)}

        {shown && (
          <div className="chart-details num">
            <div>{detailTime(shown.time, range, chart.timezone)}</div>
            <div>
              Close {plain(shown.close)} · Open {plain(shown.open)} · High {plain(shown.high)} · Low {plain(shown.low)}
              {shown.volume > 0 && <> · Vol {Number(shown.volume).toLocaleString('en-IN')}</>}
            </div>
            <div>Period high {plain(high)} · low {plain(low)}</div>
          </div>)}
      </div>
    </div>
  );
}

// ---------- watchlists ----------
// Named lists of symbols (the server creates a "Default" list on first use). Every symbol on any list streams
// live prices over the same WebSocket as holdings and alerts, so prices here come from the shared `prices` map.
function Watchlists({ call, prices, search, onOpenChart }) {
  const [lists, setLists] = useState([]);
  const [selected, setSelected] = useState(null); // id of the list being shown
  const [symbol, setSymbol] = useState('');
  const [newName, setNewName] = useState('');
  const [error, setError] = useState('');

  const load = useCallback(async () => {
    try {
      const data = await call('/api/watchlists');
      setLists(data);
      setSelected((id) => (data.some((l) => l.id === id) ? id : (data[0]?.id ?? null)));
    } catch (err) { setError(err.message); }
  }, [call]);
  useEffect(() => { load(); }, [load]);

  const current = lists.find((l) => l.id === selected);

  // Runs one change, then reloads every list so the screen always shows what the server has.
  const run = (fn) => async (e) => {
    e?.preventDefault(); setError('');
    try { await fn(); await load(); } catch (err) { setError(err.message); }
  };

  const addSymbol = run(async () => {
    await call(`/api/watchlists/${current.id}/items`, {
      method: 'POST', body: JSON.stringify({ symbol: symbol.trim().toUpperCase() }),
    });
    setSymbol('');
  });
  const removeSymbol = (s) => run(() => call(`/api/watchlists/${current.id}/items/${encodeURIComponent(s)}`, { method: 'DELETE' }));
  const createList = run(async () => {
    const created = await call('/api/watchlists', { method: 'POST', body: JSON.stringify({ name: newName }) });
    setNewName(''); setSelected(created.id);
  });
  const renameList = run(async () => {
    const name = window.prompt('Rename watchlist', current.name);
    if (name && name.trim() && name.trim() !== current.name) {
      await call(`/api/watchlists/${current.id}`, { method: 'PATCH', body: JSON.stringify({ name }) });
    }
  });
  const deleteList = run(async () => {
    if (!window.confirm(`Delete "${current.name}" and its ${current.items.length} symbols?`)) return;
    await call(`/api/watchlists/${current.id}`, { method: 'DELETE' });
  });

  return (
    <section className="panel">
      <h2>Watchlists</h2>
      {error && <p className="err">{error}</p>}
      <div className="tabs">
        {lists.map((l) => (
          <button key={l.id} type="button" className={l.id === selected ? 'tab active' : 'tab'} onClick={() => setSelected(l.id)}>
            {l.name} <small>{l.items.length}</small>
          </button>))}
      </div>
      {current && (
        <>
          {current.items.length === 0 ? <p className="empty">No symbols in this list yet.</p> : (
            <div className="scroll"><table><tbody>
              {current.items.map((item) => {
                const p = prices[item.symbol];
                return (
                  <tr key={item.symbol}>
                    <td><SymbolLink symbol={item.symbol} onOpen={onOpenChart} /></td>
                    <td key={p?.tick} className={`r num ${p?.dir ? 'flash-' + p.dir : ''}`}>{p ? money(p.price) : '–'}</td>
                    <td className="r"><button type="button" className="danger" title="Remove" onClick={removeSymbol(item.symbol)}>×</button></td>
                  </tr>);
              })}
            </tbody></table></div>
          )}
          <form className="row" onSubmit={addSymbol}>
            <SymbolInput placeholder="Add symbol" value={symbol} search={search} onChange={setSymbol} />
            <button type="submit">Add</button>
          </form>
          <div className="row">
            <button type="button" className="ghost" onClick={renameList}>Rename</button>
            {!current.defaultList && <button type="button" className="danger" onClick={deleteList}>Delete list</button>}
          </div>
        </>
      )}
      <form className="row" onSubmit={createList}>
        <input placeholder="New watchlist name" value={newName} onChange={(e) => setNewName(e.target.value)} maxLength={50} required />
        <button type="submit" className="ghost">Create</button>
      </form>
    </section>
  );
}

// ---------- dashboard ----------
function Dashboard({ token, onLogout }) {
  const { prices, connected } = useLivePrices(token, onLogout);
  const [summary, setSummary] = useState(null);
  const [alerts, setAlerts] = useState([]);
  const [error, setError] = useState('');
  const [trade, setTrade] = useState({ symbol: '', quantity: '', assetType: 'EQUITY' });
  const [alert, setAlert] = useState({ symbol: '', alertType: 'TARGET_PRICE', condition: 'ABOVE', value: '' });
  const [chartFor, setChartFor] = useState(null); // { symbol, buyPrice } while a chart is open

  const call = useCallback(async (path, options) => {
    try { return await api(path, token, options); }
    catch (err) { if (err.status === 401 || err.status === 403) onLogout(); throw err; }
  }, [token, onLogout]);

  const searchStocks = useCallback((q) => call('/api/stocks/search?q=' + encodeURIComponent(q)), [call]);

  const reload = useCallback(async () => {
    try {
      const [s, a] = await Promise.all([call('/api/portfolio/summary'), call('/api/alerts')]);
      setSummary(s); setAlerts(a);
    } catch (err) { setError(err.message); }
  }, [call]);
  useEffect(() => { reload(); }, [reload]);

  const act = (fn) => async (e) => {
    e.preventDefault(); setError('');
    try { await fn(); await reload(); } catch (err) { setError(err.message); }
  };

  const placeTrade = (side) => act(() => call(`/api/portfolio/${side}`, {
    method: 'POST',
    body: JSON.stringify({
      symbol: trade.symbol.trim().toUpperCase(), quantity: Number(trade.quantity),
      assetType: trade.assetType, date: new Date().toISOString().slice(0, 10),
    }),
  }));

  const createAlert = act(() => {
    const isPercent = alert.alertType === 'PERCENTAGE_CHANGE';
    return call('/api/alerts', {
      method: 'POST',
      body: JSON.stringify({
        symbol: alert.symbol.trim().toUpperCase(), alertType: alert.alertType, condition: alert.condition,
        ...(isPercent ? { percentageThreshold: Number(alert.value) } : { targetPrice: Number(alert.value) }),
      }),
    });
  });

  // Re-value every holding with the latest WebSocket price, falling back to the API's price.
  const rows = (summary?.holdings || []).map((h) => {
    const live = prices[h.symbol];
    const price = live ? live.price : Number(h.currentPrice);
    const value = price * h.quantity;
    const invested = Number(h.investedValue);
    return { ...h, live, price, value, pl: value - invested, plPct: invested ? ((value - invested) / invested) * 100 : 0 };
  });
  const invested = rows.reduce((s, r) => s + Number(r.investedValue), 0);
  const value = rows.reduce((s, r) => s + r.value, 0);

  // Opening a chart for a symbol you hold also draws your average buy price on it.
  const openChart = (symbol) => {
    const holding = rows.find((r) => r.symbol === symbol);
    setChartFor({ symbol, buyPrice: holding ? Number(holding.buyPrice) : null });
  };

  return (
    <div className="wrap">
      <header className="top">
        <h1>Trading Intelligence Platform</h1>
        <div className="row" style={{ margin: 0, alignItems: 'center' }}>
          <span className="status"><span className={`dot ${connected ? 'on' : ''}`} />{connected ? 'Live' : 'Reconnecting…'}</span>
          <button className="ghost" onClick={onLogout}>Sign out</button>
        </div>
      </header>
      {error && <p className="err">{error}</p>}

      <div className="grid">
        <section className="panel">
          <h2>Portfolio</h2>
          <div className="totals num">
            <div><span>Invested</span><strong>{money(invested)}</strong></div>
            <div><span>Current value</span><strong>{money(value)}</strong></div>
            <div><span>Profit / loss</span>
              <strong className={tone(value - invested)}>{money(value - invested)} ({pct(invested ? ((value - invested) / invested) * 100 : 0)})</strong></div>
          </div>
          {rows.length === 0 ? <p className="empty">No holdings yet. Buy something below.</p> : (
            <div className="scroll"><table>
              <thead><tr><th>Symbol</th><th className="r">Qty</th><th className="r">Avg buy</th><th className="r">Price</th><th className="r">P&amp;L</th></tr></thead>
              <tbody>{rows.map((r) => (
                <tr key={r.symbol}>
                  <td><SymbolLink symbol={r.symbol} onOpen={openChart} />{r.priceStale && !r.live && <span className="stale">stale</span>}</td>
                  <td className="r num">{r.quantity}</td>
                  <td className="r num">{money(r.buyPrice)}</td>
                  <td key={r.live?.tick} className={`r num ${r.live?.dir ? 'flash-' + r.live.dir : ''}`}>{money(r.price)}</td>
                  <td className={`r num ${tone(r.pl)}`}>{money(r.pl)} <small>{pct(r.plPct)}</small></td>
                </tr>))}
              </tbody>
            </table></div>
          )}
          <form className="row">
            <SymbolInput placeholder="Search stock, e.g. Tata Steel" value={trade.symbol} search={searchStocks} onChange={(v) => setTrade({ ...trade, symbol: v })} />
            <input type="number" min="1" placeholder="Qty" value={trade.quantity} onChange={(e) => setTrade({ ...trade, quantity: e.target.value })} required style={{ maxWidth: 80 }} />
            <select value={trade.assetType} onChange={(e) => setTrade({ ...trade, assetType: e.target.value })}>
              <option>EQUITY</option><option>GOLD_ETF</option><option>SILVER_ETF</option>
            </select>
            <button onClick={placeTrade('buy')}>Buy</button>
            <button className="ghost" onClick={placeTrade('sell')}>Sell</button>
          </form>
        </section>

        <div className="col">
          <section className="panel">
            <h2>Live prices</h2>
            {Object.keys(prices).length === 0
              ? <p className="empty">Waiting for prices. Symbols you hold, watch or have alerts on stream here every few seconds.</p>
              : <div className="scroll"><table><tbody>{Object.entries(prices).map(([symbol, p]) => (
                  <tr key={symbol}><td><SymbolLink symbol={symbol} onOpen={openChart} /></td>
                    <td key={p.tick} className={`r num ${p.dir ? 'flash-' + p.dir : ''}`}>{money(p.price)}</td></tr>))}
                </tbody></table></div>}
          </section>
          <Watchlists call={call} prices={prices} search={searchStocks} onOpenChart={openChart} />
        </div>

        <section className="panel" style={{ gridColumn: '1 / -1' }}>
          <h2>Alerts</h2>
          {alerts.length === 0 ? <p className="empty">No active alerts.</p> : (
            <div className="scroll"><table>
              <thead><tr><th>Symbol</th><th>Type</th><th>Condition</th><th className="r">Trigger</th><th /></tr></thead>
              <tbody>{alerts.map((a) => (
                <tr key={a.id}>
                  <td><SymbolLink symbol={a.symbol} onOpen={openChart} /></td><td>{a.alertType.replace('_', ' ').toLowerCase()}</td><td>{a.condition.toLowerCase()}</td>
                  <td className="r num">{a.alertType === 'PERCENTAGE_CHANGE' ? `${a.percentageThreshold}% from ${money(a.basePrice)}` : money(a.targetPrice)}</td>
                  <td className="r"><button className="danger" onClick={act(() => call(`/api/alerts/${a.id}`, { method: 'DELETE' }))}>Delete</button></td>
                </tr>))}
              </tbody>
            </table></div>
          )}
          <form className="row" onSubmit={createAlert}>
            <SymbolInput placeholder="Search stock" value={alert.symbol} search={searchStocks} onChange={(v) => setAlert({ ...alert, symbol: v })} />
            <select value={alert.alertType} onChange={(e) => setAlert({ ...alert, alertType: e.target.value })}>
              <option value="TARGET_PRICE">Target price</option><option value="STOP_LOSS">Stop loss</option><option value="PERCENTAGE_CHANGE">Percentage change</option>
            </select>
            <select value={alert.condition} onChange={(e) => setAlert({ ...alert, condition: e.target.value })} disabled={alert.alertType === 'STOP_LOSS'}>
              <option value="ABOVE">Above</option><option value="BELOW">Below</option>
            </select>
            <input type="number" step="any" min="0" placeholder={alert.alertType === 'PERCENTAGE_CHANGE' ? '% move' : '₹ price'}
              value={alert.value} onChange={(e) => setAlert({ ...alert, value: e.target.value })} required />
            <button type="submit">Add alert</button>
          </form>
        </section>
      </div>

      {chartFor && <ChartModal symbol={chartFor.symbol} buyPrice={chartFor.buyPrice} prices={prices} call={call} onClose={() => setChartFor(null)} />}
    </div>
  );
}

// ---------- root ----------
export default function App() {
  const [token, setToken] = useState(() => sessionStorage.getItem('token'));
  const saveToken = (t) => { sessionStorage.setItem('token', t); setToken(t); };
  const logout = useCallback(() => { sessionStorage.removeItem('token'); setToken(null); }, []);
  return token ? <Dashboard token={token} onLogout={logout} /> : <Login onToken={saveToken} />;
}
