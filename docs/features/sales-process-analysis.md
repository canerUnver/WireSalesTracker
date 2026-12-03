# Sales Process Analysis: Problems, Reports, Roadmap

Status: **analysis / menu**, not a spec. Pick items from here and run `/spec` on each one. Written 2026-11-10.

Builds on: `reporting-overview.md` (R1–R17, D1–D12, data gaps, open questions), `quote-follow-up-tracker.md` (v1 backend built), `reporting-mvp.md` (R1, R3, R4, R5 built; R2 built), `open-items.md`. Nothing in those files is repeated here; only changes and additions.

Context assumed: the plant sells galvanized and black annealed wire, welded mesh panels and welded fence rolls; domestic sales in TRY (excl. KDV) and export in EUR/USD to the EU, Latin America, MENA and others. One manager and several reps; each customer belongs to one rep. The backend holds customers, quotes, lines, activities and users; the **mobile app is not finished yet** (mock data branch only), and there is **no ERP link**.

Legend:
- **Impact** H/M/L = time or money saved for reps and the company. **Effort** S (≈1–2 days), M (≈3–5 days), L (> 1 week or needs new data or integration).
- **Status:** **Built** = solved by what exists; **Partly** = some of it exists; **Planned** = already in a spec (v1.1/v2) but not built; **No** = new.
- Money sizes are rough illustrations with stated inputs, not company facts. Industry facts not verified are marked **(A)** and collected in section A.20.

---

## Part A. Sales-process problems

### A.1 Market and lead generation

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P1 | Business cards and stand conversations from trade fairs and trips sit in a pocket or a phone gallery; many are never contacted. Root cause: no place to record a lead before there is a quote. | Fair cost (stand, travel) is wasted; a typical fair produces dozens of contacts and most go cold within 2 weeks. | How many fairs per year; how many contacts per fair; how they are logged today. | **Quick lead capture**: name, country, contact, photo of card, product interest, `source = FAIR` + event name, owner; follow-up date like quotes; "convert to customer". Data: new `lead` table (or customer with status PROSPECT). | H | S | No |
| P2 | Nobody knows which channel brings won tons (fair, website, agent, B2B platform, referral, repeat, cold outreach). Root cause: no `source` field. | Marketing and fair budget is set by gut feel. | Which channels exist; whether B2B platforms are used. | `source` enum on customer (first source) and quote (this inquiry), `sourceDetail` (event name, agent). Feeds R19. | M | S | No (listed as data gap) |
| P3 | Deals brought by agents or intermediaries: commission rate, who brought the customer and what is owed are in emails; disputes and surprises at payment. | Commission is often a few % of the sale; an unrecorded agent claim eats margin or the agent relationship. | Are agents used, in which countries, commission basis (% of invoice, per ton, on collection). | `agent` master (name, country, commission %, basis); `agentId` on customer/quote; commission due when collected (R36). | M | S–M | No |
| P4 | Travel, fair and rep time are spread across many countries without knowing where we win and at what price per ton. | Effort goes to markets where we are structurally uncompetitive (freight, duties, Asian competition). | Which markets management considers core. | Country scorecard report (R9 extended + R22): quotes, win rate, price per ton, lost reasons per country. Data exists. | M | S | Partly (R3 country breakdown built) |

### A.2 Inquiry intake

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P5 | Buyers send the same RFQ to several mills; the first credible price often wins. The time from inquiry to quote is unknown because a quote is recorded only when sent. | Slow quotes lose deals silently (they look like "no response"). If 10% of losses are slowness on 300 t/month quoted, that is ~30 t/month. | Typical response time today; who prepares prices (rep or manager). | `inquiryReceivedAt` (date) on the quote (required on DRAFT create, default today, may be backdated 14 days); "time to quote" = `sentAt - inquiryReceivedAt` in business days; DRAFT age alert. Feeds R18. | H | S | No |
| P6 | Inquiries arrive at info@, via the website form or phone and are forwarded by hand; some wait days, some reach two reps. Root cause: no country → rep routing and no inquiry owner. | Slow first reply; two reps quoting one buyer at different prices. | Who reads the general inbox; is there a country split. | `territory` table (country → default rep); manager/assistant creates an inquiry and it is assigned automatically; same duplicate-customer rule as today. | M | S | No |
| P7 | Inquiries we do not quote (spec not produced, quantity too small, price impossible, sanctioned country) leave no trace. | Lost demand is invisible: we cannot see that e.g. 2.0 mm PVC-coated wire is asked for every month. | How often inquiries are declined. | Status `NOT_QUOTED` from DRAFT with `notQuotedReason` (SPEC_NOT_PRODUCED, QTY_TOO_SMALL, PRICE_NOT_COMPETITIVE, CAPACITY, CUSTOMER_RISK, OTHER) + tons asked. Feeds R18. | M | S | No |
| P8 | Unknown buyers: fake companies, payment fraud (e-mails announcing "changed bank details"), buyers in sanctioned countries or routing to them. | One fraud case can cost a full container (tens of thousands EUR/USD). | Has the company had fraud or sanctions questions from banks? | Customer **risk checklist** on first order: website/registry checked, sanctions screening done (manual tick + date + who), `bankDetailsVerifiedBy` for the customer's paying bank. Block order confirmation (P26) until done. | M | S | No |

### A.3 Technical specification

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P9 | Inquiries say "galvanized wire 2.5 mm" without zinc class, tensile range, standard, coil weight or packing; the rep quotes with assumptions and the gap appears at production or as a claim. | Wrong price (zinc coating weight drives cost strongly **(A)**), re-quotes, quality claims. | Which fields production needs to price and produce. | Structured spec per category: add `standard` (e.g. EN 10244-2, ASTM A641 **(A)**), `tensileMinMpa`/`tensileMaxMpa`, `coilWeightKg`, `packingType`, `wireDiameterTolerance`; "spec complete" check per category before SENT (warning, not block). | H | S–M | Partly (diameter, zinc g/m², aperture, size built) |
| P10 | Non-standard requests (special diameter, heavy zinc, PVC colour, special mesh size) need a feasibility answer from production/quality; the rep phones and waits, and the answer is lost. | Days of delay on exactly the inquiries with better margins. | Who answers feasibility; how long it takes. | **Feasibility request** on a quote line: question, assignee (production/quality user, new role or simply a named user), answer, answered date; overdue list. Needs a non-sales user type. | M | M | No |
| P11 | Repeat customers order the same items; reps retype descriptions and weights every time. | Minutes per quote and typing errors in unit weights (tons and price per ton wrong). | How many repeat items per customer. | "Customer items": pick lines from the customer's last won quotes (Duplicate exists; add line picker). | M | S | Partly (Duplicate quote built) |

