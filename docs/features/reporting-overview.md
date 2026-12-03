# Reporting Overview (candidate reports menu)

Status: **menu only**. This is not a spec. Pick reports from here, then run `/spec` on each chosen one.

Based on the data the built backend holds today (`quote-follow-up-tracker.md`, `auth-and-roles.md`, implementation notes of 2026-11-09): customers (country), quotes (status, owner, `sentAt`, `validUntil`, currency, Incoterm, payment terms, lead time, tons, totals, won/lost data), lines (category, unit, quantity, tons, totals, won quantities), the activity log (follow-ups, status changes, reassignments) and users (REP/MANAGER, active).

---

## 1. Common definitions (shared by every report)

### Scope and permissions
| Rule | Definition |
|---|---|
| Access (user decision 2026-11-09) | The **manager sees all reports** for all reps. A **rep sees only their own performance**: the rep versions of R1–R5 (and any later report marked "Rep") show only their own quotes, customers and activities. Manager-only reports (R6–R13, R15–R17) return 403 for reps. |
| Rep scope | A rep's figures are filtered in the query on `ownerId = currentUser` (quotes and customers). Same endpoints as the manager, narrower scope. A rep cannot pass another rep's id as a filter (ignored, or 403). |
| Manager scope | A manager sees all users. A rep filter is available (`/api/users/options?includeInactive=true`); inactive users show "(inactive)". |
| Team ranking | Reps do **not** see other reps' figures, team totals or rankings. |
| Customer ownership | Each customer belongs to one rep (user decision 2026-11-09). Customer-level reports (R14) follow the customer owner. |
| Excluded always | `SUPERSEDED` quotes. `DRAFT` quotes are excluded from every metric except "Drafts" in the open pipeline. |
| Attribution | A quote is credited to its **current** `ownerId`. When a customer or a rep's book is reassigned, only open quotes move; WON/LOST/EXPIRED quotes keep their owner, so history stays with the rep who closed them. Open quotes reassigned to a new owner are credited to the new owner when they close. (Owner-at-close from REASSIGN activities is a later option.) |

### Dates and periods
All dates are Istanbul calendar dates (`Europe/Istanbul`). Timestamps (`createdAt` of activities) are converted to Istanbul dates before grouping.

| Date | Definition | Used for |
|---|---|---|
| `quotedDate` | `sentAt` | "Quoted" metrics (count, tons, value sent) |
| `wonDate` | Istanbul date of the latest `STATUS_CHANGE` activity with `toStatus = WON` | "Won" metrics |
| `missedDate` | Istanbul date of the **first** `STATUS_CHANGE` into `EXPIRED` or `LOST` (after the latest reopen, once reopen exists). An EXPIRED quote later closed as LOST keeps its EXPIRED date and is counted **once**. | "Missed" metrics |
| `outcomeDate` | `wonDate` or `missedDate` | Win rate, cycle time |
| `activityDate` | Istanbul date of `QuoteActivity.createdAt` | Follow-up counts, reassignments |
| "now" | Snapshot at request time | Open pipeline, overdue follow-ups |

- Note: the expiry job runs at 06:00 on the day **after** `validUntil`, so `missedDate` for an expired quote is normally `validUntil + 1`.
- Granularity: day, week (ISO, Monday start), month, year. Calendar year (open question 6).
- Period rule: each metric uses **its own** date. A quote sent in October and won in November counts as "quoted" in October and "won" in November. Reports state this in a footnote.
- **Prerequisite (S):** add `wonAt` and `missedAt` (date) columns to `quote`, set on the transition and backfilled once from activities. This avoids activity-log joins in every report query. It is optional, but recommended before building R1, R3 and R4.

