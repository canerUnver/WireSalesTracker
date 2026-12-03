# Reporting MVP: prerequisites + R5, R3, R4, R1 (backend)

Source: `docs/features/reporting-overview.md` (sections 1, 4, 5). That file holds the full metric definitions; this file fixes scope and the decisions needed to build. R2 (open pipeline) and the `report` package with `ReportScope` already exist; reuse them.

Scope: **backend only** (REST + tests). Mobile screens, charts and export come later.

## 1. Prerequisites

### P1. `wonAt` / `missedAt` (date, Istanbul)
- Migration V5: `quote.won_at date null`, `quote.missed_at date null`, indexes on both.
- Set on transition (use `BusinessClock` Istanbul date):
  - into WON: `wonAt = today`.
  - into EXPIRED or LOST: `missedAt = today` **only if null** (an EXPIRED quote later closed as LOST keeps its EXPIRED date and counts once).
- One-time backfill in the migration from `STATUS_CHANGE` activities (`created_at` converted to `Europe/Istanbul`): latest into WON; first into EXPIRED/LOST.
- Exposed read-only in the quote detail DTO.

### P2. `sourceQuoteId` on Duplicate (D1)
- Migration V5: `quote.source_quote_id uuid null` FK to `quote(id)`, indexed.
- `POST /api/quotes/{id}/duplicate` sets it to the source quote. Exposed read-only in the quote detail DTO.
- Backfill: parse the existing SYSTEM activity note `Duplicated from <quoteNo>` and link when the quote number resolves.
- **Re-quoted rule (chain counted once):** a LOST or EXPIRED quote that is the `sourceQuoteId` of at least one quote whose status is not DRAFT is "re-quoted". Re-quoted quotes are excluded from missed totals and win-rate denominators and shown as a separate `requoted` count. The chain's outcome is the outcome of its last quote.

### P3. Our-side lost reasons (D2)
- Add `PRICE_WITHDRAWN_OUR_SIDE` and `CAPACITY_DECLINED` to `LostReason` (update any DB check constraint).
- They count in R4 (flagged `ourSide: true`) but are excluded from win-rate denominators.

### P4. Shared report rules (one place)
One shared query/helper layer used by R1, R3, R4, R5 for: period parsing, scope, per-currency money, the "≥" incomplete-tons rule, partial wins, the re-quoted and our-side exclusions, and win rate.
- **Period params:** `from`, `to` (ISO dates, inclusive; default = current Istanbul month), `granularity` (`DAY`, `WEEK` (ISO, Monday), `MONTH`, `YEAR`; allowed set per report below). Range over 366 days with `DAY` → 400 `VALIDATION_ERROR`.
- **Scope:** `ReportScope` as in R2: rep forced to own data; a rep passing another rep's `repId` → 403; manager may filter by `repId` (inactive reps included).
- **Excluded always:** SUPERSEDED; DRAFT.
- **Money:** never summed across currencies; every money figure is a list of `{currency, amount}`.
- **Tons:** `{tons, incomplete: n}`; when `n > 0` the client shows "≥".
- **Win rate:** `won / (won + missedForRate)` where `missedForRate` = LOST + EXPIRED by `missedAt`, minus re-quoted, minus our-side reasons. Also return `winRateExclExpired` (EXPIRED left out of the denominator). `null` when the denominator is under 5. Tons win rate = `sum(wonTotalTons) / sum(totalTons)` over the same decided quotes with complete tons, capped at 1.0 (raw value also returned).
- **Partial win:** 1 won quote; shortfall (`quoteTotal - wonTotal`, `totalTons - wonTotalTons`) reported separately, never as missed.
- Aggregates are computed in the database, not by loading all quotes into memory.
- No containers/loads in these reports (D6: per-category load factors are not known yet).

## 2. Reports

All under `/api/reports`, GET, authenticated, rep and manager.

### R5. Follow-up discipline: `GET /api/reports/follow-up`
Granularity: DAY, WEEK, MONTH. Per rep (manager: one row per rep; rep: own row):
- `overdueNow`: open live quotes with `nextFollowUpDate < today`; count and median days overdue (snapshot, ignores period).
- `followUpsLogged`: `FOLLOW_UP` activities by the rep, by activity Istanbul date in the period; total and split by channel; plus per-bucket counts.
- `medianBusinessDaysToFirstFollowUp`: first `FOLLOW_UP` date minus `sentAt` date in Mon–Fri business days, for quotes sent in the period that have a follow-up; with `n`. (Turkish holidays later.)
- `expiredWithoutContact`: quotes with `missedAt` in the period that reached EXPIRED with zero `FOLLOW_UP` activities; count and % of expired.
- `followUpsPerDecidedQuote`: follow-ups on quotes decided in the period / decided quotes.