### A.4 Costing and pricing

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P12 | Wire rod and zinc prices move week to week; reps reuse last month's price or a price from an old email. | Margin erosion: a USD 20/t stale price on 1,000 t/month is USD 20,000/month (illustration). | How often base prices change; who decides. | **Price list** per category × diameter band × coating × currency (base price per ton, `validFrom`, set by manager). Quote line shows list price per ton and "% vs list"; warning when the list changed after the quote was drafted. | H | M | No (v2 "price helper" idea) |
| P13 | Reps have no floor price, so every non-trivial quote needs a call to the manager. | Manager bottleneck; quotes wait when the manager travels (fairs). | How many quotes per week need the manager. | `floorPricePerTon` next to the list price; below floor → approval required (P14). Reps quote above floor without asking. | H | S (after P12) | No |
| P14 | Discount approvals happen by phone or WhatsApp; no record of who approved what and why. | Disputes later; no learning on which discounts win. | Current approval habit. | **Price approval**: on a line below floor, rep sends request (requested price, reason, competitor info); manager approves/rejects in the app; SENT blocked until approved; audit in activities. | H | M | No |
| P15 | CFR/CIF/DAP quotes need a freight rate from forwarders or export ops; rates expire; the rep waits or guesses. | Slow quotes (P5) or freight loss (P37). Lane freight is roughly EUR 40–120/t **(A, D5)**. | Who gets freight rates; how often they change. | **Freight rate table**: lane (port/place → destination), container/truck type, rate, currency, `validUntil`, source forwarder, entered by export ops. Quote picks the rate, sets `freightValidUntil` and stores `freightPerTon` per quote. | H | M | Partly (`freightValidUntil` + badge built) |
| P16 | Mesh and fence are sold per panel, roll or m², but cost and competitor prices are per ton; a wrong unit weight distorts everything. | Underpricing heavy panels; nonsense price per ton in reports. | Do product unit weights come from a product sheet? | Show **price per ton on every line** (`unitPrice / unitWeightKg × 1000`); weight library per standard item (P11); warn when price per ton is outside the category's band. | M | S | Partly (unit weights, tons built) |
| P17 | Costs are largely USD-linked (rod) while many quotes are EUR or TRY; FX moves between quote, order and payment. | FX loss on long lead time + deferred payment deals. | Which currency is the internal cost basis; who hedges. | Daily FX table (source TBC), rate stored at `sentAt` and at confirmation; equivalent shown in the reporting currency. | M | M | No (data gap) |
| P18 | Two reps quote different prices to similar buyers in the same country; reps don't see what this customer paid or countered last time. | Distributors compare prices; credibility and margin lost. | Is consistency a known complaint? | **Last prices panel** on the line form: last 3 quoted, won and target prices for this customer × category, plus the country median of the last 90 days (price per ton, same currency and Incoterm group). | M | S | Planned (v2 idea) |

### A.5 Quoting

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P19 | The quote and the proforma invoice are typed in Excel/Word, then the same quote is typed again into the app. | Double entry is the biggest adoption risk for this app; typing errors in totals and terms. | Current quote template; who issues PIs. | **Quote PDF and PI PDF** from the record (letterhead, bank details, validity, terms, "excl. KDV" for TRY); share via the phone's share sheet (email/WhatsApp). | H | M | Planned (v2) |
| P20 | Standard terms are left out (quantity tolerance ±%, packing, price adjustment clause, validity, claim period); disputes later. | Claims and payment disputes (P46). | Company's standard terms. | Standard terms block per market/Incoterm in the PDF (manager-maintained text), with per-quote override note. | M | S (with P19) | No |

### A.6 Follow-up

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P21 | Reps forget follow-ups. | Quotes expire without contact. | — | Built: "My follow-ups", R5. Missing: 08:30 push and the mobile screens. | H | S (push) | Built (backend), push Planned |
| P22 | Quotes expire silently; customers accept old prices weeks later. | Margin loss on stale prices. | — | Built: auto-expiry. Revisions and `relatedQuoteNo` are v1.1. | H | S | Built / Planned |
| P23 | Negotiation history lives in personal WhatsApp and mailboxes; it leaves with the rep. | Handover after a rep leaves is weak (reassign moves quotes, not context). | Personal or company phones (open item). | Attach files/screenshots to activities; "forward to app" email address later. Activity notes exist. | M | M | Partly |

### A.7 Negotiation and revisions

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P24 | Prices are negotiated down without a new revision; the win is recorded at the first quoted price. | R1/R3 won value overstated; R11 impossible. | — | Revisions (v1.1) + editable **final agreed price** per line on ACCEPTED. | H | S | Planned |
| P25 | Reps trade price against payment and lead time without knowing the cost (e.g. 120-day deferred L/C or D/A with no interest added). | Hidden financing cost: 120 days at 8%/year on EUR 600/t ≈ EUR 16/t (illustration). | Company's cost of money; discounting practice. | **Payment-term cost helper**: `financingDays × annualRate / 365 × price` shown per ton on the quote; rate is a setting. | M | S | No |

### A.8 Order confirmation

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P26 | "Won" is a verbal yes; the advance or L/C never comes, or comes late, while production has planned the tonnage (D3). | Phantom backlog; real orders pushed back; reported sales overstated. | How often wins are cancelled before advance/LC. | **Order confirmation** on WON quotes: `piNo`, `piDate`, `advanceReceivedAt` / `lcReceivedAt`, `confirmedAt` (first of those that satisfies the payment terms), `CANCELLED_BEFORE_CONFIRMATION` with reason; alert at won + N days without confirmation. Feeds R23. | H | S–M | No |
| P27 | L/C terms (latest shipment date, expiry, presentation period, partial shipment, tolerance, documents) are checked late; discrepancies cost fees and delay payment, or shipment misses the L/C date. | Discrepancy fees and weeks of payment delay; at worst an unpaid shipment. | Share of L/C business; who checks L/Cs (finance, export ops). | **L/C record** on the order: number, issuing bank, amount, tolerance %, `latestShipmentDate`, `expiryDate`, `presentationDays`, partial/transhipment allowed, required documents checklist, `checkedBy`; alerts 14 and 7 days before latest shipment. Feeds R26. | H | M | No |
| P28 | Handover from sales to production and export ops is an email or WhatsApp; packing, marking, labels, documents and inspection needs get lost. | Re-packing, wrong labels, document amendments, claims. | What production/export ops receive today. | **Order sheet** generated from the confirmed quote: lines, won quantities, spec, packing/marking, consignee/notify (P51), documents and certificates (P32), inspection, loading window. One PDF/screen, versioned. | H | M | No |

### A.9 Production planning, capacity and lead time

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P29 | Reps promise lead times without seeing how full each line is (galvanizing, mesh welding, fence). | Missed promises → claims, lost repeat business; or too-long promises → lost deals (LEAD_TIME reason). | Does planning publish a weekly load? | **Capacity view**: weekly capacity per production group (entered by planning) vs confirmed tons per promised week (from P26); "earliest realistic week" shown on the quote form. | H | M–L | No |
| P30 | Customers ask "where is my order?"; the rep calls production, then export ops. | Rep time (several calls per order) and customer frustration. | Who knows the status today (ERP?). | **Order status**: CONFIRMED → IN_PRODUCTION → READY → LOADED → SHIPPED → DELIVERED, updated by planning/export ops (or ERP export later), visible to the rep. | H | M | No |
| P31 | Delays are not told to the rep until the customer complains. | Customer trust; demurrage or L/C expiry (P27). | — | `plannedReadyWeek` + "delay" flag with new week and reason; notify the rep. Feeds R25. | M | S (after P30) | No |

### A.10 Quality and certificates

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P32 | Required certificates (mill test certificate e.g. EN 10204 3.1 **(A)**, third-party inspection, product conformity) or inspection are discovered at loading. | Shipment holds, re-testing cost, L/C discrepancies. | Which certificates customers ask for, per market. | `requiredDocuments` checklist on the order (from a per-customer default set), status per document. | M | S | No |
| P33 | Reps repeatedly ask quality/marketing for company certificates (ISO, product approvals), catalogues and test reports. | Small but daily friction; expired certificates sent by mistake. | Which documents are shared most. | **Document library**: file, type, product category, `validUntil`, share from the app; expired ones hidden. | M | S | No |

### A.11 Packing and loading

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P34 | Mixed orders of coils, panels and rolls are quoted without a load check; containers go half-full or exceed road weight limits (D6). | Freight per ton far higher than quoted on CFR/CIF deals. | Load factors per category and container/truck type. | **Load estimate per category** (tons per 20'/40'/truck, entered by export ops) replacing the single 25 t setting; "≈ loads" and fill % shown on the quote; warning under e.g. 80% fill on freight-included quotes. | M | S–M | Partly (single container setting) |
| P35 | Customers ask for loading photos and container/seal numbers; reps collect them from the warehouse by WhatsApp. | Rep time; missing proof in claims. | — | Photos and container/seal numbers attached to the shipment (P36), visible and shareable by the rep. | L | S | No |