### Money, tons and counts
| Rule | Definition |
|---|---|
| Currency | Money is **never summed across currencies**. Every money metric is shown per currency (USD, EUR, TRY columns or rows). TRY is excl. KDV. |
| Tons | Tons need no currency, so they are the main **cross-rep, cross-currency** comparison metric. |
| Quoted value / tons | `quoteTotal` / `totalTons` of quotes in scope. |
| Won value / tons | `wonTotal` / `wonTotalTons`. For a partial win, only the won part counts. |
| Partial win | Counts as **1 won quote**. Its unwon part (`quoteTotal - wonTotal`, `totalTons - wonTotalTons`) is shown as a separate "partial shortfall" column. It is **not** counted as missed (open question 7). |
| Missed value / tons | `quoteTotal` / `totalTons` of LOST + EXPIRED quotes. |
| Incomplete tons | If any quote in a total has `tonsIncomplete` (or `wonTonsIncomplete`), the total is shown as "≥ X t" with the count of incomplete quotes. Unknown tons are never estimated. |
| Containers | `tons / quote.tonsPerContainer` (setting, 25), 1 decimal, labelled "≈". Same "≥" rule. |
| Win rate (count) | `WON / (WON + LOST + EXPIRED)`, for quotes whose `outcomeDate` is in the period. EXPIRED counts as a loss. Shown as "n/a" when the denominator is under 5 (to avoid "100%" from 1 deal). |
| Win rate (tons) | `sum(wonTotalTons) / sum(totalTons)` over the same decided quotes, using only quotes with complete tons. Partial wins count partially. |
| Averages | Median for durations (a few long deals distort a mean). Shown with the count `n`. |

---

## 2. Report menu (priority order)

Effort: S = about 1–2 days (backend query + simple mobile table), M = about 3–5 days, L = more than a week or needs new data.

| # | Report | Audience | Impact | Effort | Phase |
|---|---|---|---|---|---|
| R1 | Rep performance (day / week / month / year) | Rep (own), Manager | High | M | MVP |
| R2 | Open pipeline | Rep, Manager | High | S | MVP |
| R3 | Won sales | Rep, Manager | High | S | MVP |
| R4 | Missed sales (lost + expired) | Rep, Manager | High | S | MVP |
| R5 | Follow-up discipline | Rep, Manager | High | S | MVP |
| R6 | Lost reason and competitor analysis | Manager | Medium-High | S | MVP+ |
| R7 | Win rate and conversion funnel | Manager | Medium | S | Later |
| R8 | Quote-to-win cycle time | Manager | Medium | S | Later |
| R9 | Product category and country breakdown | Manager | Medium | S | Later |
| R10 | Tonnage and container volume (won, expected shipment window) | Manager, Export ops | Medium | S | Later |
| R11 | Price realisation vs target price | Manager | Medium | M | Later |
| R12 | Data quality | Manager | Medium (makes R1–R11 trustworthy) | S | Later (cheap, can be MVP) |
| R13 | Reassignment history | Manager | Low | S | Later |
| R14 | Customer activity (dormant and repeat customers) | Rep, Manager | Medium | M | Later |
| R15 | Commercial terms mix (Incoterm, payment terms, lead time vs win rate) | Manager | Low-Medium | S | Later |

---

### R1. Rep performance
- **Question:** How much did each rep quote, win and miss in a day, week, month or year, and how active were they?
- **Audience:** Rep (own row only, as KPI tiles), Manager (all reps, table).
- **Metrics (each by its own date, see section 1):**

| Metric | Definition |
|---|---|
| Quotes sent | count by `quotedDate` |
| Quoted tons | `sum(totalTons)` by `quotedDate` ("≥" rule) |
| Quoted value | `sum(quoteTotal)` per currency by `quotedDate` |
| Follow-ups logged | count of `FOLLOW_UP` activities by `activityDate`, `userId` = rep |
| Won | count, `sum(wonTotalTons)`, `sum(wonTotal)` per currency, by `wonDate` |
| Missed | count, tons, value per currency, by `missedDate` (LOST and EXPIRED split) |
| Win rate | count-based, plus tons-based (section 1) |
| Median days to win | `wonDate - sentAt`, calendar days |

- **Dimensions / filters:** rep (manager only), period, granularity, currency, status of rep (active / all).
- **Granularity:** day and week show only activity metrics (sent, follow-ups, won, missed). Win rate and median days only at month and year (too noisy per day).
- **Display:** manager: table (rows = reps, columns = metrics), one bar chart "won tons per month per rep". Rep: 4 KPI tiles (sent, won tons, win rate, follow-ups this month) plus the same month-by-month table for their own data.
- **Data gaps:** no **targets/quotas** per rep (needed for "% of target"); no **FX rates** (no single total value); no **ERP invoiced/shipped** figures (won ≠ invoiced).
- **Impact:** High | **Effort:** M | **Phase:** MVP.