### R3. Won sales: `GET /api/reports/won`
Granularity: DAY, WEEK, MONTH, YEAR. Filters: `repId`, `country`, `category`, `currency`, `incoterm`, `partialOnly`. By `wonAt`:
- Summary: count, won tons ("≥"), won value per currency, partial-win count, partial shortfall (tons, value per currency).
- Buckets per period: count, tons, value per currency.
- Country breakdown (D10): per country: count, tons, value per currency.
- Price per ton (D4): average won price per ton per **product category × currency** from won lines with known tons; never blended across categories; with `n`.
- List (paged, `page`, `size` default 50, sorted by `wonAt` desc): quote no, customer, country, rep, wonAt, won tons, won value + currency, Incoterm + place, payment terms, lead time, order reference, partial flag.

### R4. Missed sales: `GET /api/reports/missed`
Granularity: DAY, WEEK, MONTH, YEAR. Filters: `repId`, `status` (LOST/EXPIRED), `reason`, `country`, `category`, `currency`. By `missedAt`:
- Summary: missed count / tons / value per currency split LOST vs EXPIRED (re-quoted excluded, `requoted` count shown separately); `ourSide` count; `expiredNotClosed` (current status EXPIRED); `recoverable` (EXPIRED, not re-quoted, `validUntil` within the last 30 days, snapshot); `withoutFollowUp` count.
- Buckets per period.
- Reasons: count and tons per `lostReason`; EXPIRED without reason as `NO_REASON_YET`.
- List (paged, sorted by `missedAt` desc): quote no, customer, country, rep, missedAt, status, reason, ourSide, requoted, competitor origin + price, tons, value + currency.

### R1. Rep performance: `GET /api/reports/rep-performance`
Granularity: WEEK, MONTH, YEAR (no DAY, D7). One row per rep (manager: all reps or `repId`; rep: own row only, no team totals or ranking). Per row, overall and per bucket:
- Quotes sent (count, tons, value per currency) by `sentAt`.
- Follow-ups logged by activity date.
- Won (count, tons, value per currency) by `wonAt`.
- Missed (count, tons, value per currency; LOST/EXPIRED split; re-quoted excluded) by `missedAt`.
- Win rate, `winRateExclExpired`, tons win rate, median days to win (`wonAt - sentAt`, calendar days, with `n`): **only for MONTH and YEAR** granularity (`null` otherwise) and for the overall row.
- Won price per ton per category × currency (D4).

## 3. Out of scope (later)
Mobile screens, charts, CSV export; containers/loads (D6); confirmed flag (D3); same-month-last-year / rolling 12 months (D7); Turkish holidays in business days; targets; FX; R12 data quality.

## Acceptance criteria
- [x] V5 adds `won_at`, `missed_at`, `source_quote_id` with backfill; transitions set the dates (EXPIRED→LOST keeps `missedAt`).
- [x] Duplicate sets `sourceQuoteId`; both new fields appear in the quote detail.
- [x] `PRICE_WITHDRAWN_OUR_SIDE` and `CAPACITY_DECLINED` can be used to close as lost.
- [x] Re-quoted and our-side quotes are excluded from win rates; re-quoted are excluded from missed totals and counted separately.
- [x] Win rate is `null` under 5 decided quotes; tons win rate capped at 1.0.
- [x] Money is never summed across currencies; incomplete tons are counted.
- [x] R5, R3, R4, R1 endpoints return the fields above; granularity outside the allowed set → 400.
- [x] A rep sees only own data; a rep passing another rep's `repId` → 403; the manager sees all reps, including inactive.
- [x] Integration tests cover each report's numbers on a small fixture, the scope rules, and the partial-win, re-quoted and our-side cases.

## Implementation notes
- Migration `V5__reporting_prerequisites.sql`; reports in `com.wiresales.report` (`ReportSupport`, `SalesReportRepository`, one `*ReportService` per report).
- Period defaults: a missing `from`/`to` falls back to the current month's start/end. Default granularity DAY (R5, R3, R4), MONTH (R1). Lists are 0-based pages, `size` capped at 200.
- Partial win = `wonTotal < quoteTotal`; shortfall tons use only quotes with complete tons.
- Tons win rate is also `null` under 5 decided quotes; `winRateExclExpired` has its own under-5 check on `won + lost`.
- `source_quote_id` backfill links to the latest revision of the quote number in the "Duplicated from" note. No `lost_reason` check constraint existed, so no schema change was needed for the new reasons.
- R4: `expiredNotClosed` = not-re-quoted EXPIRED in the period; `recoverable` ignores the period but applies the other filters; the list includes re-quoted quotes with a flag.
- R5: `expiredWithoutContact` counts quotes that passed through EXPIRED (even if later LOST) with `missedAt` in the period; `medianBusinessDaysToFirstFollowUp` counts Mon–Fri days after `sentAt` to the first follow-up and is credited to the quote owner.
- Manager rep rows: all active reps plus any user with data in the report (inactive reps with history still show).
- Not tested: the V5 SQL backfills (the migration ran only on an empty database; reviewed by hand).
