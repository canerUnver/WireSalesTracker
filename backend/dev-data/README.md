# Mock data for the local dev database

High-volume, realistic mock data so query plans, indexes and caches can be measured at a believable scale.
**Dev only. It is never a Flyway migration and must never run against anything but the local `sales` database.**

## Two datasets

| | `demo_data.sql` (showing and judging screens) | `mock_data.sql` (load testing) |
|---|---|---|
| Loader | `load-demo-data.ps1`, or `.\dev.cmd -DemoData` | `load-mock-data.ps1` |
| Size | 450 customers, ~3,000 quotes, 8 users, ~6 s | 20,000 customers, 300,000 quotes, 36 users, ~3 min |
| Validation | `validate_demo_data.sql` | `validate_mock_data.sql` |

Both wipe all business data and users. Both are guarded (database `sales` + `-v confirm_wipe=yes`), pure ASCII, and
share the password `MockPass!2026`.

## Demo dataset

`demo_data.sql` builds a plant-sized, believable team that ends yesterday (Istanbul). All dates are relative to the
load day, so rerun it before a demo (`powershell -File backend\dev-data\load-demo-data.ps1`, or
`.\dev.cmd -DemoData` to reload and start the stack; the default `dev.cmd` never reloads). The loader flushes Redis
afterwards. The schema must exist (the backend has run once). `setseed()` keeps the shape the same on every load.

Users (all `MockPass!2026`): `manager@example.test` (Hakan Yildiz), `rep1@example.test` (Ayse Yilmaz),
`rep2@example.test` (Mehmet Ozturk), `rep03` .. `rep07@mock.example.test`. The reps behave differently on purpose:

| Rep | Profile |
|---|---|
| rep1 Ayse Yilmaz | strong closer: ~40 % win rate, repeat customers in Italy / Netherlands / Belgium / Germany |
| rep2 Mehmet Ozturk | close to the team average (Germany, Poland, Central Europe) |
| rep03 Cem Aydin | slow follow-up: quotes expire without a call, most overdue follow-ups (France, Spain, Portugal) |
| rep04 Elif Sahin | average (UK, Balkans) |
| rep05 Burak Celik | loses on price to Chinese offers: South America, Africa, MENA |
| rep06 Zeynep Dogan | average (mixed EU) |
| rep07 Murat Koc | domestic rep, quotes in TRY |

Shape: ~150 customers quoted in the last 12 months, ~75 with won orders; ~4,500 t quoted and ~1,400 t won a month;
5-8 quotes per rep per week; ~25 pending price approvals (mostly 1-5 % below list, about 20 % below the floor, which is
5 % below list in this dataset); ~10 won orders awaiting confirmation (two older than 60 days); 100 leads. Targets are
set so last month's achievement runs from 62 % to 130 % per rep (team about 93 %). Check after a load:

```bash
docker compose exec -T postgres psql -U sales -d sales -f - < backend/dev-data/validate_demo_data.sql
```

Volumes, price bands (EUR 700-1,750 per ton by product) and the market mix come from a domain review, not from company
figures. EU share counts Bulgaria, Greece and Romania as Balkans (as the spec's market list does).

## Mock (load-test) dataset

### What it does

`mock_data.sql` **wipes all business data and all users** (customers, contacts, quotes, lines, activities, approvals,
leads, targets, refresh tokens, `app_user`) and reloads it. Flyway-seeded reference data (`setting`, `price_base`,
`price_extra`, `country_rule`, `trade_measure`, `flyway_schema_history`) is left alone.

It aborts unless `current_database() = 'sales'` **and** the psql variable `confirm_wipe=yes` is passed. The whole load
is one transaction: if anything fails, nothing is changed.

Volume (about, after one run):

| Table | Rows |
|---|---|
| app_user | 36 (3 + 30 mock reps/managers, plus `manager@`, `rep1@`, `rep2@example.test`) |
| customer / customer_contact | 20,000 / 30,000 |
| quote | 299,000 (272,000 quote numbers, ~9% of them revised; only the newest revision is not SUPERSEDED) |
| quote_line | 1.2 M (1-8 per quote) |
| quote_activity | 1.25 M (status changes, follow-ups, revisions) |
| quote_activity_line_price | 200,000 (counter-offer target prices) |
| price_approval / price_approval_line | 16,000 / 16,000 |
| lead | 30,000 |
| sales_target | 1,900 (every rep, every month since 2022-01) |

Quote dates run from 2022-02 to yesterday (Istanbul), skewed towards recent months. Status mix: LOST 28%, EXPIRED 28%,
WON 24%, SUPERSEDED 9%, NOT_QUOTED 3%, DRAFT 3%, SENT + NEGOTIATING 4%. Live (SENT / NEGOTIATING) quotes exist only
for the last ~25 days, because the nightly expiry job would have expired anything older (validity is at most 30 days);
that is why the live share is below the 12% first asked for. Customers sit in about 40 export markets (mostly EU and
MENA); the price list snapshot on sent lines is generated from the script's own list prices (`price_base` stays empty).

## Shared password

Every mock user, and `manager@example.test`, `rep1@example.test`, `rep2@example.test`, uses:

```
MockPass!2026
```

Mock users: `rep01@mock.example.test` .. `rep30@mock.example.test` (REP), `mgr01@mock.example.test` ..
`mgr03@mock.example.test` (MANAGER). The three dev logins are recreated so existing dev habits keep working
(`rep1` and `rep2` own the most customers). Passwords are hashed once with pgcrypto `crypt(..., gen_salt('bf', 10))`
(BCrypt `$2a$`, accepted by Spring Security).

The dev-profile seed (`seedDevUsers`) only creates users whose email is missing, so it does nothing after this load.

## Run it

Docker must be running (`docker compose up -d`). From the repo root:

```powershell
powershell -File backend\dev-data\load-mock-data.ps1
```

or, in bash:

```bash
cat backend/dev-data/mock_data.sql | docker compose exec -T postgres psql -U sales -d sales \
  -v ON_ERROR_STOP=1 -v confirm_wipe=yes -f -
```

It takes about **3 minutes** on a laptop with the tuned `docker-compose.yml` (Postgres 17, 512 MB shared_buffers).
It ends with `ANALYZE`, row counts, the status mix, and `pg_stat_statements_reset()`, so measurements start clean.
The DB grows to roughly 1.5 GB. The backend can keep running; restart it (or wait for the user cache TTL) if a stale
Redis user cache causes a 401 right after loading.

Check the invariants afterwards (every row must show 0 violations; takes a minute):

```bash
docker compose exec -T postgres psql -U sales -d sales -f - < backend/dev-data/validate_mock_data.sql
```

The script is seeded with `setseed(0.42)`, so reruns give very similar data (ids are deterministic; some random
choices can differ if the planner picks another join order).

## Benchmark the API

`benchmark-api.ps1` times the main read endpoints (lists, reports, digest) against a running backend that uses this data:
it logs in as `manager@example.test` and `rep05@mock.example.test`, calls each endpoint `-Runs` times (default 3) with
`curl.exe` and prints the median and maximum in milliseconds plus the response size.

```powershell
powershell -File backend\dev-data\benchmark-api.ps1 -BaseUrl http://localhost:8081 -Runs 3 -Out results.csv
```

Each run is a separate HTTP request, so `pg_stat_statements` shows `calls = runs` per statement; a statement that appears
more often than the number of requests would be a real duplicate. (Checked in round 2: every report statement runs once
per request, the weekly digest runs the weekly metrics three times for three different weeks.)

Note: the first request after a backend start is much slower (JIT, cold caches); look at the median of several runs.