### R2. Open pipeline
- **Question:** What is open right now, how big is it, and what needs action this week?
- **Audience:** Rep (own), Manager (all).
- **Metrics (snapshot "now"):**

| Metric | Definition |
|---|---|
| Open quotes | count of `SENT` + `NEGOTIATING`, split by status |
| Open tons / containers | `sum(totalTons)`, "≈ containers", "≥" rule |
| Open value | `sum(quoteTotal)` per currency |
| Expiring soon | open quotes with `validUntil` in `today..today+3` |
| Follow-up overdue | open quotes with `nextFollowUpDate < today` |
| Freight expired | open quotes with `freightValidUntil < today` |
| Age buckets | `today - sentAt`: 0–3, 4–7, 8–14, 15–30, 30+ days |
| Drafts | count of `DRAFT` (separate line, not in totals) |

- **Dimensions / filters:** rep, status, customer country, product category (a quote counts in each category it has a line in; tons per line), currency.
- **Granularity:** none (snapshot).
- **Display:** KPI tiles (open count, open tons, open value per currency, expiring soon, overdue) above a list sorted by `validUntil`. Tapping a tile filters the list.
- **Data gaps:** the pipeline **on a past date** cannot be read directly. It can be rebuilt from STATUS_CHANGE activities (later), or a nightly snapshot table can be added if the manager wants a "pipeline trend".
- **Note:** this largely extends the existing "My open quotes" / "Team quotes" lists with a totals header. Cheapest report to build.
- **Impact:** High | **Effort:** S | **Phase:** MVP.

### R3. Won sales
- **Question:** What did we win, for whom, how much and when?
- **Audience:** Rep (own), Manager (all).
- **Metrics:** count, `sum(wonTotalTons)`, `sum(wonTotal)` per currency, "≈ containers", number of partial wins and partial shortfall (tons, value), all by `wonDate`.
- **List columns:** quote no, customer, country, rep, `wonDate`, won tons, won value + currency, Incoterm + place, payment terms, lead time, `orderReference`, partial flag.
- **Dimensions / filters:** period, rep, country, product category, currency, Incoterm, partial only.
- **Granularity:** day, week, month, year.
- **Display:** KPI tiles (won count, won tons, won value per currency) + list; month bar chart of won tons.
- **Data gaps:** the win is recorded at the **quoted price**. If the price was negotiated down without a revision (revisions not built yet), won value is overstated. ERP order or invoice value is not linked (`orderReference` is free text).
- **Impact:** High | **Effort:** S | **Phase:** MVP.

### R4. Missed sales (lost + expired)
- **Question:** What did we miss, why, and which missed deals can still be recovered?
- **Audience:** Rep (own), Manager (all).
- **Metrics (by `missedDate`):**

| Metric | Definition |
|---|---|
| Missed count / tons / value | LOST + EXPIRED, value per currency, split LOST vs EXPIRED |
| Expired not closed | current status `EXPIRED` (the rep never gave a reason) |
| Recoverable | `EXPIRED` with `validUntil` within the last 30 days (still inside the planned revise window) |
| Top lost reasons | count and tons per `lostReason` (expired-not-closed shown as "No reason yet") |
| Expired without any follow-up | missed quotes with zero `FOLLOW_UP` activities |

- **List columns:** quote no, customer, country, rep, `missedDate`, status, reason, competitor origin + price, tons, value + currency.
- **Dimensions / filters:** period, rep, status (LOST / EXPIRED), reason, country, category, currency.
- **Granularity:** day, week, month, year.
- **Display:** KPI tiles + list; a small bar of reasons. Action buttons on rows: "Close as lost", "Duplicate".
- **Data gaps:** no "lost to whom" by company name (only competitor origin). Partial-win shortfall is not counted here (open question 7).
- **Impact:** High | **Effort:** S | **Phase:** MVP.