### A.12 Logistics and freight

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P36 | Booking, vessel, ETD/ETA, B/L number and changes (rolled bookings) are known only by export ops or the forwarder. | Rep cannot answer the customer; L/C dates missed; demurrage/detention disputes. | Who books freight; which forwarders. | **Shipment record** per order: booking no, carrier/forwarder, vessel, ETD, ETA, containers, B/L no and date, free days at destination; status changes visible to the rep. | M | M | No |
| P37 | Freight actually paid on CFR/CIF/DAP orders is never compared with freight assumed in the price. | A EUR 15/t under-estimate on 500 t/month ≈ EUR 7,500/month (illustration). | Share of freight-included sales. | Store `freightPerTonQuoted` (P15) and `freightPerTonActual` (export ops) per shipment → R34. | M | S (after P15, P36) | No |

### A.13 Export documents and compliance

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P38 | EU importers ask for CBAM embedded-emissions data for wire and mesh; sales cannot answer quickly or consistently **(A)**. | EU buyers move to suppliers who deliver the data; CBAM cost uncertainty becomes a price argument (COMPLIANCE loss reason exists). | What data the company already produces per installation; who owns it. | **CBAM data pack**: per product category the CN code **(A)**, installation, specific embedded emissions (direct/indirect) per period, provided by the environment/quality team; flag "needs CBAM data" on EU customers; per-shipment data request with status. Feeds R35. | H (EU) | M | No |
| P39 | EU steel safeguard / successor quota regime: if a quota is exhausted, out-of-quota duty applies; buyers cancel, delay or demand a discount. The current regime and its categories are not visible to reps **(A, D11)**. | Lost or renegotiated EU orders, typically late in a quota period. | Which regime applies in 2026–27 and which categories cover our products. | **Quota watch**: per quota category relevant to us, quota status entered manually (e.g. % used, date updated, source link); warning on EU quotes whose expected arrival falls late in the period. | H (EU) | S–M | Partly (TRADE_MEASURE reason) |
| P40 | Reps do not know destination rules: origin proof needed (e.g. EUR.1 vs certificate of origin **(A)**), anti-dumping duties on Turkish wire in some markets **(A)**, labelling, pre-shipment inspection, consular legalisation. | Delays, document fees, customs problems at destination. | Export ops' current checklist. | **Country rules card** (per country: required documents, known trade measures, notes, last updated, maintained by export ops), shown on the quote and the order. | M | S | No |
| P41 | Domestic sales with export registration (ihraç kaydıyla satış) have KDV and export-deadline rules; not modelled **(A)**. | KDV liability if the buyer does not export in time. | Volume of such sales; rules finance applies. | `exportRegistered` flag on TR quotes/orders, `exportDeadline`, proof received date; overdue list for finance. | M | S | No (open item) |
| P42 | If raw material is imported under an inward processing authorisation (DİİB), export sales must close export commitments by a deadline **(A)**. | Duty and penalty risk; sales do not know which orders count. | Whether DİİB is used at all. | `dibNo` on export orders; commitment progress (tons exported vs committed, deadline). | L–M | S | No |

### A.14 Invoicing, collection and credit risk

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P43 | Reps negotiate new orders without seeing the customer's open and overdue balance. | Shipping more to slow payers; bad debt. | Where receivables live (ERP); can finance export a weekly CSV? | **Customer balance card**: open receivables, overdue (days, amount per currency), last payment date; imported from a finance CSV (weekly). Warning on the quote and at confirmation. | H | M | No |
| P44 | Open-account or D/A sales exceed the credit-insurance limit (Türk Eximbank or a private insurer **(A)**), or are made to a customer with no limit. | Uninsured exposure; a single default can wipe out a year's margin on that customer. | Insurer, limits per customer, who tracks them. | `creditLimit` (amount, currency, insurer, `validUntil`) per customer; exposure = open receivables + confirmed unshipped + open quotes on open account/D/A; block SENT/confirmation over limit unless manager approves. Feeds R28. | H | M | No (R17 idea) |
| P45 | Collection: CAD documents, D/A maturities and deferred L/C maturities are chased by finance asking reps ad hoc. | Days sales outstanding grows; reps chase late. | Who owns collection follow-up. | **Receivables due list per rep** with the same follow-up pattern as quotes (log contact, promised payment date); from the finance CSV. Feeds R27. | H | M | No |

### A.15 Claims and returns

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P46 | Quality and quantity claims (rust/white rust, coating weight, diameter, coil weight, damaged packing, short shipment) are handled by email; no status, no root cause statistics; settlements promised as "discount on next order" are forgotten. | Repeated claims on the same product/line; lost customers; forgotten credits damage trust. | Number of claims per year; who decides settlement. | **Claim register** linked to order/customer: type, product category, tons affected, claimed amount, evidence files, status (OPEN → INVESTIGATING → ACCEPTED/REJECTED → SETTLED), settlement type (credit note, replacement, discount on next order) and amount; a pending credit shows on the customer's next quote. Feeds R29. | M–H | M | No |

### A.16 After-sales and reorders

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P47 | Distributors reorder on a cycle; when a cycle is missed the rep notices months later and a competitor has taken the business (D10). | Losing one 2-container/month distributor ≈ 600 t/year (illustration). | Do key customers order on a rhythm? | **Reorder radar**: per customer median days between wins (≥ 3 wins), `expectedNextOrder = lastWon + median`; alert when passed by 20% with no open quote. Feeds R30. | H | S–M | Partly (R14 dormant idea) |
| P48 | A customer buys wire from us but mesh or fence elsewhere; nobody looks. | Missed volume from existing, already-trusted customers. | Product overlap per segment. | Cross-sell whitespace (R32): customer × category won tons in 12 months. | M | S | No |
| P49 | No check after delivery; problems surface only as claims or silence. | Late warning of churn. | — | Auto follow-up task at ETA + 14 days on SHIPPED orders (same follow-up pattern). | L–M | S (after P36) | No |

### A.17 Customer master data

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P50 | One contact per customer; buyers, finance and logistics contacts are in personal phones; the key contact leaves. | Lost access; slow collections and document handling. | — | Multiple contacts with role (PURCHASING, FINANCE, LOGISTICS, OWNER), phone/WhatsApp, email, language. | M | S | No |
| P51 | Legal name, address, tax/VAT number, consignee and notify party are re-asked per order; mistakes cause B/L and invoice amendments. | Amendment fees and payment delays (L/C). | — | Customer **legal and shipping profile** (legal name, address, VAT/tax no, default consignee/notify, default port of discharge), copied onto the order sheet. | M | S | No |
| P52 | No customer segment (distributor/wholesaler, fence installer, contractor, agriculture, manufacturer) and no group of related companies. | Segment analysis impossible; group exposure (P44) understated. | Segments the company uses. | `segment` enum and optional `groupId` on customer. | M | S | No (data gap) |
| P53 | Customer edit/rename is not built; near-duplicate names slip past the exact check. | Wrong history and ownership conflicts. | — | Customer edit (owner/manager) + fuzzy similar-name warning. | M | S | Planned (v2) |

