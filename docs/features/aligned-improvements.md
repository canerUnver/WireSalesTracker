# Aligned improvements: roadmap items 1–7 (backend)

Source: `sales-process-analysis.md` (Part C roadmap as changed by the domain review D.5, problems P1–P67, reports R18–R41) and the aligned position in `verification-questions.md`. Scope is **backend only** (REST + tests). Roadmap item 8 (receivables and credit limits) is out of scope until finance confirms its export format.

Facts still to be confirmed by the export team or a customs advisor (quota volumes, AD753 scope, discount authority) are **data the manager enters**, never hard-coded.

Shared rules (as in `reporting-mvp.md`): `ReportScope` (rep forced to own data, another rep's id → 403, manager sees all), `ReportSupport` period/granularity and money/tons formats, money never summed across currencies, the "≥" tons rule, SUPERSEDED and DRAFT excluded from report metrics. New statuses `NOT_QUOTED` is excluded from every existing metric too. Every new table gets a Flyway migration (V6 onward), `createdAt`/`updatedAt`/`version` where edited. Errors use the existing `{code, message, details}` format.

Build in three phases, one commit (or more) per feature, full `./mvnw verify` at the end of each phase.

---

## Phase A — quote lifecycle

### F1. Quote tracker v1.1 (P22, P24)
Follow the v1.1 rules in `quote-follow-up-tracker.md` (Revisions, Related quote, Reopen, Team quotes filters, Summary). Decisions:
- **Revise:** `POST /api/quotes/{id}/revise` from SENT, NEGOTIATING or EXPIRED, by the owner or the manager. Body = quote fields + lines (QuoteRequest shape) + send fields (SendRequest shape). Creates a new row with the same `quoteNo`, `revisionNo + 1`, status SENT; the previous row becomes SUPERSEDED. REVISION activity on both rows. `sourceQuoteId` is not set by revise.
- **Related quote:** optional `relatedQuoteNo` on create and update (must exist and be visible to the caller, else 400). Duplicate sets it to the source's `quoteNo`.
- **Final agreed price (P24):** the ACCEPTED follow-up takes optional `finalUnitPrices: [{quoteLineId, finalUnitPrice}]`. Stored as `finalUnitPrice` on the line; `wonValue = wonQuantity × (finalUnitPrice ?? unitPrice)`; `wonTotal` follows. Exposed on the line response.
- **Reopen:** `POST /api/quotes/{id}/reopen` (manager only, rep → 403) from WON or LOST to NEGOTIATING; `note` required (400). Clears won/lost fields, `wonAt`, `missedAt`, order fields (F3). `nextFollowUpDate = today + followUpBusinessDays`; if `validUntil < today`, `validUntil = today + defaultValidityDays` unless the body gives one. STATUS_CHANGE activity with the note.
- **Team quotes:** add filters `countryCode`, `sentFrom`, `sentTo`.
- **Manager summary:** `GET /api/quotes/summary?from&to` as described in the tracker spec.

### F2. Inquiry intake and leads (P1, P2, P5, P7) + R18, R19
- **Quote fields:** `inquiryReceivedAt` (date; required on create, default today; not in the future and not more than 14 days before creation → 400), `source` enum (FAIR, WEBSITE, AGENT, B2B_PLATFORM, REFERRAL, REPEAT, COLD_OUTREACH, OTHER, optional), `sourceDetail` (≤100). Backfill existing quotes: `inquiryReceivedAt = coalesce(sentAt, createdAt date)`.
- **Customer fields:** `source`, `sourceDetail` (first source; copied from the lead on conversion).
- **NOT_QUOTED:** new terminal status from DRAFT. `POST /api/quotes/{id}/not-quoted` `{reason, note}` (owner or manager), reason enum SPEC_NOT_PRODUCED, QTY_TOO_SMALL, PRICE_NOT_COMPETITIVE, CAPACITY, CUSTOMER_RISK, OTHER. STATUS_CHANGE activity. Not in open lists; visible in Team quotes with a status filter.
- **Leads:** table `lead`: company name, country, contact name/email/phone, product interest (text), source, sourceDetail, note, owner, nextFollowUpDate, status (OPEN, CONVERTED, DISCARDED), convertedCustomerId, discardReason. Endpoints under `/api/leads`: create (owner = caller), list (rep own, manager all; filter status, overdue), get, patch, `POST /{id}/convert` (creates the customer with the duplicate-customer rule; lead becomes CONVERTED), `POST /{id}/discard` `{reason}`, `POST /{id}/reassign` (manager). Card photo is out of scope (no file storage yet).
- **R18 Inquiry response:** `GET /api/reports/inquiry-response` (WEEK, MONTH; period on `inquiryReceivedAt`). Per rep and overall: median business days `inquiryReceivedAt → sentAt` with n, share answered within 1 and within 2 business days; open drafts by age (0–1, 2–3, 4+ business days, snapshot); NOT_QUOTED count and tons by reason, category, country; win rate by time-to-quote bucket (0–1, 2–3, 4+) using the R1 win-rate rule.
- **R19 Lead source:** `GET /api/reports/lead-source` (manager only; add QUARTER to `Granularity`). Per source and sourceDetail: new leads, converted leads, quotes sent, won count, won tons, won value per currency, win rate. Fair cost is out of scope.

### F3. Order confirmation (P26, P60) + R23
- **Fields on the quote** (set when it becomes WON): `orderStatus` (AWAITING_CONFIRMATION, CONFIRMED, CANCELLED), `piNo`, `piDate`, `advanceReceivedAt`, `lcReceivedAt`, `confirmedAt`, `cancelledAt`, `cancelReason` (NO_ADVANCE, NO_LC, CUSTOMER_CANCELLED, PRICE_DISPUTE, OTHER), `cancelNote`. Existing WON quotes are backfilled to AWAITING_CONFIRMATION.
- `PATCH /api/quotes/{id}/order` (owner or manager, WON only): PI and received dates. **Confirmation rule:** required dates = `advanceReceivedAt` if `advancePercent > 0`, plus `lcReceivedAt` if `balanceMethod` is LC_AT_SIGHT or LC_DEFERRED. When all required dates are present, `confirmedAt` = the latest of them and status CONFIRMED. If nothing is required (no advance, no L/C), `confirmedAt = piDate`.
- `POST /api/quotes/{id}/order/cancel` `{reason, note}` → CANCELLED. The quote stays WON (R3 unchanged) but cancelled orders are reported separately.
- `GET /api/quotes/awaiting-confirmation` (own; manager all): WON + AWAITING, with `daysSinceWon` and `overdue` when over setting `order.confirmationAlertDays` (default 14).
- **R23:** `GET /api/reports/order-confirmation` (WEEK, MONTH; period on `wonAt`). Per rep and overall: won count/tons, confirmed count/tons and share, median days `wonAt → confirmedAt` with n, awaiting list with age, cancelled count/tons by reason. R3 summary gains `confirmed` and `cancelled` Figures.

---

## Phase B — pricing and trade measures

### F4. Price list, floor and approval (P12, P13, P14, P18) + R21, R22
Pricing is **base price per ton plus extras** (domain review X7), not a full matrix.
- **Tables:** `price_base` (category, currency, basePricePerTon, validFrom; history kept; current = latest `validFrom ≤ today`) and `price_extra` (optional category, currency, type DIAMETER / COATING / ZINC_CLASS / PACKING / SMALL_LOT / OTHER, optional conditions `diameterMinMm`, `diameterMaxMm`, `coating`, `zincGsmMin`, `zincGsmMax`, `maxTons`, `amountPerTon`, `validFrom`, `active`). Manager CRUD under `/api/pricing/base` and `/api/pricing/extras`; everyone may read.
- **Setting** `pricing.repMaxDiscountPct` (default 3). `listPricePerTon = base + sum of matching extras`; `floorPricePerTon = list × (1 − repMaxDiscountPct/100)`.
- **Line check:** price per ton = TON unitPrice; KG unitPrice × 1000; ROLL/PIECE/M2 unitPrice / (unitWeightKg / 1000); unknown weight → no check. The list is an ex-works/FOB basis, so the check is **skipped for freight-included Incoterms** (`listCheckSkipped: FREIGHT_INCLUDED`) until a freight table exists. Line response adds `pricePerTon`, `listPricePerTon`, `floorPricePerTon`, `discountPct`, `belowFloor`, `listCheckSkipped`; the quote adds `priceListChanged` (a base or extra used became valid after the quote was created).
- **Approval:** a REP cannot send (send or revise) a quote with a line below floor → 409 `PRICE_APPROVAL_REQUIRED`, unless an APPROVED request covers it (approved price per line ≤ current price). `POST /api/quotes/{id}/price-approval` `{reason, competitorInfo}` creates a PENDING request with a snapshot of the line prices. Manager: `POST /api/price-approvals/{id}/approve|reject` `{note}`; `GET /api/price-approvals?status=` (rep own, manager all). Every step writes a SYSTEM activity on the quote. The manager's own quotes need no approval.
- **Last prices panel (P18):** `GET /api/quotes/price-history?customerId&category`: last 3 quoted, won and target prices per ton for that customer and category (visible quotes), plus the country median of the last 90 days in the same currency and Incoterm group (freight-included or not). Reps see the median, not other reps' quotes.
- **R21 Price discipline** (manager): `GET /api/reports/price-discipline` (MONTH; period on `sentAt`). Median and p80 `discountPct` per rep, category, country; lines below floor by approval status; win rate of discounted vs non-discounted lines; quotes sent with `priceListChanged`.
- **R22 Price map:** `GET /api/reports/price-map` (MONTH, QUARTER). Groups: category × country × currency × Incoterm group × diameter band (< 1.6, 1.6–2.99, ≥ 3.0 mm; mesh/fence by diameter only) × coating (domain review X8). Quoted and won price per ton: median, min, max, IQR, n; flag when (max − min) / median > setting `pricing.spreadFlagPct` (default 8). Rep: own lines plus the anonymised group median.

### F5. Trade-measure card (P40, P65, P66) + R41
- **`country_rule`** per country: required documents (text list), notes, updatedAt/By, version. Manager edits, everyone reads.
- **`trade_measure`:** name (e.g. "EU AD753 welded mesh"), type (ANTI_DUMPING, QUOTA, SAFEGUARD, CBAM, SANCTIONS, OTHER), scope countries (list of codes; token `EU` expands to the EU-27), product categories, CN codes (text), status (INVESTIGATION, REGISTRATION, PROVISIONAL, DEFINITIVE, EXPIRED), expected date, duty rate (text), source URL, note, active. Manager CRUD under `/api/trade-measures`; everyone reads. **No seed data:** the facts are unconfirmed (see verification questions).
- **On the quote detail:** `countryRule` and `tradeMeasures` (active measures matching the customer country and any line category), plus `warnings` (`TRADE_MEASURE`, `MELT_COUNTRY_MISSING`).
- **Melt country (P65):** optional `meltCountry` (2-letter) per quote line. For EU customers, sending without it returns the quote with warning `MELT_COUNTRY_MISSING` (not blocking, the rule is unconfirmed).
- **Loss link:** optional `tradeMeasureId` on the lost follow-up and close-lost when `lostReason = TRADE_MEASURE`.
- **R41 Trade-measure exposure** (manager): `GET /api/reports/trade-measure-exposure`. Per active measure: open (SENT, NEGOTIATING) tons and value per currency; WON awaiting confirmation and confirmed tons; matching orders won in the last 90 days with lines lacking `meltCountry`; losses tagged to the measure per month. Matching is line-level (customer country in scope and line category in scope).

---

## Phase C — management and customers

### F6. Targets, weekly digest, CSV (P56, P58) + R20, R38
- **`sales_target`:** rep, month (first day), `tons`, optional `valueUsd`, `valueEur`, `valueTry`. Manager `PUT /api/targets/{repId}/{yyyy-MM}`, `GET /api/targets?year=` (rep own, manager all).
- **R20 Target attainment:** `GET /api/reports/target-attainment` (MONTH, QUARTER, YEAR). Per rep: won tons and value per currency vs target, confirmed tons (F3), attainment % (null without a target), year to date, and for the current month a run-rate (actual / elapsed business days × business days in the month).
- **R38 Weekly digest:** `GET /api/reports/weekly-digest?weekStart=` (default: the last completed ISO week). Manager: quotes sent, won, missed (count, tons, value per currency) vs the previous week and the same week last year; open pipeline and quotes expiring this week; overdue follow-ups per rep; top 5 open deals by tons; won not confirmed (F3); late reorders (F7); pending price approvals (F4). Rep: own overdue follow-ups, quotes expiring this week, late reorders, own awaiting confirmation. Push/email delivery is out of scope (no mail infrastructure yet).
- **CSV:** `format=csv` on the report endpoints that return a list (won, missed, order-confirmation awaiting list, reorder-radar, leads list) returns `text/csv` (UTF-8 with BOM so Excel opens Turkish characters correctly, `,` separator, RFC 4180 quoting, header row) of that list with the same filters and scope.

### F7. Reorder radar, contacts, segment (P47, P50, P52) + R30
- **Customer:** `segment` enum (DISTRIBUTOR, FENCE_INSTALLER, CONTRACTOR_PROJECT, AGRICULTURE, MANUFACTURER, RETAIL, OTHER, optional) and `groupName` (≤120, optional).
- **Contacts:** table `customer_contact` (name, role PURCHASING / FINANCE / LOGISTICS / OWNER / OTHER, email, phone, whatsApp flag, language, primary flag). CRUD under `/api/customers/{id}/contacts` with the customer edit rules (owner or manager). The existing contact fields stay as they are.
- **R30 Reorder radar:** `GET /api/reports/reorder-radar` (snapshot; scope by customer owner; filters rep, country, segment, category). Per customer, counting wins that are not CANCELLED orders: wins and won tons in the last 12 months, median days between wins (needs ≥ 3 wins), last win date, `expectedNextOrder = lastWon + median`, days late, open quote yes/no, and status:
  - `LATE`: today > expected + 20% of the median and no open quote (not for CONTRACTOR_PROJECT).
  - `SEASONAL_LATE` (domain review X10): customers whose won tons are mostly WELDED_FENCE_ROLL or WELDED_MESH_PANEL, or segment FENCE_INSTALLER, are judged on the same window last year instead: a win in the next/past 30 days last year and none in that window this year, and no open quote.
  - `DORMANT`: won before, no quote in the last `reorder.dormantDays` (setting, default 90).
  - `ON_TRACK`, `IRREGULAR` (< 3 wins).
  - Plus a monthly repeat rate: customers with 2+ wins / customers with 1+ win in the trailing 12 months.

---

## Out of scope
Receivables and credit limits (roadmap #8), card photo upload, fair cost, push/email delivery, an EXPORT_OPS role, freight rate table, quote/PI PDF, mobile screens.

## Acceptance criteria
- [x] F1: revise, related quote, final agreed price (won value uses it), manager-only reopen with note, Team filters, summary.
- [x] F2: `inquiryReceivedAt` rules, source fields, NOT_QUOTED, leads with convert/discard/reassign, R18, R19 (manager only).
- [x] F3: order fields and confirmation rule, cancel, awaiting list with alert days, R23, R3 confirmed/cancelled.
- [x] F4: base + extras, floor from the setting, line check incl. skip for freight-included, approval blocks a rep's send, price history, R21, R22.
- [x] F5: country rules, trade measures with `EU` expansion, matching on quote detail, melt-country warning, loss link, R41.
- [x] F6: targets, R20, R38 for manager and rep, CSV on list reports.
- [x] F7: segment, group name, contacts, R30 with LATE / SEASONAL_LATE / DORMANT and repeat rate.
- [x] Scope: reps see only their own data everywhere; manager-only endpoints return 403 for reps.
- [x] Integration tests per feature, including the scope rules; the full `./mvnw verify` passes after each phase.

## Implementation notes
Backend only; migrations V6 to V12; the last full `./mvnw verify` ran 147 unit and 199 integration tests, all green. Assumptions taken where the spec was open:

**Phase A (quote lifecycle)**
- Revise: the body must be a complete quote (only `relatedQuoteNo` is carried over); the new row keeps the owner of the revised quote; EXPIRED quotes can be revised up to 30 days after `validUntil`. A manager may also revise, mark not-quoted and update the order of a rep's quote.
- Quote numbers come from a counter table (row lock) instead of a DB sequence per year.
- Order dates cannot be cleared again and cannot be in the future; a cancelled order is final (409). `reopen` also clears order fields.
- The "Duplicated from" activity records the caller as actor; reassign of a single quote is allowed in any status (target active and different).
- Settings ranges for `quote.followUpBusinessDays`, `order.confirmationAlertDays` and `reorder.dormantDays` are assumptions (the spec gives none).

**Phase B (pricing and trade measures)**
- A rep sends or revises below floor only with an APPROVED request; only the quote owner requests; the manager never needs one. The price check is snapshotted on the lines when the quote is sent (a DRAFT shows the live check).
- R22 groups mesh and fence lines by wire diameter band and coating like wire (aperture and panel size are not used).
- No seed data for country rules or trade measures; `MELT_COUNTRY_MISSING` is a warning only and never blocks.

**Phase C (management and customers)**
- Targets: set for REP users only, any month, PUT is an upsert; a rep may read only own targets. R20 counts a monthly target in a period when the month starts inside it (no pro-rating of mid-month periods); attainment is a ratio (`0.8000` = 80%) and value attainment is per currency; the run-rate uses Monday to Friday, no holiday calendar.
- R38: `weekStart` is moved back to its Monday; "same week last year" is 52 weeks earlier; "expiring this week" means validity ends within 7 days from today; missed excludes re-quoted quotes; late reorders are LATE and SEASONAL_LATE; the rep digest has null manager sections.
- CSV: columns are the JSON item fields (record component names), at most 100000 rows, text starting with = + - @ (not numbers) is prefixed with a quote against formula injection; `format` other than `json` or `csv` is 400. The leads CSV covers all pages of the filtered list.
- Customers: a segment cannot be cleared once set (null = unchanged); a blank `groupName` clears it. Contacts: one primary per customer (the first becomes primary automatically; marking another clears the old one), PUT replaces a contact.
- R30: every non-cancelled WON quote counts as one win (same-day wins give a gap of 0); the median uses all wins ever, the counts and tons the trailing 12 months; DORMANT is checked first; an open quote is a DRAFT, SENT or NEGOTIATING quote; "seasonal" = segment FENCE_INSTALLER or more than half of the won tons in WELDED_FENCE_ROLL or WELDED_MESH_PANEL; the repeat rate is one figure for the trailing 12 months (not one per month).