### R5. Follow-up discipline
- **Question:** Are reps following up on time, or do quotes expire without contact?
- **Audience:** Rep (own, as a nudge), Manager (all).
- **Metrics:**

| Metric | Definition |
|---|---|
| Overdue now | open quotes with `nextFollowUpDate < today`; count and median days overdue, per rep |
| Follow-ups logged | count of `FOLLOW_UP` activities per rep by `activityDate`, split by `channel` |
| Days to first follow-up | first `FOLLOW_UP.createdAt` (Istanbul date) minus `sentAt`, in business days (Mon–Fri), median |
| Expired without contact | quotes that reached EXPIRED with zero `FOLLOW_UP` activities, count and % of expired, by `missedDate` |
| Follow-ups per decided quote | `FOLLOW_UP` count / decided quotes in the period |

- **Dimensions / filters:** rep, period, channel, outcome.
- **Granularity:** day, week, month.
- **Display:** manager table (rep × overdue now, expired without contact %, median days to first follow-up); rep KPI tile "N overdue" linking to "My follow-ups".
- **Data gaps:** contacts made outside the app (email, WhatsApp not logged) are invisible. The report measures **logging** discipline as much as follow-up discipline.
- **Impact:** High (directly targets the core problem "reps forget to follow up") | **Effort:** S | **Phase:** MVP.

### R6. Lost reason and competitor analysis
- **Question:** Why do we lose, and to which origin and price level?
- **Audience:** Manager.
- **Metrics:** count and tons per `lostReason`; per `competitorOrigin`; competitor price vs our price per ton: `ourPricePerTon = quoteTotal / totalTons` (only quotes with complete tons and the **same currency**), gap % = `(ourPricePerTon - competitorPrice) / competitorPrice`. Median gap per origin.
- **Dimensions / filters:** period (`missedDate`), country, category, rep, currency.
- **Granularity:** month, quarter, year.
- **Display:** bar chart per reason; table per competitor origin (count, median gap %).
- **Data gaps:** `ourPricePerTon` is a quote-level blend across lines (different products); a per-line competitor price does not exist. Competitor price is optional, so the sample may be small: show `n`.
- **Impact:** Medium-High | **Effort:** S | **Phase:** MVP+ (it is part of the planned v1.1 manager summary).

### R7. Win rate and conversion funnel
- **Question:** Of the quotes we send, how many get a reply, go to negotiation, and close?
- **Audience:** Manager.
- **Metrics (cohort by `quotedDate`):** sent → got any non-NO_RESPONSE follow-up → reached NEGOTIATING (any STATUS_CHANGE to NEGOTIATING) → WON / LOST / EXPIRED / still open. Percent at each step.
- **Dimensions / filters:** rep, country, category, currency, Incoterm.
- **Granularity:** month, quarter, year (cohorts).
- **Display:** funnel table; recent cohorts show "still open" until decided.
- **Note:** cohort win rate (by `sentAt`) differs from period win rate (by `outcomeDate`, R1). Both are labelled clearly.
- **Impact:** Medium | **Effort:** S | **Phase:** Later.

### R8. Quote-to-win cycle time
- **Question:** How long do deals take to close, and does it differ by country or product?
- **Audience:** Manager.
- **Metrics:** median and 80th percentile of `wonDate - sentAt` and `missedDate - sentAt` (calendar days); number of follow-ups before win; share won within the first validity period (no revision).
- **Dimensions / filters:** rep, country, category, period (`outcomeDate`).
- **Granularity:** month, year.
- **Display:** table + histogram buckets (0–3, 4–7, 8–14, 15–30, 30+ days).
- **Data gaps:** once revisions exist, the chain should be measured from the **first** revision's `sentAt` (needs a query on `quoteNo`).
- **Impact:** Medium | **Effort:** S | **Phase:** Later.

### R9. Product category and country breakdown
- **Question:** Which products and markets bring the volume, and where do we win?
- **Audience:** Manager.
- **Metrics:** per category (line level): quoted tons, won tons (`wonTons`), won value per currency, line count with unknown tons. Per country (quote level): quotes sent, won count, win rate, won tons, won value per currency.
- **Dimensions / filters:** period, rep, currency, coating.
- **Granularity:** month, quarter, year.
- **Display:** two tables; one bar chart of won tons per country (top 10).
- **Data gaps:** no region or customer segment (distributor, contractor, end user). Category list is still an assumption to verify.
- **Impact:** Medium | **Effort:** S | **Phase:** Later.