### A.18 Team and territory

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P54 | No country → rep territory; new customers go to whoever answers first. | Internal conflicts, inconsistent prices (P18). | Is the split by country, language or product? | `territory` table (country → rep), default owner on create; manager overrides. Same as P6. | M | S | No |
| P55 | Rep on leave or at a fair: their follow-ups stall; an assistant cannot enter quotes for reps. | Expired quotes during holidays (August, Bayram, D7). | Deputy and assistant practice (open items). | Deputy with date range (read + write on the rep's quotes), `createdBy` vs `ownerId` for assistant entry. | M | M | No (open item) |
| P56 | No targets per rep; R1 cannot show attainment; bonuses are calculated in Excel. | Performance talks without a reference. | Do targets exist; tons or value; who sets them. | `sales_target` (rep, month, tons, value per currency). Feeds R20. | M | S | No (data gap) |
| P57 | Rep leaves: open quotes must move. | — | — | Built: bulk reassign on deactivation, single quote and customer reassign. | M | — | Built |

### A.19 Management visibility

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P58 | The Monday meeting is prepared in Excel; the manager will not open several report screens. | Reports are built but not used. | Phone vs desktop, Excel export (open question 1). | **Weekly digest** (Monday 08:30 push/email) + CSV export of every report list. R38. | H | S | No |
| P59 | No single total across EUR, USD and TRY. | Management cannot compare months or reps by value. | Reporting currency, FX source. | FX table (P17), conversion at stored rates in reports. | M | M | No (data gap) |
| P60 | Won ≠ shipped ≠ invoiced ≠ collected; management judges by ERP figures, sales by the app. | Two versions of the truth. | Which number counts for bonuses. | Order confirmation (P26) and order status (P30) first; ERP CSV import of invoices later. | H | M–L | No |
| P61 | Sales are judged on tons, not on contribution; a high-tons rep may be selling the lowest-margin products. | Wrong incentives. | Does management want margin in the app; who owns cost data. | Price vs list price (P12) as a margin proxy first; real contribution needs cost per category (R40). | M | L | No |
| P62 | Purchasing buys wire rod and zinc weeks ahead without a sales forecast **(A)**. | Rod shortage (missed orders) or excess stock (cash and price risk). | Rod purchasing lead time; who forecasts today. | **Forecast**: weighted pipeline (probability per status, setting) + confirmed backlog by expected month and category; optional rep commit per month. R33. | H | M | No |

### A.20 Assumptions to verify (industry facts not confirmed)

- Zinc coating weight, tensile class and standard are main price drivers for galvanized wire (P9).
- Standards named (EN 10244-2, ASTM A641, EN 10204 3.1) are typical, not confirmed for the company.
- Freight EUR 40–120/t per lane and load factors (10–25 t) come from the domain review D5/D6, not from company data.
- CBAM: wire (CN 7217) and mesh/fence (CN 7314) are in scope, and the definitive period started 1 Jan 2026 with EU importers needing actual emissions data. Thresholds and current obligations must be checked by the domain expert before any spec.
- EU safeguard: the regime that applied until mid-2026 and its replacement (quota size, out-of-quota duty, categories) must be checked before any spec (D11).
- Origin proof for steel to the EU (EUR.1 under the Turkey–ECSC agreement, not A.TR) needs confirmation by export ops.
- Ihraç kaydıyla satış deadlines and DİİB commitments: confirm with finance whether they apply.
- Credit insurance via Türk Eximbank or a private insurer: confirm.
- Rod purchasing lead time and whether a forecast is useful to purchasing.

---

## Part B. Reports

### B.1 Changes to existing reports R1–R17

| # | Status | Change |
|---|---|---|
| R1 Rep performance | Built (backend) | Add target attainment once R20 exists; add confirmed tons (R23) next to won tons; same month last year (D7). |
| R2 Open pipeline | Built (backend) | Add "drafts older than 2 business days since `inquiryReceivedAt`" (P5); add probability-weighted tons for R33. |
| R3 Won sales | Built (backend) | Add confirmed / cancelled flags (P26); final agreed price once revisions exist (P24). |
| R4 Missed sales | Built (backend) | Add `NOT_QUOTED` as a separate block, never mixed with missed quotes (P7). |
| R5 Follow-up discipline | Built (backend) | Add time to quote (R18) as a second discipline metric; later receivable follow-ups (R27). |
| R6 Lost reasons / competitors | Not built | Unchanged; apply D5 (same Incoterm group). Add CAPACITY_DECLINED next to R24 load. |
| R7 Funnel | Not built | Prepend inquiry → quoted step (R18), append won → confirmed → shipped (R23, R24). |
| R8 Cycle time | Not built | Add inquiry → sent and won → confirmed segments. |
| R9 Category / country | Not built | Add segment (P52) and source (R19) dimensions. |
| R10 Tonnage / containers | Not built | **Superseded by R24** once order confirmation and order status exist; keep only if R24 is far away. |
| R11 Price realisation | Not built | After revisions; add "vs list price" (R21). |
| R12 Data quality | Not built | Add checks: quotes without `inquiryReceivedAt` or `source`, customers without segment/legal profile, wins not confirmed after 30 days, orders without status update for 14 days. |
| R13 Reassignment history | Not built | Unchanged. |
| R14 Customer activity | Not built | **Extended by R30** (reorder radar); build R30 instead. |
| R15 Commercial terms mix | Not built | Add financing cost per ton (P25). |
| R16 Raw material spread | Not built | Needs the price list (P12) or a manual monthly index; unchanged. |
| R17 Payment / credit exposure | Not built | **Split into R27 (receivables) and R28 (credit limit)**; R17 keeps only the quote-side payment mix. |

### B.2 New reports (R18 onward)

Common rules from `reporting-overview.md` section 1 and D1–D12 apply (scope, Istanbul dates, per-currency money, "≥" tons, n shown, median for durations). "Data exists" = Yes / Partly / No (needs feature P…).

#### R18. Inquiry response time and not-quoted demand
- **Question:** How fast do we answer inquiries, and what demand do we decline?
- **Audience:** Rep (own), Manager.
- **Metrics:** `timeToQuote` = business days from `inquiryReceivedAt` to `sentAt`, median and share answered within 1 and 2 business days; open drafts by age; `NOT_QUOTED` count and tons by reason, category, country; win rate by time-to-quote bucket (0–1, 2–3, 4+ days).
- **Filters:** period (`inquiryReceivedAt`), rep, country, category, source. **Granularity:** week, month.
- **Data:** No (P5, P7). **Impact** H | **Effort** S (after P5/P7).

#### R19. Lead source and fair ROI
- **Question:** Which channels and events bring quotes and won tons?
- **Audience:** Manager, management.
- **Metrics:** per `source` / `sourceDetail`: new leads, leads converted to customers, quotes sent, won count, won tons, won value per currency, win rate; per fair: cost (manual entry) / won tons in 12 months after the event.
- **Filters:** period, source, event, country, rep. **Granularity:** quarter, year.
- **Data:** No (P1, P2). **Impact** M | **Effort** S.

#### R20. Target attainment
- **Question:** Is each rep on track for the month and year?
- **Audience:** Rep (own), Manager.
- **Metrics:** won (and, once P26 exists, confirmed) tons and value per currency vs target; attainment % = actual / target; YTD; run-rate = actual / elapsed business days × business days in the month.
- **Filters:** rep, period. **Granularity:** month, quarter, year.
- **Data:** No (P56). **Impact** M | **Effort** S.

#### R21. Price discipline (vs list and floor)
- **Question:** How far below list do we quote and win, who discounts most, and do discounts win?
- **Audience:** Manager.
- **Metrics (line level, price per ton, same currency and Incoterm group):** `discountPct = (listPricePerTon - unitPricePerTon) / listPricePerTon`; median and p80 per rep, category, country; lines below floor and their approval status; win rate of discounted vs non-discounted lines; quotes sent on a superseded list price.
- **Filters:** period (`sentAt`), rep, category, country, currency. **Granularity:** month.
- **Data:** No (P12–P14). **Impact** H | **Effort** S (after P12).

#### R22. Price map (consistency across reps and markets)
- **Question:** What price per ton are we quoting and winning per category and country, and how spread out is it?
- **Audience:** Manager, Rep (own lines + anonymised country median).
- **Metrics:** per category × country × currency × Incoterm group: median, min, max, interquartile range of quoted and won price per ton; n; flag where the range is above X% (setting, e.g. 8%).
- **Filters:** period, category, country, segment. **Granularity:** month, quarter.
- **Data:** Yes (lines with known tons). **Impact** M | **Effort** S.

#### R23. Won → confirmed conversion and cancellations
- **Question:** How many "wins" become real orders, how fast, and which are stuck?
- **Audience:** Rep, Manager, Finance.
- **Metrics:** won count/tons by `wonAt`; confirmed share; median days `wonAt → confirmedAt`; won-not-confirmed list with age; cancelled after win (count, tons, reason) per rep, country, payment method.
- **Filters:** period, rep, country, balance method. **Granularity:** week, month.
- **Data:** No (P26). **Impact** H | **Effort** S.

#### R24. Order book and shipment schedule vs capacity
- **Question:** What confirmed tonnage must be produced and shipped per week, and is it within capacity?
- **Audience:** Manager, Production, Export ops; Rep (own orders).
- **Metrics:** confirmed unshipped tons per promised week × production group; capacity per week; load % = booked / capacity; ≈ loads per category (D6); orders past promised week.
- **Filters:** category, country, Incoterm, status. **Granularity:** week (next 12), month.
- **Data:** No (P26, P29, P30). **Impact** H | **Effort** M.

#### R25. On-time shipment and lead-time accuracy
- **Question:** Do we ship when we promised?
- **Audience:** Manager, Production, Rep.
- **Metrics:** on-time % = orders with `shippedAt ≤ confirmedAt + leadTimeWeeksMax` (or promised week) / orders shipped in the period; median delay days; delay reasons; promised vs actual lead time per category.
- **Filters:** period (`shippedAt`), category, country, rep. **Granularity:** month, quarter.
- **Data:** No (P30, P31, P36). **Impact** M | **Effort** S (after P30).

#### R26. L/C and shipment deadline watch
- **Question:** Which orders risk missing an L/C date or have documents pending?
- **Audience:** Export ops, Finance, Rep (own).
- **Metrics:** orders with `latestShipmentDate` in the next 7/14 days and status before LOADED; L/Cs expiring; documents pending after shipment (B/L, CoO/EUR.1, certificates) with days since shipment; presentation deadline = B/L date + `presentationDays`.
- **Filters:** rep, bank, country. **Granularity:** snapshot.
- **Data:** No (P27, P32, P36). **Impact** H | **Effort** S (after P27).

#### R27. Receivables aging by rep and customer
- **Question:** Who owes us what, how late, and who is chasing it?
- **Audience:** Rep (own customers), Manager, Finance.
- **Metrics:** open receivables per currency in buckets not due, 1–30, 31–60, 61–90, 90+ days overdue; overdue per rep; promised-payment dates missed; collection follow-ups logged; DSO = receivables / (invoiced in last 90 days / 90) per currency.
- **Filters:** rep, customer, country, payment method. **Granularity:** snapshot (weekly import), month trend.
- **Data:** No (P43, P45: finance CSV). **Impact** H | **Effort** M.

#### R28. Credit limit utilisation
- **Question:** Which customers are near or over their insured limit?
- **Audience:** Manager, Finance; Rep (own).
- **Metrics:** exposure = open receivables + confirmed unshipped + open quotes on open account/D/A (per currency, or converted with P59); utilisation = exposure / limit; customers > 80% and > 100%; limits expiring in 30 days; open-account customers without a limit.
- **Filters:** rep, insurer, country. **Granularity:** snapshot.
- **Data:** No (P44). **Impact** H | **Effort** S (after P43/P44).

#### R29. Claims and quality
- **Question:** What do claims cost us, on which products, customers and causes?
- **Audience:** Manager, Quality, Production.
- **Metrics:** claims opened / closed; tons affected; claimed vs settled amount per currency; claim rate = tons affected / tons shipped × 1,000 (per 1,000 t); median days to settle; by type, category, customer, country; pending "discount on next order" credits.
- **Filters:** period (opened), category, type, status. **Granularity:** month, quarter.
- **Data:** No (P46). **Impact** M | **Effort** S.

#### R30. Reorder radar (replaces R14)
- **Question:** Which regular customers are late to reorder, and who is dormant?
- **Audience:** Rep (own), Manager.
- **Metrics:** per customer: wins in last 12 months, won tons, median interval between wins, `expectedNextOrder`, days late, open quote yes/no; dormant = won before but no quote in N days (setting 90); repeat rate = customers with 2+ wins / customers with 1+ win in 12 months.
- **Filters:** rep, country, segment, category. **Granularity:** snapshot list + monthly repeat rate.
- **Data:** Yes (wins exist; better with P26). **Impact** H | **Effort** S.

#### R31. Customer concentration (ABC)
- **Question:** How dependent are we on a few customers and countries?
- **Audience:** Management, Manager.
- **Metrics:** won tons per customer over rolling 12 months; A = top customers making 80% of tons, B = next 15%, C = rest; share of top 5 and top 10; same per country; change vs previous 12 months.
- **Filters:** category, segment, rep. **Granularity:** rolling 12 months, quarterly.
- **Data:** Yes. **Impact** M | **Effort** S.

#### R32. Cross-sell whitespace
- **Question:** Which existing customers buy only part of our range?
- **Audience:** Rep (own), Manager.
- **Metrics:** customer × category matrix of won tons (12 months); customers with wins in exactly one category; segment benchmark (share of customers in the segment that buy each category).
- **Filters:** rep, country, segment. **Granularity:** rolling 12 months.
- **Data:** Yes (segment needs P52). **Impact** M | **Effort** S.

#### R33. Sales forecast and accuracy
- **Question:** How many tons per category will we sell and ship in the next 1–3 months, and how good were past forecasts?
- **Audience:** Management, Production, Purchasing.
- **Metrics:** weighted pipeline = Σ open tons × probability (setting per status, e.g. SENT 20%, NEGOTIATING 40% **(A)**) by expected month (`sentAt` + median cycle time, R8); confirmed backlog by promised month; optional rep commit; accuracy = |forecast − actual| / actual per month (stored monthly snapshot).
- **Filters:** category, country, rep. **Granularity:** month.
- **Data:** Partly (pipeline yes; backlog needs P26/P30; snapshots new). **Impact** H | **Effort** M.

#### R34. Freight: quoted vs actual
- **Question:** Do freight-included prices cover the freight we pay?
- **Audience:** Manager, Export ops.
- **Metrics:** per lane and month: `freightPerTonActual - freightPerTonQuoted`, total variance per currency, shipments where variance > X%; share of freight-included quotes sent with expired freight.
- **Filters:** lane, country, carrier, Incoterm. **Granularity:** month, quarter.
- **Data:** No (P15, P36, P37). **Impact** M | **Effort** S.

#### R35. EU trade compliance exposure
- **Question:** How much EU business is exposed to quota exhaustion or open CBAM data requests?
- **Audience:** Manager, management, Export ops.
- **Metrics:** open and confirmed EU tons per quota category and expected arrival period vs current quota status; CBAM data requests open/overdue; EU losses with reason TRADE_MEASURE or COMPLIANCE (tons, count).
- **Filters:** country, category, period. **Granularity:** quarter.
- **Data:** Partly (loss reasons yes; P38, P39 for the rest). **Impact** H for EU share | **Effort** S (after P38/P39).

#### R36. Agent commissions
- **Question:** What commission is earned and due per agent?
- **Audience:** Manager, Finance.
- **Metrics:** per agent: won/confirmed/collected tons and value per currency, commission accrued (basis × rate), commission due (on collected, if that is the basis), paid.
- **Filters:** agent, period, country. **Granularity:** month, quarter.
- **Data:** No (P3; collected needs P45). **Impact** M (if agents are used) | **Effort** S.

#### R37. Pipeline trend
- **Question:** Is the open pipeline growing or shrinking?
- **Audience:** Manager, management.
- **Metrics:** weekly snapshot of open count, open tons (≥ rule), open value per currency, per rep and category; week-over-week change.
- **Filters:** rep, category, country. **Granularity:** week, month.
- **Data:** No (nightly snapshot table). **Impact** M | **Effort** S.

#### R38. Weekly management digest
- **Question:** What does the manager need to know on Monday morning in one screen?
- **Audience:** Manager (push/email); a shorter rep version (own overdue follow-ups, expiring quotes, late reorders).
- **Content:** last week's quotes sent, won, missed (tons, per-currency value) vs previous week and same week last year; open pipeline and expiring this week; overdue follow-ups per rep; top 5 open deals by tons; once available: won-not-confirmed, L/C deadlines, overdue receivables, late reorders. Each line links to the full report; CSV export of the lists.
- **Data:** Yes for the MVP part (R1–R5). **Impact** H | **Effort** S.

#### R39. Visits and trips
- **Question:** Which visits and fairs did reps do, and what came out of them?
- **Audience:** Manager.
- **Metrics:** VISIT follow-ups and lead/customer visits per rep, country, month; quotes and won tons from visited customers within 90 days after the visit.
- **Filters:** rep, country, period. **Granularity:** month, quarter.
- **Data:** Partly (VISIT channel exists on quote follow-ups; customer-level visits need P1). **Impact** L–M | **Effort** S.

#### R40. Contribution by customer and category (Later)
- **Question:** Which customers, products and reps make money, not just tons?
- **Audience:** Management.
- **Metrics:** contribution per ton = net price per ton (ex freight, ex financing cost P25, ex commission) − standard cost per ton per category/month; totals per customer, category, rep.
- **Data:** No (standard cost from finance; P12, P25, P37). **Impact** H | **Effort** L.

### B.3 Coverage matrix (which reports help detect which problems)

| Report | Problems detected |
|---|---|
| R1 Rep performance | P21, P56, P60 |
| R2 Open pipeline | P5, P21, P22, P15 (freight expired) |
| R3 Won sales | P4, P16, P24, P26 |
| R4 Missed sales | P5, P7, P12, P22, P29 (LEAD_TIME), P39 |
| R5 Follow-up discipline | P21, P22, P55 |
| R6 Lost reasons / competitors | P4, P12, P18, P29, P38, P39 |
| R7 Funnel | P5, P26 |
| R8 Cycle time | P5, P13, P14 |
| R9 Category / country | P4, P48, P52 |
| R10 Tonnage / containers | P29, P34 |
| R11 Price realisation | P12, P18, P24 |
| R12 Data quality | P9, P16, P50–P53 |
| R13 Reassignment | P54, P57 |
| R14 → R30 | P47 |
| R15 Terms mix | P25 |
| R16 Raw material spread | P12, P61 |
| R17 Payment mix | P44 |
| R18 Inquiry response | P5, P6, P7, P10 |
| R19 Lead source | P1, P2, P3 |
| R20 Targets | P56 |
| R21 Price discipline | P12, P13, P14, P18 |
| R22 Price map | P4, P16, P18 |
| R23 Won → confirmed | P8, P26, P60 |
| R24 Order book vs capacity | P29, P30, P34, P62 |
| R25 On-time shipment | P29, P31 |
| R26 L/C and deadline watch | P27, P32, P36, P40 |
| R27 Receivables aging | P43, P45, P60 |
| R28 Credit utilisation | P44, P52 |
| R29 Claims | P9, P20, P28, P46 |
| R30 Reorder radar | P47, P49 |
| R31 Concentration | P4, P44 |
| R32 Cross-sell | P48 |
| R33 Forecast | P62, P29 |
| R34 Freight variance | P15, P34, P37 |
| R35 EU compliance | P38, P39 |
| R36 Agent commission | P3 |
| R37 Pipeline trend | P58 |
| R38 Weekly digest | P58, P21, P26, P47 |
| R39 Visits and trips | P1, P23 |
| R40 Contribution | P25, P37, P61 |

Problems with no report (handled by a feature only): P11, P17/P59 (enabler), P19, P33, P35, P41, P42, P53.

---

## Part C. Roadmap and questions

### C.1 Precondition
The **mobile screens for the built backend** (login, quotes, follow-ups, R1–R5) come before everything below: without them no data is collected and no report has numbers. Not counted in the list.

### C.2 Next features and reports (in order)

| # | Item | Solves | Impact | Effort | Why now |
|---|---|---|---|---|---|
| 1 | **Quote tracker v1.1**: revisions, final agreed price on ACCEPTED, `relatedQuoteNo`, reopen | P22, P24 | H | S | Already specified; fixes overstated won value in R1/R3 before anyone trusts them. |
| 2 | **Inquiry intake**: `inquiryReceivedAt`, `source`/`sourceDetail`, `NOT_QUOTED` with reason, quick lead capture, + **R18**, **R19** | P1, P2, P5, P7 | H | S | Cheap fields on the existing quote; shows the cost of slow answers and fair ROI. |
| 3 | **Order confirmation**: PI no/date, advance/LC received, confirmed/cancelled + **R23** | P26, P60 | H | S–M | Turns "won" into real orders; base for order status, capacity, forecast and credit exposure. |
| 4 | **Weekly digest + CSV export** (**R38**) and **targets** (**R20**) | P56, P58 | H | S | Makes the built reports actually used by the manager. |
| 5 | **Price list, floor price and approval request** + **R21**, **R22** | P12, P13, P14, P18 | H | M | Largest money lever (stale prices, discounts); removes the manager bottleneck. |
| 6 | **Reorder radar (R30)** + multiple contacts and segment on customer | P47, P50, P52 | H | S–M | Data already exists; protects the repeat distributor base. |
| 7 | **Customer balance and credit limit** from a weekly finance CSV + **R27**, **R28** | P43, P44, P45 | H | M | Prevents shipping to slow payers and uninsured exposure; no ERP integration needed. |
| 8 | **Order status and shipment record** (with L/C dates) + **R26**, then R24/R25 | P27, P30, P31, P36 | H | M | Ends "where is my order?" calls; needs export ops / planning as users. |

Next in line: freight rate table (P15, R34), CBAM data pack and quota watch (P38, P39, R35) if the EU share is large, claim register (P46, R29), quote/PI PDF (P19), forecast (R33).

### C.3 Top questions for the company

1. How are inquiries received and how fast are they answered today? Who prepares prices: the rep or the manager?
2. Is there a price list or base price per ton per product, how often does it change, and who may give which discount?
3. How often does a "yes" never become an order (no advance or L/C)? Who issues the proforma invoice?
4. Is there an ERP, and can finance export receivables and invoices weekly (CSV)? Which number decides rep bonuses: won, invoiced or collected?
5. Credit insurance: insurer, per-customer limits, who tracks them?
6. Who answers "where is my order?" today, and would production planning and export ops update an order status in the app?
7. How are freight rates obtained for CFR/CIF/DAP, how long are they valid, and who keeps them?
8. Share of sales to the EU; how often do EU buyers ask for CBAM data, and who in the company produces it? How has the EU quota regime affected orders this year?
9. Which channels bring customers (fairs, agents, website, B2B platforms)? Are agents paid commission, on what basis?
10. Do key distributors reorder on a regular cycle? Which customer segments exist?
11. Are there rep targets (tons, value), and is the territory split by country?
12. How are quality claims handled today, and how many per year?
13. Is reporting read on the phone or on a desktop/Excel (open question 1 in `reporting-overview.md`)?
14. Does purchasing want a monthly sales forecast per product for wire rod and zinc buying?

---

## Domain review (2026-11-10)

Reviewer: domain-expert. Scope: industry correctness of Parts A–C. Regulatory facts checked on the web on 2026-11-10 (sources at the end). Company-specific points remain **must be verified with the company**.

### D.1 Corrections

| ID | Finding | Correction | Affects |
|---|---|---|---|
| X1 | **CBAM scope is overstated.** Wire (CN 7217, chapter 72) is in CBAM scope now. Welded mesh and fence (CN 7314) are **not** in the current Annex I. They are in the Commission's downstream extension proposal (COM(2025) 989, 17 Dec 2025). That proposal is still in trilogue, with the earliest application from 1 Jan 2028. | P38 and R35: "needs CBAM data" applies to wire lines today and to mesh/fence only once the extension is adopted. Lower P38 impact to **M** (H from 2028 if mesh is added). Add a CN code per product category so the flag can be derived. | P38, R35, A.20 |
| X2 | **CBAM obligations: actual data is not mandatory.** The definitive period started on 1 Jan 2026. Importers bringing in more than 50 t a year of CBAM goods need authorised-declarant status. They may use default values, which carry a mark-up that rises each year. The first declaration and certificate surrender are due on 30 Sep 2027 for 2026 imports, and certificate sales start on 1 Feb 2027. Verified actual data only makes CBAM cheaper for the buyer, so it becomes a price argument. | Change A.20 wording. Also, most of the embedded emissions in wire come from the **wire rod precursor** (the rod mill), not from drawing or galvanizing. The data pack therefore needs rod supplier data per supplier and period, so purchasing must be involved. Buyers below 50 t a year are exempt, so do not flag them. | P38, A.20 |
| X3 | **The EU safeguard has been replaced.** Regulation (EU) 2026/1384 has applied since 1 Jul 2026 and is permanent. It sets annual tariff-rate quotas (TRQs) of about 18.3 Mt running Jul–Jun, managed **quarterly**, with country-specific allocations where a country has a share of at least 5%. The out-of-quota duty is **50%**, stacking on any AD/CVD duties. Allocation is not real-time first-come-first-served, and shared residual pools can be used up on the first day of a quarter. Unused quarterly volume carries over until 30 Jun 2027. Non-alloy wire is category 28 (7217). | P39 "quota watch" should work per **quarter** and per Türkiye allocation vs the residual pool, and key on the expected EU customs-clearance quarter, not on "late in the period". Whether 7314 is in any TRQ category must be verified in Annex I. Türkiye's category 28 volume is reported as ~96.9 kt but must be verified in Implementing Reg. (EU) 2026/1457. | P39, R35, D11 |
| X4 | **Melt-and-pour rule (missing).** Since 1 Oct 2026, importers must give verifiable evidence of the country where the steel was melted and poured, likely via the mill certificate. EU buyers also need proof that no Russian-origin steel is used (EU sanctions on steel processed in third countries). | New problem P65. The order and document checklist needs the rod heat/mill origin on the 3.1 certificate. | P32, P40, P28 |
| X5 | **Major EU trade-defence case missing.** In AD753, the EU opened an anti-dumping investigation on 3 Jun 2026 into welded steel mesh from Türkiye and China: CN 7314 20 90, 7314 31 00 and 7314 39 00, i.e. welded grids, mesh and fencing, galvanized or not, in rolls or not. The complaint alleges 44–51% dumping for Türkiye. Imports have been **subject to registration** since Sep 2026 (Impl. Reg. 2026/2022), so definitive duties could be applied retroactively. Provisional duties are normally due within 7–8 months of initiation, i.e. **around Jan–Feb 2027**. This hits welded fence rolls and mesh in exactly the core EU markets. | New problem P66 (H). The "known trade measures" field on the country rules card (P40) and the TRADE_MEASURE loss reason become urgent for the mesh/fence categories. Whether the company is a sampled or cooperating exporter (individual rate) must be verified with the company. | P40, P39, R35, roadmap |
| X6 | **EUR.1 vs A.TR is correct.** Steel products under the 1996 ECSC–Türkiye agreement are outside the customs union, so the origin proof is EUR.1 (or an invoice declaration), not A.TR. **Caveats:** (a) For 7217 the preferential origin rule may require Turkish melt; wire drawn from imported rod may not qualify, so verify Protocol 1 against the actual rod source. (b) The EU MFN duty on most chapter 72 wire is already 0%, so the EUR.1 matters less for duty than for buyer paperwork. TRQ and AD status follow **non-preferential** origin and melt-and-pour, not the EUR.1. | Keep P40, but the country card must keep preferential origin (EUR.1) separate from trade-measure origin. Export ops must confirm. | P40, A.20 |
| X7 | **Price list structure is wrong for wire.** Mills price as a **base price per ton plus extras** (diameter extra for thin sizes, coating class extra, packing/spool extra, PVC extra, small-lot extra), not as a full category × diameter × coating matrix. A matrix will be out of date within a week. | P12: base price per category and currency with `validFrom`, plus an extras table maintained separately. Floor = base − allowed discount. | P12, P13, R21 |
| X8 | **R22 price map mixes non-comparable products.** The price per ton of 1.0 mm vs 4.0 mm wire, or of a heavy vs light zinc class, can differ by well over USD 100/t. A category median gives false "inconsistency" flags. | R22 and P18: compare within **diameter band and coating class** (and within aperture/wire diameter for mesh), or compare the base-equivalent price (price − extras) once X7 exists. | R22, P18, R11 |
| X9 | **Won ≠ shipped tons by design.** Wire orders carry a quantity tolerance (typically ±5–10%) and are invoiced on actual weight. Coil and roll weights vary. | R3/R23/R24: won tons are an estimate, and shipped/invoiced tons come from the shipment/ERP. Do not report the difference as a "loss". Standard terms (P20) must state the tolerance. | P20, P26, R24, R25 |
| X10 | **Reorder radar ignores seasonality.** Fence and garden mesh demand in the EU peaks in Feb–May. Agricultural wire follows crop seasons. Project buyers order irregularly. | R30: compare with the same period last year for fence customers, and exclude segment PROJECT/CONTRACTOR. Keep the median interval for distributors of wire. | P47, R30 |
| X11 | **Purchasing forecast is overstated.** Rod is mostly bought from Turkish rod mills, several near the plant, with short lead times (about 1–4 weeks); zinc is usually bought monthly. | P62 and R33: lower impact to **M** unless the company imports rod. Must be verified with the company. | P62, R33 |
| X12 | **Credit insurers are correct, but a rule is missing.** Türk Eximbank short-term export credit insurance and private insurers (Allianz Trade, Coface, Atradius) are all used in Türkiye. Policies require monthly **shipment declarations** and **overdue notification within a deadline**; missing either can void cover. | P44 and R28: add `insurerOverdueNotifyBy` (due date + policy days) and a "not declared" flag. The policy terms must be verified with the company. | P44, P45, R28 |
| X13 | **Ihraç kaydıyla satış rules are correct in substance.** The seller must be the manufacturer (KDVK 11/1-c). The buyer (exporter) must export the goods unchanged within **3 months from the start of the month after delivery**. If not, the deferred KDV is collected with late-payment interest. The invoice must carry the 11/1-c note. | P41: compute `exportDeadline` this way. The extension practice must be confirmed by finance or the tax adviser. | P41, A.20 |
| X14 | **DİİB is plausible but incomplete.** The same commitment logic applies to **Eximbank rediscount and pre-export loans** (export commitments with a closing date). These are much more common than DİİB among Turkish wire exporters. | P42: generalise to "export commitments" (type DIIB / EXIMBANK_LOAN / OTHER, tons or USD committed, deadline). Impact M if the company uses Eximbank loans. Must be verified with the company. | P42 |
| X15 | **Export proceeds rule missing.** Under Decree 32 rules, export proceeds must normally be brought to Türkiye within 180 days, with a mandatory share converted to TRY via the IBKB. This matters for D/A or deferred terms of 120 days or more. | P25 and P45: show a warning when payment terms are 150 days or more. The current conversion share must be verified with finance. | P25, P45 |
| X16 | **Domestic (TRY) practice is under-modelled.** Domestic steel trade is often priced in USD/t, payable in TRY at the payment-date rate, and paid with post-dated cheques or notes (çek/senet) and maturity interest (vade farkı). The KDV withholding on iron/steel deliveries (demir-çelik tevkifatı) is also not modelled. | New problem P67. P25 should cover the cheque maturity date. The tevkifat rate and scope must be verified with finance. | P25, P43, P17 |
| X17 | **Standards: correct, two missing.** EN 10244-2 (zinc classes), EN 10204 3.1 and ASTM A641 are correct. Also add EN 10218-2 (wire dimensions and tolerances), EN 10223-4 (welded mesh fencing) and EN 10223-7 (welded panels). For MENA, the country card should list Saudi SABER/SASO and Egypt ACID pre-registration. | Add these to the P9 `standard` enum and the P40 country card. | P9, P40 |
| X18 | **Freight figures are fine.** EUR 40–120/t per lane is realistic for the Mediterranean and the North Sea from Aegean ports. Heavy coil loads are limited by road weight at destination (about 24–26 t). Fence rolls are volume-bound in 40' containers. | No change. Keep the P34 load factor per category × container type. | P15, P34 |

### D.2 New problems

| ID | Symptom / root cause | Business impact | Verify | Proposed feature / data needed | I | E | Status |
|---|---|---|---|---|---|---|---|
| P63 | Zinc (LME) and rod move during long-lead or framework orders, but quotes carry a fixed price and no escalation clause. | A zinc move of USD 300/t on about 5 % zinc in heavy-coated wire is about USD 15/t (illustration). | Does the company use a zinc or rod clause? | `priceAdjustmentClause` (NONE / LME_ZINC / ROD_INDEX) with base value and date on the quote; text from P20. | M | S | No |
| P64 | Quantity tolerance and actual-weight invoicing are not recorded; the customer disputes "short shipment". | Claims (P46) and L/C amount discrepancies. | Standard tolerance. | `qtyTolerancePct` per quote (default per market); shipped tons per order line (P30); L/C tolerance check (P27). | M | S | No |
| P65 | EU buyers need melt-and-pour origin and Russian-steel exclusion evidence. Rod heat origin is not on the documents. | Shipment held at EU customs; buyer cancels. | Rod suppliers; does the 3.1 show the melt country? | `meltCountry` per order line (from the rod supplier), required for EU orders; document item "melt-and-pour evidence". | H (EU) | S | No |
| P66 | EU AD case AD753 on welded mesh/fence from Türkiye, with imports under registration (retroactive duty risk). EU buyers pause orders, ask for duty-risk sharing or switch supplier. | Core EU mesh/fence volume at risk from early 2027. | the company's exposure, cooperation status, EU mesh share. | Trade measure entry (case, CN codes, status, expected dates, rate) on the P40 card, shown on EU quotes for mesh/fence. Loss reason TRADE_MEASURE with sub-reason AD. Clause choice "duty risk with buyer/seller". | H | S | No |
| P67 | Domestic sales: USD-linked TRY pricing, cheque maturities and vade farkı are tracked in notebooks; reps do not see when a customer's cheques fall due. | Collection risk and hidden financing cost in TRY sales. | Domestic share and payment habits. | `fxLinked` + `fxFixingRule` (PAYMENT_DATE / INVOICE_DATE) on TRY quotes; cheque/note maturities in the finance CSV (P43). | M | M | No |

### D.3 New reports

#### R41. Trade-measure exposure (extends R35)
- **Question:** Which EU orders and pipeline are hit by TRQ status, the AD753 registration or a missing melt-and-pour document?
- **Metrics:** open and confirmed EU tons by category × measure (TRQ category and quarter, AD case); EU orders without `meltCountry`; losses tagged TRADE_MEASURE/AD per month.
- **Data:** No (P39, P65, P66). **Impact** H (EU) | **Effort** S.

### D.4 Verified (A) items

| (A) item | Status |
|---|---|
| Zinc class, tensile and standard drive the price of galvanized wire | **Confirmed** (industry). Diameter is the other main driver (X7, X8). |
| Standards EN 10244-2, ASTM A641, EN 10204 3.1 | **Confirmed**. Add EN 10218-2 and EN 10223-4/-7 (X17). Which ones the company certifies to must be verified with the company. |
| Freight EUR 40–120/t, load 10–25 t | **Plausible** (X18). Lane data must come from the company. |
| CBAM: 7217 and 7314 in scope, actual data needed from 1 Jan 2026 | **Partly wrong**. 7217 is in scope; 7314 is only proposed (from 2028 at the earliest). Default values are allowed, and there is a 50 t/year threshold (X1, X2). |
| EU safeguard after mid-2026 | **Updated**. Replaced by Reg. 2026/1384 TRQs with a 50% out-of-quota duty and melt-and-pour (X3, X4). Plus the new AD753 on mesh (X5). |
| EUR.1, not A.TR, for steel to the EU | **Confirmed**, with the origin and duty caveats in X6. |
| Ihraç kaydıyla satış | **Confirmed** (3-month rule, X13). Whether it is used must be verified with the company. |
| DİİB | **Plausible**. Generalise to export commitments, including Eximbank loans (X14). |
| Credit insurance via Eximbank or private insurers | **Confirmed** (X12). The actual policy must be verified with the company. |
| Rod lead time and forecast usefulness | **Likely overstated** (X11). Must be verified with the company. |
| R33 probabilities (SENT 20%, NEGOTIATING 40%) | Reasonable starting values. Calibrate later from the company's own win rates. |

### D.5 Roadmap changes

The order is mostly confirmed. Changes:
1. Move the **price list (base + extras), floor and approval (old #5) to #4**, ahead of the digest/targets. It is the feature reps use on every quote, and it removes the manager bottleneck. The digest then shows discount data from day one.
2. Insert a new **#5 "Trade-measure card" (P40 + P66 + P65, S effort)**. It is a manual, per-country/per-category card with AD753, TRQ category and melt-and-pour, shown on EU quotes. AD753 provisional duties are expected around Jan–Feb 2027, so this cannot wait in "next in line".
3. Old #4 (digest + targets) becomes #6, reorder radar #7 (with the seasonality rule X10), credit/balance #8 (add the insurer rules X12). Order status (old #8) follows.
4. The CBAM data pack (P38) stays in "next in line" but is limited to wire. Start collecting rod supplier emissions data now, because it is a purchasing task, not a software task.

### D.6 Sources
- [Crowell: EU Steel Overcapacity Regulation 2026/1384](https://www.crowell.com/en/insights/client-alerts/eu-steel-overcapacity-regulation-new-permanent-measure-in-force-from-1-july-2026)
- [Bird & Bird: EU tariffs on steel, new regulation](https://www.twobirds.com/en/insights/2026/eu-tariffs-on-steel-what-the-new-safeguard-regulation-means-for-importers-and-exporters)
- [SteelRadar: EU new steel import quotas (Türkiye allocations)](https://www.steelradar.com/en/eu-announces-new-steel-import-quotas-totaling-183-million-tons/)
- [Eurometal: EU registers steel mesh imports from Türkiye and China](https://eurometal.net/eu-registers-steel-mesh-imports-from-turkiye-and-china/)
- [EUR-Lex: Implementing Regulation (EU) 2026/2022](https://eur-lex.europa.eu/eli/reg_impl/2026/2022/oj)
- [Global Trade Alert: AD753 initiation](https://globaltradealert.org/intervention/156206)
- [DEHSt: CBAM definitive regime from 2026](https://www.dehst.de/EN/Topics/CBAM/CBAM-definitive-regime-2026/cbam-definitive-regime-2026_artikel.html)
- [CBAM deadlines 2026–2027](https://cbamfix.eu/en/cbam/deadlines)
- [CBAM downstream extension COM(2025) 989](https://ohesg.com/eu-carbon/en/regulations/cbam-downstream/)
- [EU Commission: Turkey customs union and preferential arrangements (ECSC steel)](https://taxation-customs.ec.europa.eu/turkey-customs-unions-and-preferential-arrangements_en)
- [KVK: Türkiye A.TR (steel excluded, EUR.1)](https://www.kvk.nl/en/international/turkiye-duty-free-import-with-an-atr-certificate/)
- [Alomaliye: İhraç kayıtlı teslimler](https://www.alomaliye.com/2024/10/07/ihrac-kayitli-teslimlerde-dikkat-edilmesi-gereken-hususlar/)
