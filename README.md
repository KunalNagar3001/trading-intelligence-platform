# Trading Intelligence Platform

![CI](https://github.com/KunalNagar3001/trading-intelligence-platform/actions/workflows/ci.yml/badge.svg)

A Spring Boot backend for Indian equities and commodity ETFs. It streams live prices through Kafka,
fires price alerts, keeps named watchlists, serves price charts, scores news sentiment, tracks portfolios with
real-time P&L, and pushes live prices to clients over WebSocket.

## Architecture

```
                 ┌─────────────────┐   quotes    ┌───────────────┐
 Yahoo Finance ─▶│ LivePriceSched. │────────────▶│ Redis         │◀── REST quote API (cache, TTL 10s)
                 └────────┬────────┘             └───────────────┘
                          │ PriceEvent (keyed by symbol, 3 partitions)
                          ▼
                 ┌─────────────────┐
                 │ Kafka           │  price-events        failures ─▶ price-events.DLT
                 └───┬─────────┬───┘
       group: alert  │         │ group: websocket
                     ▼         ▼
          PriceAlertConsumer   PriceWebSocketConsumer ─▶ WebSocket clients
          PriceHistoryConsumer ─▶ MongoDB price_history (group: price-history)
          (MySQL alerts ─▶ email)

 News API ─▶ NewsFetchScheduler ─▶ NewsAggregatorService (tag symbols, score sentiment, save to MongoDB)
                                          └─ strong sentiment only ─▶ Kafka news-events
                                                 ─▶ NewsProcessingConsumer ─▶ email holders

 MySQL: users, instruments, holdings, transactions, alerts,     MongoDB: news, price history, stock DNA
         watchlists, watchlist items
```

Alert and WebSocket consumers use separate consumer groups, so each receives every price event independently.
Malformed messages go straight to a dead-letter topic.

The price scheduler polls each distinct symbol once per cycle: every symbol that any user holds, has an active alert
on, or has on a watchlist. Prices are shared; who receives them is decided per user at delivery time.

Charts are separate from this pipeline: `GET /api/charts/{symbol}` reads Yahoo's chart endpoint on demand and caches
the answer in Redis (shared by all users). It does not use `price_history`, which holds only point-in-time snapshots
from the moment a symbol started being watched.

## Run it

**Prerequisites:** Java 17, Docker.

Start the four dependencies (adjust to your own setup if you already run them):

```bash
docker run -d --name tip-mysql -p 3306:3306 -e MYSQL_ROOT_PASSWORD=changeme -e MYSQL_DATABASE=trading_platform mysql:8
docker run -d --name tip-mongo -p 27017:27017 mongo:7
docker run -d --name tip-redis -p 6379:6379 redis:7
docker run -d --name tip-kafka -p 9092:9092 apache/kafka:latest
```

**Required environment variables**

| Variable | Purpose |
|---|---|
| `DB_PASSWORD` | MySQL password (must match `MYSQL_ROOT_PASSWORD` above) |
| `NEWS_API_KEY` | API key for the news provider |

Strongly recommended: `JWT_SECRET`, at least 32 characters (for example `openssl rand -base64 48`). It signs login
tokens, and the app refuses to start if it is set but too short. If it is not set, the app generates a random key at
startup and logs a warning, which works locally but logs everyone out on every restart.

Optional: `DB_USERNAME` (default `root`), and `MAIL_USERNAME` / `MAIL_PASSWORD` / `MAIL_HOST` / `MAIL_PORT`
for alert emails. Without `MAIL_USERNAME`, emails are skipped with a warning.

**Start**

```bash
DB_PASSWORD=changeme NEWS_API_KEY=your-key ./mvnw spring-boot:run
```

On first start the app creates its tables and seeds a few NSE instruments (`src/main/resources/data.sql`).

**Tests**

```bash
./mvnw test
```

Unit tests need no running services.

## Dashboard (React)

A small single-page dashboard in `frontend/` (React + Vite): sign in, see your portfolio re-valued live from the
WebSocket price stream, buy and sell, manage price alerts, keep named watchlists with live prices, and click any symbol to open its
price chart.

```bash
cd frontend
npm install
npm run dev          # http://localhost:5173
```

The backend must be running on port 8080 (set `BACKEND_URL` to use another). The dev server proxies `/api` and
`/ws` to it, so no CORS setup is needed. Prices only stream for symbols you hold, have alerts on, or have on
a watchlist, so add a symbol to a watchlist, buy something or add an alert to see live updates.

## Live price WebSocket

Connect to `ws://localhost:8080/ws/prices` and authenticate with the first message:

```json
{"type":"auth","token":"<JWT from /api/auth/login>"}
```

The server replies `{"type":"ready"}`, then sends `{"symbol":"INFY.NS","price":1500.0}` only for symbols that user
holds, has an active alert on, or has on a watchlist. Clients that don't authenticate within 5 seconds, or send a bad token, are
disconnected (close code 1008) and never receive prices.

## API overview

| Area | Endpoints |
|---|---|
| Auth | `POST /api/auth/register`, `POST /api/auth/login` (returns a JWT) |
| Stocks | `GET /api/stocks/quote/{symbol}`, `/price/{symbol}?limit=100` (stored snapshots, newest first), `/price/{symbol}/latest`, `/search`, `/cache-stats` |
| Portfolio | `GET /api/portfolio`, `/summary` (live P&L), `/transactions`; `POST /buy`, `/sell` |
| Alerts | `POST/GET /api/alerts`, `DELETE /api/alerts/{id}`: target price, stop-loss, percentage change |
| News | `GET /api/news/feed`, `/api/news/{symbol}` |
| Watchlists | `GET/POST /api/watchlists`, `PATCH/DELETE /api/watchlists/{id}`, `POST /api/watchlists/{id}/items`, `DELETE /api/watchlists/{id}/items/{symbol}` |
| Charts | `GET /api/charts/{symbol}?range=1mo` (1d, 5d, 1mo, 6mo, 1y, 5y) |
| Stock DNA | `GET /api/dna/{symbol}` |

All endpoints except `/api/auth/**` and the `/ws/**` WebSocket need `Authorization: Bearer <token>`.

## Symbols

The platform is built for Indian markets and shows every price in rupees, so only **NSE (`.NS`) and BSE (`.BO`)
listings** can be bought, put on an alert or a watchlist, or charted: `TCS.NS`, `M&M.NS`, `BAJAJ-AUTO.NS`,
`500325.BO`. Anything else (`INFY`, the US listing quoted in dollars, `AAPL`, `^NSEI`, `GC=F`) is rejected with `400`
and the message "Only Indian listings are supported". The rule lives in one class, `SymbolPolicy`, so every feature
applies it the same way, and the dashboard's search suggestions only offer symbols that pass it. After that rule, live
mode still checks that Yahoo has a quote for the symbol, and simulated mode that it is in the `instruments` table.
Selling a holding, or removing a watchlist symbol, never applies the rule, so an old entry can always be cleared.

## Watchlists

A user can keep several named lists of symbols to follow. Every symbol on any list streams live prices, with no need
to buy it or set an alert.

- A list called `Default` is created the first time a user opens their watchlists. It can be renamed but not deleted.
- A symbol can be on several lists, but only once per list. Names are unique per user, ignoring capitals.
- Limits: 10 lists per user, 20 symbols per list, and 50 different symbols per user across all lists (each distinct
  symbol costs one Yahoo request per scheduler cycle). Exceeding a limit returns `400`.
- Lists are always loaded through their owner, so another user's list id returns `404`, exactly like an id that does
  not exist.
- Errors: `409` for a duplicate name or a symbol already on the list, `404` for an unknown list or a symbol not on the
  list, `400` for a blank or too long name, an unknown symbol, or deleting the default list.

```bash
# create a list, then add a symbol (symbols are upper-cased, must end in .NS or .BO, and are checked against Yahoo / the instruments table)
curl -X POST localhost:8080/api/watchlists -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"name": "Banking"}'
curl -X POST localhost:8080/api/watchlists/2/items -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"symbol": "sbin.ns"}'
curl localhost:8080/api/watchlists -H "Authorization: Bearer $TOKEN"     # every list with its symbols
```

`WatchlistManagementService` holds the rules. `WatchlistService.symbolsFor(userId)` merges holdings, active alerts and
watchlist symbols for the WebSocket, and the price schedulers include every watchlist symbol in what they poll, so no
Kafka consumer needed to change.

## Price charts

`GET /api/charts/{symbol}?range=1mo` returns the price history of one symbol: for each bar a time (Unix seconds),
open, high, low, close and volume, plus the currency, the exchange time zone, the previous close and Yahoo's latest
price. The dashboard opens it when you click a symbol anywhere (portfolio, live prices, watchlists, alerts).

| `range` | Bar size | Typical points | Cached for |
|---|---|---|---|
| `1d` | 5 minutes | about 75 (the last session) | 60 seconds |
| `5d` | 15 minutes | about 125 | 60 seconds |
| `1mo` (default) | 1 day | about 21 | 15 minutes |
| `6mo` | 1 day | about 125 | 15 minutes |
| `1y` | 1 day | about 250 | 15 minutes |
| `5y` | 1 week | about 260 | 1 hour |

- The data comes from Yahoo Finance's chart endpoint (the one the quote code already uses) and is cached in Redis as
  `chart:{SYMBOL}:{range}`, shared by all users, so 100 people opening the same chart cost one Yahoo request. A Redis
  problem never fails a request: the answer is simply fetched from Yahoo.
- The range list is closed, and the symbol must be an NSE or BSE listing (see Symbols below) before it is URL-encoded
  into the Yahoo URL. A bad symbol, an unsupported range, or a symbol Yahoo has no data for returns `400`; Yahoo being
  unreachable returns `503`.
- Bars Yahoo reports without a close are dropped, and prices are rounded to two decimals.
- On the dashboard the live WebSocket price replaces the newest bar's close, hovering shows a bar's open, high, low,
  close and volume, and a stock you hold gets a dashed line at your average buy price.

```bash
curl "localhost:8080/api/charts/TCS.NS?range=1d" -H "Authorization: Bearer $TOKEN"
```

## How I measured the cache

`scripts/measure-quote-cache.sh` calls `GET /api/stocks/quote/{symbol}` 20 times and prints the cache
hit/miss counters from `/api/stocks/cache-stats` before and after.

```bash
TOKEN=<jwt> ./scripts/measure-quote-cache.sh INFY.NS 20
```

With the Redis quote cache on (10 s TTL), 19 of 20 calls were cache hits. A call that went to Yahoo Finance
took about 120 ms; a cache hit took about 5 ms.

Caveat: the 120 ms figure is a single sample, not an average. Setting
`app.market-data.quote-cache-ttl-seconds=0` turns the cache off for a proper baseline run.

## Known limitations

- **Sentiment is a keyword lexicon, not a model.** Matching is by substring, so "enterprise" scores as a
  rise, "again" as a gain and "growth" as a negative "row"; negation ("does not fall") is not understood.
  Each is captured as a `@Disabled` test in `SentimentServiceTest`.
- **Quotes come from Yahoo Finance's unofficial endpoint**, so they can be rate-limited or unavailable.
  Holdings without a quote fall back to buy price and are flagged `priceStale`.
- **Tokens cannot be revoked and carry no roles.** A login token stays valid for 24 hours (`app.jwt.expiration-ms`) and there is no logout or refresh endpoint.
- **No integration tests yet.** Kafka, MySQL, Mongo and Redis paths are exercised manually, not in CI.
- **The dashboard is minimal:** line charts only (no candlesticks or zoom), no news view, no allocation breakdown and
  no automated tests.
- **WebSocket auth is checked once, at connect.** A token that expires while a connection is open keeps working until the client disconnects, and each connection caches its symbol set for 10 seconds, so a new holding, alert or watchlist symbol can take that long
  to start streaming (a symbol nobody else watches also waits for the next scheduler cycle, up to 15 seconds). The upgrade request itself (`/ws/**`) is still open and any origin is allowed; only authenticated messages receive data.
- **Watchlist limits are checked, not locked.** The 10-list, 20-symbol and 50-symbol limits are read before saving, so a
  burst of simultaneous requests could exceed one by a few. Unique keys still prevent duplicates.
- **The symbol rule is a format check, not a list.** Any `.NS` or `.BO` symbol is accepted if Yahoo has a quote for it,
  even a misspelled or thinly traded one. Indices (`^NSEI`), commodities (`GC=F`) and foreign listings are rejected,
  so they cannot be charted either. Rows saved before the rule existed (for example a US `INFY`) stay in the database;
  they can still be sold or removed, but not added again.
- **Charts depend on Yahoo's unofficial endpoint,** so they are unavailable (`503`) when Yahoo is down and the cache
  is cold. Prices are Yahoo's raw closes, not adjusted for splits and dividends, so a split shows as a drop on long
  charts, and Yahoo keeps only a limited history of intraday bars, which is why `1d` and `5d` use 5- and 15-minute bars.
- **Single-node setup:** Kafka replication factor is 1.