### R10. Tonnage and container volume
- **Question:** How many tons and containers did we win, and when should they ship?
- **Audience:** Manager, Export operations.
- **Metrics:** won tons and "≈ containers" per week/month by `wonDate`; **expected shipment window** per won quote = `wonDate + leadTimeWeeksMin` to `wonDate + leadTimeWeeksMax` weeks; tons expected to ship per future week (placed in the min week, as a rough load view).
- **Dimensions / filters:** Incoterm, place, country, category.
- **Granularity:** week, month.
- **Display:** table of the next 12 weeks with tons and containers; list of won quotes in each week.
- **Data gaps:** no actual production or shipment dates (no order tracking, no ERP); 25 t per container is a rough average and depends on product; no container type (20'/40').
- **Impact:** Medium | **Effort:** S | **Phase:** Later.

### R11. Price realisation vs target price
- **Question:** How far below our price do customers counter, and on which products?
- **Audience:** Manager.
- **Metrics (per line, latest `targetPrice` from the latest COUNTER_OFFER on that line):** gap % = `(unitPrice - targetPrice) / unitPrice`; median gap per category, country and currency; outcome of quotes with a counter-offer (won / lost / expired).
- **Dimensions / filters:** period (`activityDate` of the counter-offer), category, unit, currency, country.
- **Granularity:** month, quarter.
- **Display:** table per category × unit; list of the largest gaps.
- **Data gaps:** the **final agreed price is not stored** (win is at the quoted price until revisions exist), so true "realisation" cannot be measured yet. Prices only compare within the same unit **and** currency. No wire rod / zinc cost index to compare against.
- **Impact:** Medium | **Effort:** M | **Phase:** Later (after revisions).

### R12. Data quality
- **Question:** Can we trust the numbers in the other reports?
- **Audience:** Manager.
- **Metrics:** % of lines with `tonsUnknown` (per rep, per unit); % of LOST with reason OTHER or NO_RESPONSE; EXPIRED not closed (count, oldest); % of PRICE/COMPETITOR losses with a competitor price; won quotes without `orderReference`.
- **Granularity:** month.
- **Display:** one table per rep.
- **Impact:** Medium | **Effort:** S | **Phase:** Later (cheap; can join the MVP if tons are often unknown).

### R13. Reassignment history
- **Question:** Which quotes moved between reps, when and why?
- **Audience:** Manager.
- **Metrics / list:** all `REASSIGN` activities: date, quote, from, to, actor, note (bulk on deactivation vs single); count per period; outcome of reassigned quotes.
- **Filters:** period, from rep, to rep.
- **Display:** list.
- **Data gaps:** "from" and "to" are only in the note text. Structured `fromUserId` / `toUserId` fields on the activity would be needed for filtering (small migration).
- **Impact:** Low | **Effort:** S | **Phase:** Later.

### R14. Customer activity (dormant and repeat customers)
- **Question:** Which customers have stopped asking for quotes, and who buys again?
- **Audience:** Rep, Manager.
- **Metrics:** per customer: last `sentAt`, last `wonDate`, quotes and wins in the last 12 months, won tons; "dormant" = won before but no quote in N days (setting, e.g. 90); repeat = 2+ wins in 12 months.
- **Filters:** country, rep (owner of last quote, since customers are not strictly owned).
- **Display:** list sorted by days since last quote.
- **Data gaps:** a rep sees only customers they quoted; customers without a quote in the app are invisible; seasonality per product is unknown.
- **Impact:** Medium (supports the "repeat order" step) | **Effort:** M | **Phase:** Later.

