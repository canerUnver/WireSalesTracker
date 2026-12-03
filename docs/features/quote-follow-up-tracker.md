# Quote Follow-up Tracker

### Quote Follow-up Tracker

Problem: Export quotes go out by email or WhatsApp, and reps track them in their heads, in Excel, or in their inboxes. Reps forget to follow up. Wire rod and zinc prices move before the customer answers, so expired prices get accepted or deals go cold. The manager cannot see which quotes are open or why deals are lost.

Solution: A small quote register in the mobile app. The rep records a quote that was already sent through the usual channel: customer, lines (quantity in the customer's unit, price per unit), currency, Incoterm and place, payment terms, lead time and validity. The backend calculates estimated tons, totals, a container estimate, and the follow-up and expiry dates. The rep gets a "My follow-ups" list and logs each contact in one step, including partial wins, target prices and why a deal was lost. The manager sees all open quotes and a won/lost summary. The MVP has no PDF generation, no ERP integration, no price calculation, and sends nothing to customers.

User: Sales rep (primary), sales manager (oversight).

Build order:
1. **v1 (M):** customer search and quick-create with duplicate check; quotes and lines with units and tons conversion; payment terms; lead time; statuses; follow-up logging (partial wins, target price, competitor info); auto-expiry; "Duplicate quote"; "My follow-ups"; "My open quotes"; a minimal "Team quotes" list for managers (filters: rep, status); the `OpenQuoteReassigner` implementation for bulk reassign on user deactivation (contract in `auth-and-roles.md`).
2. **v1.1 (S):** revisions, `relatedQuoteNo`, full "Team quotes" filters (customer country, `sentAt` range), manager summary, single-quote reassign and reopen.

Depends on: `docs/features/auth-and-roles.md` (users, roles, current user, Istanbul clock, `setting` table).

Business rules:

**Roles**
- There are two roles, `REP` and `MANAGER`. A manager has every rep permission and can also own quotes.

**Statuses and transitions**
| From | To | Trigger | Who |
|---|---|---|---|
| DRAFT | SENT | "Mark as sent" | owner |
| SENT | NEGOTIATING | follow-up with outcome COUNTER_OFFER / QUESTIONS | owner |
| SENT, NEGOTIATING | WON | follow-up with outcome ACCEPTED | owner |
| SENT, NEGOTIATING | LOST | follow-up with outcome REJECTED | owner |
| SENT, NEGOTIATING | EXPIRED | daily job | system |
| EXPIRED | LOST | "Close as lost" (reason defaults to NO_RESPONSE) | owner |
| SENT, NEGOTIATING, EXPIRED | SUPERSEDED | "Revise quote" (v1.1; the new revision becomes SENT) | owner |
| WON, LOST | NEGOTIATING | "Reopen", which requires a reason note (v1.1) | manager |
- A rep can delete only their own `DRAFT`. No other status can be deleted.
- Any other transition is rejected with HTTP 409 and the code `INVALID_STATUS_TRANSITION`.
- Every status change appends a `QuoteActivity` row of type `STATUS_CHANGE`.

**Dates (computed on the backend; "today" means the current date in Europe/Istanbul)**
- `sentAt` (date) is set on DRAFT → SENT. The rep can enter a date up to 7 days in the past, because the email may have gone out earlier. A future date or a date more than 7 days back is rejected with 400.
- Validity: the rep enters **either** `validityDays` **or** `validUntil`, and the backend derives the other (`validUntil = sentAt + validityDays`, in calendar days).
  - `validityDays` must be between 1 and 30, so a directly entered `validUntil` must fall in `sentAt + 1` to `sentAt + 30`.
  - If neither is given, `validityDays` = the setting `quote.defaultValidityDays` (7).
  - If both are given and they disagree, the request returns 400.
- Default `nextFollowUpDate = sentAt + quote.followUpBusinessDays` (3), counted in business days with Saturday and Sunday skipped. If the result is earlier than today, use today. If it is later than `validUntil`, use `validUntil`.
- A `nextFollowUpDate` entered by the rep must satisfy `today ≤ date ≤ validUntil`.
- A daily job runs at 06:00. Every `SENT`/`NEGOTIATING` quote with `validUntil < today` becomes `EXPIRED`, and the job writes a `SYSTEM` activity "Auto-expired". The job is idempotent.
- Public holidays are out of scope.

**Lines, units and tons (backend)**
- Each line has a `unit`: TON, KG, ROLL, PIECE, or M2. `quantity` and `unitPrice` are in that unit, and the price is in the quote currency.
- `unitWeightKg` (optional) is the weight in kg of one ROLL, one PIECE or one M2. It is ignored for TON and KG.
- `estimatedTons` per line:
  - TON: `quantity`
  - KG: `quantity / 1000`
  - ROLL, PIECE, M2: `quantity × unitWeightKg / 1000` if `unitWeightKg` is present, otherwise **null**, and the line is flagged `tonsUnknown = true`. Tons are never guessed.
  - Rounded to 3 decimals (HALF_UP).
- `lineTotal = quantity × unitPrice`, rounded to 2 decimals (HALF_UP).
- `quoteTotal = sum(lineTotal)`.
- `totalTons = sum(estimatedTons)` of the lines where tons are known. `tonsIncomplete = true` if any line has `tonsUnknown`. The app then shows "≥ X t (incomplete)".
- `containerEstimate = totalTons / quote.tonsPerContainer` (setting, initial value 25), rounded to 1 decimal. It is informational only and has no validation. It is shown as "≈ N containers", with "incomplete" if `tonsIncomplete`.
- All lines of a quote use the quote's single currency. There is no currency conversion.
- TRY prices exclude KDV (VAT). The app labels them "excl. KDV".

**Line limits (sanity checks, return 400)**
| Unit | quantity | max decimals | unitPrice max (USD/EUR) | unitPrice max (TRY) |
|---|---|---|---|---|
| TON | > 0, ≤ 10,000 | 3 | 100,000 | 10,000,000 |
| KG | > 0, ≤ 10,000,000 | 3 | 100 | 10,000 |
| ROLL | > 0, ≤ 1,000,000 | 0 | 10,000 | 1,000,000 |
| PIECE | > 0, ≤ 1,000,000 | 0 | 10,000 | 1,000,000 |
| M2 | > 0, ≤ 10,000,000 | 2 | 1,000 | 100,000 |
- `unitPrice` must be > 0 and have at most 2 decimals. `unitWeightKg` must be > 0 and ≤ 5,000, with at most 3 decimals.

**Product specification (per line)**
- `productCategory` is required (see Data fields).
- `coating` is optional: NONE, GALVANIZED, or PVC.
- Optional structured fields: `diameterMm` (> 0, ≤ 20, 2 decimals), `zincGsm` (integer, > 0, ≤ 1,000), `aperture` (free text, e.g. "50x50 mm"), `panelOrRollSize` (free text, e.g. "2.0x3.0 m" or "1.5x25 m").
- `specification` (free text) stays. It is required only if none of the structured fields is filled.

**Incoterm and place**
- `incoterm` must be one of EXW, FCA, FOB, CFR, CIF, CPT, CIP, DAP, DPU, DDP. `namedPlace` is required for **every** Incoterm, as Incoterms 2020 requires.
- Form defaults, served by the backend from settings: EXW → "Fabrika" and FOB → "Izmir". Other terms have no default. A default is used only when the rep has not entered a place and the customer has no earlier quote with a place.
- CFR and CIF are **not** blocked for containerized cargo.
- Terms that include freight (CFR, CIF, CPT, CIP, DAP, DPU, DDP) get `freightIncluded = true`, computed, and the app shows a "Freight included" badge.
- `freightValidUntil` (optional date) is allowed only on those terms; on any other term the request returns 400. It must be ≥ `sentAt`. On an open quote with `freightValidUntil < today`, the lists show a "Freight expired" badge. This does not change the status.

**Payment terms (required on SENT)**
- `advancePercent`: integer from 0 to 100.
- `balanceMethod`: one of CAD_DP, DA, LC_AT_SIGHT, LC_DEFERRED, OPEN_ACCOUNT_INSURED.
  - Required if `advancePercent < 100`.
  - Must be empty if `advancePercent = 100` (fully paid in advance, so there is no balance). If it is sent anyway, the request returns 400.
- `paymentNote` (optional, max 300 characters), e.g. "LC 90 days from B/L".

**Lead time (required on SENT)**
- `leadTimeWeeksMin` and `leadTimeWeeksMax` are integers from 1 to 52, with `min ≤ max`. If equal, the app shows "N weeks".

**Customer search and duplicate check**
- When creating a quote, the rep first searches customers: at least 2 characters, matched against `normalizedName` with "contains", returning up to 20 results. A rep sees only their own customers; the manager sees all. Quick-create (name + country) is offered only after a search.
- **Customer ownership (user decision 2026-11-09):** each customer belongs to one rep (`ownerId`, set to the creator on quick-create). A rep can read, edit and quote only their own customers; another rep's customer returns 404. If a rep creates or renames to a name that exists under another rep, the request returns 409 `DUPLICATE_CUSTOMER` with only the owner's name, so the rep can ask the manager. The manager can reassign a customer (`POST /api/customers/{id}/reassign`): its DRAFT/SENT/NEGOTIATING quotes move with it, while WON/LOST/EXPIRED quotes keep their owner.
- `normalizedName` is computed by the backend on create and rename:
  1. Lowercase, locale-independent.
  2. Map Turkish characters: ç→c, ğ→g, ı→i, İ→i, ö→o, ş→s, ü→u.
  3. Replace dots and commas with spaces, then collapse whitespace and trim.
  4. Remove the legal suffix tokens ltd, limited, gmbh, srl, s r l, bv, b v, sl, s l, sa, a s, as, inc, llc from the **end** of the name, repeatedly. For example, "co ltd" leaves "co"; "co" is not on the list and stays.
  5. Remove the remaining dots and spaces between single letters, so "s r l" becomes "srl".
- Exact match on (`countryCode`, `normalizedName`): the request returns 409 `DUPLICATE_CUSTOMER` with the existing customer's id. A unique DB index enforces this.
- Warnings about "similar customers" (fuzzy matching) are v2.

**Duplicate quote and pre-fill**
- "Duplicate quote" works on any quote the user can read, in any status. It creates a new `DRAFT` with:
  - a new `quoteNo` and `revisionNo = 1`
  - the current user as owner
  - the same customer, lines (quantities, prices, units, specification), currency, Incoterm, namedPlace, payment terms, lead time and `freightValidUntil` = null
  - `sentAt`, `validUntil`, `nextFollowUpDate` and won/lost data cleared
- It writes a `SYSTEM` activity on the new quote: "Duplicated from Q-…".
- Pre-fill on a new quote: when a customer is picked, the backend returns the currency, Incoterm, namedPlace, advancePercent, balanceMethod and paymentNote from that customer's most recent non-DRAFT, non-SUPERSEDED quote (by `sentAt`, among quotes visible to the caller). If the customer has no such quote, nothing is pre-filled except the Incoterm place defaults.

**Follow-up logging ("Log follow-up", one screen)**
- Inputs:
  - `channel` (required) and `outcome` (required)
  - `note` (optional)
  - `nextFollowUpDate`, depending on the outcome
  - outcome-specific fields, listed in the table below
- Allowed only when the status is `SENT` or `NEGOTIATING`.
| Outcome | New status | nextFollowUpDate | Outcome-specific fields |
|---|---|---|---|
| NO_RESPONSE | unchanged | required | — |
| CUSTOMER_CONSIDERING | unchanged | required | — |
| COUNTER_OFFER | NEGOTIATING | required | `targetPrice` per line (optional) |
| QUESTIONS | NEGOTIATING | required | — |
| ACCEPTED | WON | must be empty | `wonQuantity` per line; `orderReference` (optional) |
| REJECTED | LOST | must be empty | `lostReason` (required); `lostNote` (required if OTHER); `competitorOrigin` and `competitorPrice` (optional, only if PRICE or COMPETITOR) |
- **Target price is per line, not per quote.** Lines can have different products and units (tons vs rolls), so a single quote-level number cannot be compared with them. Per-line values also feed the v2 price history per product. The app shows one optional field next to each line's price. `targetPrice` must be > 0, in the line's unit and the quote currency.
- **Partial wins:** on ACCEPTED, `wonQuantity` defaults to the line's `quantity` for every line not sent. Each `wonQuantity` must satisfy `0 ≤ wonQuantity ≤ quantity`, with the same decimal rules as `quantity`. At least one line must have `wonQuantity > 0`; if all are 0, the outcome should be REJECTED and the request returns 400. If the customer wants more than was quoted, the rep revises the quote first.
- The backend computes per line `wonTons` (same conversion as `estimatedTons`; null if tons are unknown) and `wonValue = wonQuantity × unitPrice`. It stores `wonTotalTons`, `wonTonsIncomplete` and `wonTotal` on the quote.
- `competitorOrigin` is one of CN, IN, EG, TR_DOMESTIC, EU, OTHER. `competitorPrice` is > 0, per metric ton, in the quote currency. If either is sent with any reason other than PRICE or COMPETITOR, the request returns 400.
- "Close as lost" on an EXPIRED quote: `lostReason` defaults to NO_RESPONSE, and the rep can change it. The same competitor and note rules apply.
- Every follow-up appends one `QuoteActivity` of type `FOLLOW_UP`, plus one `STATUS_CHANGE` row if the status changed. Activities are append-only.
- On WON, LOST or EXPIRED, `nextFollowUpDate` is cleared.

**Revisions (v1.1)**
- "Revise quote" is allowed in `SENT` or `NEGOTIATING`, or in `EXPIRED` up to 30 days after `validUntil`.
- A revision creates a new `Quote` row with the same `quoteNo` and `revisionNo + 1`, with copied, editable lines. It goes straight to `SENT` with new dates. Payment terms and lead time are copied and can be edited.
- The previous revision becomes `SUPERSEDED`: read-only, out of every list and total, and visible in the revision history.

**Related quote (v1.1)**
- `relatedQuoteNo` (optional) on a new quote links a deal that comes back after its earlier quote expired or was lost. This is the path once the 30-day revise window has passed.
- It must be an existing `quoteNo` for the **same customer**; otherwise the request returns 400. It is informational only: no status of either quote changes. The quote detail shows a link in both directions.

**Quote number**
- Format `Q-{YYYY}-{5-digit sequence}`, assigned on creation (DRAFT), from a DB sequence per year. A revision is displayed as `Q-2026-00042 / R2`.

**Lists**
- "My follow-ups" (rep):
  - *Due:* own `SENT`/`NEGOTIATING` quotes with `nextFollowUpDate ≤ today`, sorted by `nextFollowUpDate` ascending, then `quoteTotal` descending. Each row shows the days overdue, the days left until `validUntil`, and the "Freight expired" badge if it applies.
  - *Recently expired:* own `EXPIRED` quotes with `validUntil` in the last 7 days. Actions: "Close as lost", "Duplicate", and "Revise" (v1.1).
- "My open quotes" (rep): own `DRAFT`/`SENT`/`NEGOTIATING` quotes, filterable by status and sorted by `validUntil` ascending. Each row shows `totalTons` (or "incomplete"), `containerEstimate` and the "Freight included" badge.
- "Team quotes" (manager):
  - **v1:** all non-superseded quotes of all users, with filters for rep (from `GET /api/users/options?includeInactive=true`) and status. Sorted by `validUntil` ascending, DRAFTs last. The row shows the same fields as "My open quotes", plus the owner name. No summary.
  - **v1.1:** adds filters for customer country and `sentAt` range.
- "Summary" (manager, v1.1), for a `sentAt` range:
  - Per rep: quote count per status, quoted tons (`totalTons`), won tons (`wonTotalTons`), and won value (`wonTotal`) per currency.
  - Win rate by count: WON / (WON + LOST + EXPIRED), with EXPIRED counted as a loss.
  - Lost reasons with counts, and competitor origins with counts.
  - Tons that include incomplete quotes are marked "≥".

**Permissions**
- Rep:
  - Creates quotes and customers.
  - Reads and updates own quotes only; another rep's quote returns 404.
  - Duplicates own quotes.
  - Searches, reads, edits and quotes own customers only.
- Manager:
  - Reads and duplicates all quotes.
  - Sees "Team quotes" (v1, minimal).
  - Reassigns all open quotes when deactivating a user (v1), or a single quote's `ownerId` (v1.1). Both write a `REASSIGN` activity per quote.
  - Reopens WON/LOST quotes (v1.1).
  - Changes settings.

**Validations on DRAFT → SENT (400 if any fails)**
- At least 1 line, with every line within the limits table.
- Every line has a `productCategory`, plus either a `specification` or at least one structured spec field.
- `currency`, `incoterm` and `namedPlace` are present.
- The payment terms rules and lead time rules are met.
- The validity rules are met.
- The currency is not `TRY` when the customer's `countryCode` is not `TR`.

Data fields:

`Customer`
| Field | Type | Required |
|---|---|---|
| id | UUID | yes |
| name | varchar(200) | yes |
| normalizedName | varchar(200) | computed; unique with countryCode |
| countryCode | char(2), ISO-3166 alpha-2 | yes |
| contactName | varchar(120) | no |
| contactEmail | varchar(200) | no |
| contactPhone | varchar(40) | no |
| ownerId | UUID (user) | yes (the owning rep; set to the creator, changed only by a manager reassign) |
| createdAt | timestamptz | yes |

`Quote`
| Field | Type | Required |
|---|---|---|
| id | UUID | yes |
| quoteNo | varchar(20) | yes (generated) |
| revisionNo | int | yes (default 1) |
| relatedQuoteNo | varchar(20) | no (v1.1) |
| customerId | UUID | yes |
| ownerId | UUID (user) | yes |
| status | enum DRAFT, SENT, NEGOTIATING, WON, LOST, EXPIRED, SUPERSEDED | yes |
| currency | enum USD, EUR, TRY | yes |
| incoterm | enum EXW, FCA, FOB, CFR, CIF, CPT, CIP, DAP, DPU, DDP | yes |
| namedPlace | varchar(100) | yes |
| freightIncluded | boolean | computed |
| freightValidUntil | date | no (freight terms only) |
| advancePercent | smallint 0–100 | on SENT |
| balanceMethod | enum CAD_DP, DA, LC_AT_SIGHT, LC_DEFERRED, OPEN_ACCOUNT_INSURED | on SENT if advancePercent < 100 |
| paymentNote | varchar(300) | no |
| leadTimeWeeksMin | smallint 1–52 | on SENT |
| leadTimeWeeksMax | smallint 1–52 | on SENT |
| sentAt | date | when status ≠ DRAFT |
| validityDays | smallint 1–30 | when status ≠ DRAFT |
| validUntil | date | when status ≠ DRAFT |
| nextFollowUpDate | date | when SENT/NEGOTIATING |
| totalTons | numeric(12,3) | computed |
| tonsIncomplete | boolean | computed |
| containerEstimate | numeric(6,1) | computed |
| quoteTotal | numeric(16,2) | computed |
| wonTotalTons | numeric(12,3) | computed when WON |
| wonTonsIncomplete | boolean | computed when WON |
| wonTotal | numeric(16,2) | computed when WON |
| lostReason | enum PRICE, LEAD_TIME, COMPETITOR, SPEC_NOT_AVAILABLE, PAYMENT_TERMS, MOQ_QUANTITY, PROJECT_CANCELLED, FREIGHT_LOGISTICS, COMPLIANCE, TRADE_MEASURE, NO_RESPONSE, OTHER | when LOST |
| lostNote | varchar(500) | when lostReason = OTHER |
| competitorOrigin | enum CN, IN, EG, TR_DOMESTIC, EU, OTHER | no (PRICE/COMPETITOR only) |
| competitorPrice | numeric(12,2), per ton | no (PRICE/COMPETITOR only) |
| orderReference | varchar(50) | no |
| note | text | no |
| createdAt / updatedAt | timestamptz | yes |
| version | int (optimistic lock) | yes |

Constraint: unique (`quoteNo`, `revisionNo`).

`QuoteLine`
| Field | Type | Required |
|---|---|---|
| id | UUID | yes |
| quoteId | UUID | yes |
| lineNo | int | yes |
| productCategory | enum GALVANIZED_WIRE, BLACK_ANNEALED_WIRE, WELDED_MESH_PANEL, WELDED_FENCE_ROLL, OTHER | yes |
| coating | enum NONE, GALVANIZED, PVC | no |
| diameterMm | numeric(5,2) | no |
| zincGsm | int | no |
| aperture | varchar(30) | no |
| panelOrRollSize | varchar(50) | no |
| specification | varchar(300) | required if no structured spec field is set |
| unit | enum TON, KG, ROLL, PIECE, M2 | yes |
| quantity | numeric(14,3) | yes |
| unitPrice | numeric(14,2) | yes |
| unitWeightKg | numeric(10,3) | no (used for ROLL/PIECE/M2) |
| estimatedTons | numeric(12,3) | computed (null if unknown) |
| tonsUnknown | boolean | computed |
| lineTotal | numeric(16,2) | computed |
| wonQuantity | numeric(14,3) | when WON |
| wonTons | numeric(12,3) | computed when WON (null if unknown) |
| wonValue | numeric(16,2) | computed when WON |

`QuoteActivity`
| Field | Type | Required |
|---|---|---|
| id | UUID | yes |
| quoteId | UUID | yes |
| userId | UUID (null for system) | no |
| type | enum STATUS_CHANGE, FOLLOW_UP, REVISION, REASSIGN, SYSTEM | yes |
| channel | enum EMAIL, PHONE, WHATSAPP, VISIT, OTHER | when FOLLOW_UP |
| outcome | enum NO_RESPONSE, CUSTOMER_CONSIDERING, COUNTER_OFFER, QUESTIONS, ACCEPTED, REJECTED | when FOLLOW_UP |
| fromStatus / toStatus | enum | when STATUS_CHANGE |
| note | varchar(1000) | no (required for a manager reopen) |
| createdAt | timestamptz | yes |

`QuoteActivityLinePrice` (target prices from a COUNTER_OFFER)
| Field | Type | Required |
|---|---|---|
| id | UUID | yes |
| activityId | UUID | yes |
| quoteLineId | UUID | yes |
| targetPrice | numeric(14,2), in the line's unit and the quote currency | yes |

`Setting` (key/value; the table is created by the auth migration and this feature adds its keys; may be cached in Redis as reference data)
| Key | Type | Initial value |
|---|---|---|
| quote.defaultValidityDays | int (1–30) | 7 |
| quote.followUpBusinessDays | int (1–10) | 3 |
| quote.tonsPerContainer | decimal (> 0) | 25 |
| quote.defaultPlace.EXW | varchar(100) | Fabrika |
| quote.defaultPlace.FOB | varchar(100) | Izmir |

Acceptance criteria:

v1
- [ ] A rep can search for a customer, quick-create one if there is no match, add 1 line, fill in payment terms and lead time, and mark the quote SENT in under 2 minutes on mobile.
- [ ] On SENT with default settings: `validUntil = sentAt + 7` and `nextFollowUpDate = sentAt + 3 business days`, so a quote sent on Friday gets a follow-up on Wednesday.
- [ ] Entering `validUntil = sentAt + 10` stores `validityDays = 10`. Entering `sentAt + 31` returns 400.
- [ ] If `sentAt` is backdated 6 days, `nextFollowUpDate` is set to today.
- [ ] A future `sentAt`, or one more than 7 days back, returns 400.
- [ ] A rep-entered `nextFollowUpDate` before today or after `validUntil` returns 400.
- [ ] A TON line of 24.5 gives `estimatedTons` 24.5. A KG line of 5,000 gives 5.000. A ROLL line of 400 with `unitWeightKg` 25 gives 10.000.
- [ ] A ROLL line without `unitWeightKg` gives `estimatedTons` null and `tonsUnknown = true`. The quote shows `tonsIncomplete = true`, and `totalTons` counts only the known lines.
- [ ] `containerEstimate` for 60 known tons is 2.4.
- [ ] Line and quote totals are computed on the backend. Totals sent by the client are ignored.
- [ ] Prices above the per-unit limit (e.g. KG at 150 USD, or TON at 150,000 USD) return 400. A TRY TON price of 40,000 is accepted.
- [ ] A ROLL quantity with decimals returns 400.
- [ ] A line with neither a `specification` nor any structured spec field cannot be SENT (400).
- [ ] A quote without `namedPlace` cannot be SENT, whatever the Incoterm (400). New EXW and FOB quotes come pre-filled with "Fabrika" and "Izmir".
- [ ] CFR and CIF are accepted. `freightValidUntil` on EXW, FCA or FOB returns 400. A CIF quote shows "Freight included", and "Freight expired" once `freightValidUntil < today`.
- [ ] SENT without `advancePercent`, or with `advancePercent` 30 and no `balanceMethod`, returns 400. With `advancePercent` 100, a `balanceMethod` returns 400 and leaving it empty is accepted.
- [ ] SENT without lead time, or with `leadTimeWeeksMin` > `leadTimeWeeksMax`, returns 400.
- [ ] A customer outside TR with currency TRY returns 400.
- [ ] Quick-creating "Acme GmbH" in DE when "ACME" exists in DE returns 409 `DUPLICATE_CUSTOMER` with the existing id. The same applies to "Demir A.Ş." vs "demir as" in TR. "Acme" in FR is accepted.
- [ ] Picking a customer with an earlier quote pre-fills currency, Incoterm, namedPlace and payment terms from the latest one.
- [ ] "Duplicate quote" on a LOST quote creates a new DRAFT with a new `quoteNo`, the same lines and terms, empty dates, and the current user as owner.
- [ ] "My follow-ups / Due" shows only the rep's own SENT/NEGOTIATING quotes that are due or overdue, with the most overdue first.
- [ ] A COUNTER_OFFER follow-up moves SENT to NEGOTIATING, requires `nextFollowUpDate`, and stores optional target prices per line.
- [ ] An ACCEPTED follow-up with no `wonQuantity` gives a full win: `wonTotal = quoteTotal`. Sending `wonQuantity` 0 on one of two lines gives a partial win, with `wonTotal` = the value of the other line only. All lines at 0 returns 400. A `wonQuantity` above `quantity` returns 400.
- [ ] REJECTED without `lostReason` returns 400. REJECTED with PRICE, CN and a `competitorPrice` is stored. A `competitorOrigin` with reason LEAD_TIME returns 400.
- [ ] "Close as lost" on an EXPIRED quote with no reason stores `lostReason = NO_RESPONSE`.
- [ ] A follow-up on a WON, LOST or EXPIRED quote returns 409 `INVALID_STATUS_TRANSITION`.
- [ ] The daily job moves SENT/NEGOTIATING quotes with `validUntil < today` to EXPIRED and writes a SYSTEM activity. A second run changes nothing.
- [ ] A rep requesting another rep's quote gets 404.
- [ ] A manager sees all reps' non-superseded quotes in "Team quotes" and can filter by rep and status. A rep calling the Team quotes endpoint gets 403.
- [ ] Deactivating a user with a reassign target moves their DRAFT/SENT/NEGOTIATING quotes and writes one REASSIGN activity per quote (contract in `auth-and-roles.md`).
- [ ] Two quotes created at the same moment get different `quoteNo` values.

v1.1
- [ ] Revising Q-2026-00042 R1 creates R2 in SENT with the same `quoteNo`. R1 becomes SUPERSEDED and leaves all lists.
- [ ] An EXPIRED quote can be revised up to 30 days after `validUntil`. After that, the request returns 409.
- [ ] A new quote with `relatedQuoteNo` pointing to an expired quote of the same customer is accepted, and both quotes show the link. A quote number belonging to another customer returns 400.
- [ ] "Team quotes" can also be filtered by customer country and `sentAt` range. A manager can reassign a single quote, which writes a REASSIGN activity.
- [ ] A manager can reopen a LOST quote only with a note. A rep gets 403.
- [ ] The summary shows, per rep, the count per status, quoted tons, won tons and won value per currency (a partial win counts only its won part), the win rate (EXPIRED counted as a loss), lost reasons and competitor origins. Incomplete tons are marked "≥".

Impact: High | Effort: v1 M (was S; it grew with units and tons conversion, payment terms, duplicate quote, customer name normalization, and now the minimal Team quotes list and bulk reassign, each small), v1.1 S, M in total. If v1 must be S, the first things to defer are the structured spec fields and the competitor fields, since both are optional.

Optional enhancements (v2+):
- A push notification at 08:30 with today's follow-up count, plus warnings 1 day before `validUntil` or `freightValidUntil`.
- "Similar customers" warning (fuzzy name match) on quick-create.
- A quote PDF generated from the record (letterhead, bank details, validity text, "excl. KDV" for TRY).
- A price-per-ton helper (wire rod + zinc + conversion + packing + freight), with a stale-price warning.
- On the line form, the last 3 prices and target prices for this customer and product category.
- Converting a WON quote (won quantities) into an order for production and shipment tracking.
- EUR/USD conversion in the summary using the daily rate (cached in Redis).
- A Turkish public holiday calendar for business-day counting.
- Container type (20'/40') and a better estimate based on product density.
- Distributor price lists (out of scope for this feature).

Assumptions (open items to verify with the company):
- **Product categories:** GALVANIZED_WIRE, BLACK_ANNEALED_WIRE, WELDED_MESH_PANEL, WELDED_FENCE_ROLL, OTHER, with coating NONE, GALVANIZED or PVC. This must be checked against the actual the company product list.
- **Units:** whether TON, KG, ROLL, PIECE and M2 cover how customers order. Whether rolls and panels have known unit weights that reps can enter.
- **Price limits:** the per-unit price and quantity limits are sanity guesses and need confirming. Whether `competitorPrice` is usually known per ton.
- **Places:** whether the defaults "Fabrika" (EXW) and "Izmir" (FOB) are right, and whether other loading ports are used (e.g. other Aegean ports).
- **Container load:** about 25 t per container is a rough average; real loads depend on the product.
- **Payment terms:** typical structures are an advance % plus a balance by CAD, DA, LC or insured open account. Whether a 100% advance is common.
- **Currency:** export quotes are priced in USD or EUR. TRY is used for domestic sales only, always excluding KDV. Whether GBP or other currencies are needed.
- **Domestic sale with export registration (ihraç kaydıyla satış):** a domestic buyer (TR) who exports the goods. Is it quoted in TRY or in foreign currency, is it KDV-exempt, and does it need its own flag on the quote? Not modeled yet.
- **Validity:** about 7 days is typical because of wire rod and zinc volatility. It is a setting, and the real practice is unknown.
- **Customers coming back:** customers often return after validity ends. The fix is a re-quote (a revision, or `relatedQuoteNo` after 30 days), not extending the old price.
- **Current tracking:** reps track quotes today in Excel, email or WhatsApp. Not confirmed.
- **ERP:** there is no ERP integration in the MVP, and the ERP order number is typed in manually.
- **Team:** reps + one or more sales managers, with no regional hierarchy. Each customer belongs to one rep (decided 2026-11-09).
- **Authentication:** specified in `docs/features/auth-and-roles.md` and built before this feature.
- **Sending:** the app sends nothing to customers.

Implementation notes (backend v1, built 2026-11-09; mobile not built yet):
- Backend tests: 206 passing (unit + Testcontainers integration). Acceptance checkboxes stay open until the mobile side is built and the full flow is checked end to end.
- Pulled forward from v1.1 by the user: manager reassigns a single quote (`POST /api/quotes/{id}/reassign`, REASSIGN activity, active target only).
- Writes (send, edit, delete, log follow-up) are owner-only, also for managers (403). Managers can read, duplicate and reassign.
- Only DRAFT quotes are editable. A send whose `validUntil` would already be past returns 400.
- Expiry job writes two activity rows per quote (STATUS_CHANGE and SYSTEM "Auto-expired").
- Quote numbers come from a per-year counter table, not a DB sequence. Year is the Istanbul year.
- Pre-fill returns place defaults separately; the backend never auto-fills `namedPlace`.
- Not built: customer rename/edit, `relatedQuoteNo`, revisions, summary, reopen, country/sentAt filters on Team quotes.