### R15. Commercial terms mix
- **Question:** Do Incoterm, payment terms or lead time change our win rate?
- **Audience:** Manager.
- **Metrics:** count and win rate per Incoterm, per `balanceMethod`, per `advancePercent` bucket (0, 1–29, 30–99, 100), per lead time bucket; lost reasons PAYMENT_TERMS / LEAD_TIME / FREIGHT_LOGISTICS share.
- **Granularity:** quarter, year.
- **Display:** table.
- **Impact:** Low-Medium | **Effort:** S | **Phase:** Later (needs a few months of data).

---

## 3. Data gaps summary

| Gap | Blocks | What to add | Size |
|---|---|---|---|
| FX rates | Any single-currency total, cross-currency ranking | Daily rate table (source to confirm), rate **stored** on the quote at `sentAt` and at `wonDate`; reports convert to one reporting currency | M |
| Targets / quotas per rep | "% of target" in R1 | `sales_target` table: rep, period (month), tons and/or value per currency | S |
| ERP invoiced / shipped figures | Won vs invoiced, collection, real shipment dates (R10) | ERP export or integration; manual `orderReference` today | L |
| Final agreed price | R3 accuracy, R11 | Revisions (v1.1), or editable won price per line | S–M |
| `wonAt` / `missedAt` columns | Query speed and simplicity for R1, R3, R4 | Two date columns + one-time backfill | S |
| Historical pipeline | Pipeline trend over time | Nightly snapshot table, or rebuild from activities | S–M |
| Structured reassign fields | Filtering in R13 | `fromUserId`, `toUserId` on REASSIGN activities | S |
| Customer segment / region | Segment analysis in R9, R14 | Optional `segment` field on customer | S |
| Lead source | "Where do won deals come from" (fair, website, agent, repeat) | Optional `source` field on quote | S |

---

## 4. Domain review corrections (2026-11-09)

The domain-expert review confirmed the base approach (tons as the cross-rep metric, per-currency money, the "≥" rule, each metric on its own date). These corrections override the report definitions above where they conflict.

| # | Correction | Affects |
|---|---|---|
| D1 | **Count re-quote chains once.** Expiry followed by a new quote is the normal cycle in wire (short validity because of rod and zinc prices), not a loss. Link a duplicate or revision to its source quote (`sourceQuoteId` on Duplicate; revisions share `quoteNo`) and count the chain once, with the outcome of its last quote. Until the link exists, show win rate **both with and without EXPIRED**, and do not use the "with EXPIRED" figure for rep ranking. Today the link exists only as note text ("Duplicated from Q-…"). | R1, R4, R7, win rate; answers open question 4 |
| D2 | **Our-side reasons.** Add a lost reason for "Price withdrawn / market moved (our side)" and "Capacity / we declined". Exclude them from the rep's win rate, but show them in R4 and R6. Needs a small enum change in the quote tracker. | R1, R4, R6 |
| D3 | **Won vs confirmed.** A verbal yes is not an order; many wins are cancelled before the advance arrives or the L/C is opened. Add an optional "confirmed" flag with a date (advance received or L/C opened). Report won and confirmed tons separately, plus cancellations after a win. | R1, R3, R10; open question 9 |
| D4 | **Price per ton is the core metric.** Add won (and quoted) average price per ton per product category, unit and currency to R1, R3 and R9. Never blend categories: galvanized, annealed and mesh/fence prices are far apart. | R1, R3, R9 |
| D5 | **Compare prices on the same Incoterm basis.** CIF/DAP include freight (about €40–120/t per lane), EXW/FOB do not, and competitor prices are often FOB or ex-works. R6 and R11 compare only like-for-like Incoterm groups, per line category (not the quote-level blend). Record the basis of the competitor price later. | R6, R11 |
| D6 | **Load factors per category.** 25 t per container fits wire coils; welded mesh and fence rolls fill by volume (about 10–18 t), and EU loads often go by truck (about 24 t). Use tons per load **per product category** and show "≈ loads". Never compute one container figure across mixed categories. Factors to verify with export operations. | R2, R3, R10 |
| D7 | **Seasonality.** Fencing and construction mesh peak in the European spring, South America is the opposite season, August and the Bayram holidays are slow. Compare with the same month last year and show a rolling 12 months in R1, R3 and R9. Drop day granularity from the rep view (week and month are enough). R5 business days exclude Turkish public holidays once the holiday calendar exists. | R1, R3, R5, R9 |
| D8 | **New report R16, raw material spread (Later).** A monthly wire rod (and zinc, e.g. LME) index next to quoted and won price per ton, as an approximate spread. A manually entered monthly index is enough at first. Which index the company uses must be verified. | new |
| D9 | **New report R17, payment and credit exposure (Later).** Won and open tons and value by payment method (advance, CAD, D/A, L/C, insured open account); later, open won value per customer against the credit insurance limit. Credit data probably sits in ERP or with finance. | new; extends R15 |
| D10 | **Country mix and repeat customers move up.** Put the country filter and a country breakdown (tons and price per ton) into R3 now. Move R14 (repeat and dormant customers) to **MVP+**: distributors reorder regularly, and a missed reorder cycle is the earliest warning sign. | R3, R14 |
| D11 | **Trade-measure and regulatory losses** are already covered by the quote tracker's `TRADE_MEASURE` and `COMPLIANCE` (CBAM) lost reasons; R6 must show them as their own rows. Check the current EU steel safeguard regime before wording any spec. | R6 |
| D12 | **Tons win rate cap.** If a customer orders more than quoted (only possible after a revision), tons win rate can exceed 100%; cap it at 100% and show the raw value in a tooltip. | win rate |

---

## 5. Recommended first set (after domain review)

| Order | Report | Why first |
|---|---|---|
| 0 | Prerequisites: `wonAt` / `missedAt` columns, `sourceQuoteId` on Duplicate (D1), the our-side lost reasons (D2), and one shared report query layer with the section 1 and 4 rules | One place for the period, currency, partial-win, chain and "≥" rules; without D1 and D2 the first rep ranking will be disputed |
| 1 | **R2 Open pipeline** (S) | Mostly a totals header on existing lists; daily use by reps and the manager |
| 2 | **R5 Follow-up discipline** (S) | Targets the core problem (forgotten follow-ups, quotes expiring without contact) |
| 3 | **R3 Won sales + R4 Missed sales** (S each, one screen with a Won / Missed toggle), with price per ton and the country breakdown in R3 | Explicitly requested; same list engine, different date and status filter |
| 4 | **R1 Rep performance** (M), week / month / year | Explicitly requested; built last because it reuses the won/missed/quoted definitions from 1–3 |
| 5 | **R12 Data quality** (S) | Cheap, and makes all the others trustworthy |

Leave R10 out until per-category load factors and the confirmed flag (D3) exist.

Total: about 2–2.5 weeks of backend + simple mobile tables and KPI tiles. Charts and export come after.

---

## 6. Open questions for the company

1. **Where are reports read?** On the phone, or does the manager want a desktop view or an **Excel/CSV export**? (Changes display effort a lot.)
2. **Reporting currency:** EUR or USD? EU sales (Italy, Netherlands, Germany, Spain) are typically in EUR, South America in USD. Which FX source, stored at the win (or confirmation) date?
3. ~~Visibility~~ **Decided 2026-11-09:** reps see only their own performance; the manager sees all reports.
4. **Expired = lost?** Should an expired quote count against the rep's win rate, even if the customer simply did not answer? (Current rule: yes.)
5. **Targets:** do reps have monthly or yearly targets (tons, value, or both)? Who sets them?
6. **Fiscal year and week:** is the year the calendar year, and does the week start on Monday?
7. **Partial wins:** should the unwon part of a partial win count as "missed"?
8. **Credit for reassigned deals:** current owner (proposed), or the rep who owned the quote when it was sent?
9. **Won vs invoiced:** does the manager judge performance on won quotes, or on ERP invoices and collections? If invoices, an ERP export is needed.
10. **Push or pull:** is a weekly summary (e.g. Monday 08:30 push to the manager) wanted, or only on-demand screens?
11. **Container planning:** does export operations want the expected shipment window (R10), and are lead times reliable enough for it?
12. **Load factors:** tons per container or truck for each product category (wire coils, mesh panels, fence rolls).
13. **Credit insurance:** is there a per-customer insured limit, and where is it kept (ERP, finance)?
14. **Raw material index:** which wire rod and zinc price index does the company follow?
