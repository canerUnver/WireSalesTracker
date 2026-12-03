# UI fixes, demo data and a decision-ready approvals list

Source: `docs/features/ui-audit-2026-11-29.md`, batches A–C (findings F1–F6, F16, F17). Three small features that are built in this order: A, B, C. B comes before C because the approvals list is judged on its data.

---

### A. Report and list layout fixes
Problem: Some screens look broken. The missed-sales money card runs into the next card. The pending-orders "Eksik" cell glues its items together ("Proforma yokPeşinat bekleniyor"). Three lists scroll sideways on a 1440 px screen. Every quote line repeats a three-line "Kontrol yok (navlun dahil)" note.
Solution: Fix the four layout faults. There are no new features and no backend changes.
User: sales rep, sales manager
Business rules:
- A1 **Kaçan tutar card** (`/reports/missed`, the same component on `/reports/won`): each currency is one line with the big amount. The count and tons for that currency go on a second, smaller line under it ("1.917 teklif · ≥ 265.338,8 t"). Nothing is printed after the big number on the same line, and nothing may cross into the next card at any width from 360 px up.
- A2 **Eksik cell** (`/reports/orders`):
  - The missing items are joined with " · " ("Proforma · Peşinat · Akreditif") under a single label "Eksik:" when the column is narrow.
  - The red "▲ Gecikti" signal moves to the Gün column, which already holds the number of days. That keeps one coloured signal per row (sales-ux).
- A3 **No sideways scroll at 1440×900** on `/quotes`, `/reports/won` and `/reports/orders`, with the side drawer closed and with it open (the table then scrolls inside `.tbl-wrap`).
  - Truncation order when space runs out: Ürün first, then the country after the customer name, then the customer name (minimum 180 px).
  - The full text stays available in the `title` and in the drawer.
- A4 **Quote lines, Ton fiyatı column** (quote page). Today every line whose check was skipped because the price includes freight (`listCheckSkipped = FREIGHT_INCLUDED`) repeats "Kontrol yok (navlun dahil)", which wraps to three lines.
  - The per-line note goes. Instead, one line under the Kalemler heading, shown when at least one line was skipped this way: "Navlun dahil fiyatlar liste fiyatıyla kontrol edilmez."
  - The existing red "▲ Taban altında" signal on a line stays as it is.
Data fields: none.
Acceptance criteria:
- [x] A1: on `/reports/missed` and `/reports/won` at 1440, 1024, 768 and 390 px, no money card overlaps its neighbour (checked in the browser).
- [x] A2: the Eksik cell shows the items separated by " · "; only the Gün column carries red.
- [x] A3: `document.documentElement.scrollWidth === innerWidth` at 1440×900 on the three pages, both as a manager and as a rep.
- [x] A4: a quote with freight-included lines shows the note once under Kalemler and no per-line note; "▲ Taban altında" still shows on lines below the floor.
- [x] Web tests, eslint and build pass; there is no new English text.
Impact: Medium | Effort: S
Assumptions: none.

---

### B. Demo dataset for showing and judging the app
Problem: The local mock data was built for load testing, so it can't be shown to the boss or used to judge screens:
- **Too big:** 300k quotes, 20k customers, 32 reps, 1–2 million t quoted a month.
- **Targets don't match:** every rep is at 700–8.700 % of target.
- **Stale:** it was loaded on 13.11, so every open quote looks 10+ days overdue and the latest weeks are empty.
- **Uniform:** all reps behave the same.
- **Names:** Turkish names have lost their letters.
Solution: A second, small loader, `backend/dev-data/demo_data.sql`. It builds a plant-sized, believable dataset ending yesterday, and reloads in seconds, so it can be rerun before every demo. The current `mock_data.sql` stays as the load-test dataset.
User: sales manager (demo audience), the team building and testing the app
Business rules:
- B1 **Same safety guard as `mock_data.sql`:** runs only on database `sales` with `-v confirm_wipe=yes`; one transaction; wipes the same business tables and users; leaves Flyway-seeded reference data alone.
- B2 **Dates are relative to the load day** (Istanbul "today"):
  - history covers the last 18 full months up to yesterday;
  - open quotes have validity and follow-up dates spread from about 10 days ago to 3 weeks ahead;
  - at most about 15 % of open quotes have an overdue follow-up on load day.
- B3 **Team:** 1 manager, 6 export reps and 1 domestic rep. The logins `manager@example.test`, `rep1@example.test` and `rep2@example.test` stay (password `MockPass!2026`), but get real names: rep1 = "Ayşe Yılmaz" (export), rep2 = "Mehmet Öztürk" (export). The other reps get Turkish names with correct letters (ç, ğ, ı, İ, ö, ş, ü). Mock users use `@example.test` emails.
- B4 **Customers:**
  - about 450 customers in the CRM, of which 120–180 are active (quoted in the last 12 months) and 60–80 have won orders;
  - market mix by tons: EU 60–65 % (Italy, Germany, Netherlands, Spain, France, Belgium, Poland), MENA and Israel 10–15 %, Balkans 5–10 %, UK about 5 %, South America 5–8 %, Africa 3–5 %;
  - domestic (Türkiye) customers belong to the domestic rep and make up 10–15 % of tons;
  - names follow each market's style; about 30 % of customers have 2+ contacts; each customer belongs to one rep.
- B5 **Volume:**
  - 5–8 quotes per rep per week, so roughly 2.500–3.000 quotes over 18 months;
  - about 4.000–6.000 t quoted and 1.200–2.000 t won per month for the team;
  - 1–6 lines per quote;
  - an average quote of 1–1,5 containers: wire 20–35 t (24–26 t per container); mesh panels and fence rolls fill the container's space first, at 14–20 t per container; about 15 % small quotes of 5–15 t (mixed loads, PVC rolls);
  - status mix of closed quotes: WON 20–30 %, LOST 25–35 %, EXPIRED 25–35 %; the rest are open, draft, not quoted or superseded.
- B6 **Products and prices:** the existing product catalogue, with per-ton prices (FCA/FOB plant, late-2026 level) drawn from these bands:

  | Product | EUR/t |
  |---|---|
  | Galvaniz tel (heavy zinc at the top of the band) | 850–1.100 |
  | Siyah tavlı tel | 700–850 |
  | Punta kaynaklı hasır (panel) | 950–1.250 |
  | Kaynaklı rulo çit, galvanized | 1.050–1.350 |
  | PVC kaplı rulo and panel | 1.350–1.750 |

  USD prices are about 1,05–1,10 × the EUR price. Export quotes are in EUR (mostly EU) or USD (MENA, South America, Africa); domestic quotes are in TRY.
- B7 **Reps differ on purpose**, so every report has something to show:
  - **A strong closer:** win rate about 40 %, mostly from repeat customers in Italy and the Netherlands.
  - **A slow follow-up rep:** many quotes expire without a call.
  - **A rep who loses often on price to Chinese offers:** this rep covers South America, Africa and MENA, because Chinese wire is held back in the EU by anti-dumping and safeguard measures. EU losses go to India, Vietnam/Malaysia, other Turkish producers and local EU mills.
  - **Everyone else:** close to the team average.
- B8 **Targets:** monthly tons per rep set so that last month's achievement ranges from about 60 % to 130 % across reps, and the team lands near 90–100 %.
- B9 **Related data in proportion:**
  - **Follow-ups:** 1–4 per closed quote, channels mixed.
  - **Loss reasons** on about 85 % of lost quotes, mapped onto the existing loss-reason codes: price about 55 %, lead time about 15 %, payment terms or credit limit about 10 %, specification/zinc/certificate (EN 10244-2, 3.1) about 8 %, freight or no vessel about 7 %, CBAM/emissions data about 5 %.
  - **Competitor origins:** China, India, Vietnam/Malaysia, Egypt, other Turkish producers, local EU mills (Italy, Portugal, Poland).
  - **Price approvals:** 15–30 pending, with discounts of mostly 1–5 % below list (about EUR 10–50/t), a few of 6–8 %, almost none above 10 %; about 20 % below the floor price.
  - **Won quotes with order details:** most confirmed, 5–15 open, and 1–3 older than 60 days so auto-close has something to show.
  - **Leads:** about 100.
  - **Repeat customers** spread across the reorder segments.
- B10 **Reload command:** `backend/dev-data/load-demo-data.ps1`, the same style as `load-mock-data.ps1`, plus a `-DemoData` switch on `dev.cmd` that reloads before starting. The default `dev.cmd` does not reload. After the load the script flushes Redis, so cached settings and price lists are not stale.
- B11 **Deterministic:** `setseed()` gives the same shape on every reload; only the dates move with the load day.
- B12 **Validation:** `validate_mock_data.sql` (or a demo variant) shows 0 violations after a demo load. The file stays pure ASCII (Turkish letters as `U&'...'` escapes).
Data fields: none (dev scripts only; no schema change).
Acceptance criteria:
- [x] After `load-demo-data.ps1` on a database with the current schema, the load finishes in under 30 s and the validation shows 0 violations.
- [x] Bugün (manager) on load day: this week's numbers are not zero; target achievement shows a believable % (between 60 and 130 for the team); at most about 15 % of open quotes are overdue.
- [x] Haftalık özet for last week shows sent, won and missed values above zero.
- [x] Hedef durumu shows reps spread between about 60 % and 130 %.
- [x] Takip disiplini and Satış temsilcisi performansı show visibly different reps (the four profiles in B7).
- [x] All user names show correct Turkish letters.
- [x] `mock_data.sql` still works unchanged. (file unchanged; not rerun in this build)
Impact: High (demos and every later screen review) | Effort: M
Assumptions:
- Volumes, price bands and the share of domestic sales come from the domain-expert review and are not company figures. Real company numbers can replace them later.
- The UI is not changed for the demo; this is data only.

---

### C. Approvals list a manager can decide from
Problem: Onaylar shows 359 pending requests as customer, quote no, rep, time and reason. The amount, the tons and how far below the list price the rep wants to go are missing, so the manager has to open every request. The list cannot be sorted or filtered, and the newest request is on top, so the oldest one waits longest.
Solution: Add the decision facts as columns, add sort and filters (server side), and show the oldest pending request first.
User: sales manager
Business rules:
- C1 **New columns** on all three tabs (Bekleyen, Onaylanan, Reddedilen): "Tutar" (quote total with currency), "Ton" (with "≥" when incomplete), "En büyük indirim", "Ödeme · Teslim", "Bekliyor".
  - **"En büyük indirim":** the approval line with the largest `discount_pct` below the list price, shown as percent and per ton in the quote currency ("%3,5 · 32 EUR/t"), because managers think in money per ton. If that line is priced below the floor price, it is marked in red with the word "taban altı".
  - **"Ödeme · Teslim":** the quote's payment term and Incoterm in short form ("CAD · CIF", "%30 peşin · FOB"). A discount on advance payment is not the same as one on 90-day open account, and discounts are not comparable across Incoterms.
  - **Customer history:** the customer cell gets a second, smaller line with the tons won from this customer in the last 12 months ("12 ay: 240 t"; "Yeni müşteri" when there are none).
  - **The decision drawer** also shows, per line, the last won price per ton this customer paid for the same product family, with its date ("Son kazanılan: 905 EUR/t · 04.09.2026"), or "Daha önce satış yok".
  - "Bekliyor" is shown on Bekleyen only: the time since the request, in plain words ("3 saat", "2 gün").
  - On Onaylanan and Reddedilen, "Bekliyor" is replaced by "Karar" (decision date) and "Karar veren".
- C2 **API (BE-18).** `GET /api/price-approvals` gets new optional parameters. The response items get `maxDiscountPct`, `maxDiscountPerTon` (strings), `belowFloor` (boolean), `paymentTerms`, `incoterm` (from the quote), `customerWonTons12m` (string), and per line `lastWonPricePerTon` + `lastWonAt` (null when there is no earlier won line of that product family for this customer). The existing `status`, `quoteId`, `page` and `size` keep working.

  | Parameter | Values | Meaning |
  |---|---|---|
  | `repId` | uuid | requests by this rep |
  | `country` | country code | the customer's country |
  | `q` | text | case- and Turkish-insensitive search over customer name, quote no and reason |
  | `sort` | `createdAt`, `total`, `tons`, `maxDiscount`, `decidedAt`, each with `,asc`/`,desc` | order |

  Unknown parameter values answer 400 `VALIDATION_ERROR`.
  - Sorting by `total` sorts by currency first, then amount (money is never compared across currencies), as in the report sorts.
  - Every sort ends with id as a tie-breaker.
  - `tons` puts incomplete-tons quotes after complete ones when the values are equal.
- C3 **Default order:** Bekleyen = `createdAt,asc` (oldest first, a queue); Onaylanan and Reddedilen = `decidedAt,desc`.
- C4 **Filters on screen:** a search box ("Müşteri, teklif no veya neden ara") plus the drop-downs "Satış temsilcisi" and "Ülke", and "Filtreleri temizle". Filters, sort, tab and page live in the URL (sales-web list pattern). The sidebar badge count stays the total pending count, not the filtered one.
- C5 **Phone:** rows become cards: customer + amount on the first line, then "Ayşe Yılmaz · %6,5 indirim · 2 gün". Sort is a select ("Sırala"). Filters sit in the existing filter sheet.
- C6 **Permissions unchanged:** only a manager sees the `/approvals` screen and can approve or reject. The list endpoint keeps its current rule: a manager gets all requests, a rep gets only their own (the quote page needs this via `?quoteId=`); the new filters apply on top.
- C7 **Weekly digest "Onay bekleyen fiyatlar"** uses the same oldest-first order (it already does) and links to `/approvals` sorted oldest first.
Data fields (response item additions):
- `maxDiscountPct` (string, decimal, required)
- `maxDiscountPerTon` (string, decimal, in the quote currency, required)
- `belowFloor` (boolean, required)
- `paymentTerms` (string, optional; the quote's existing field)
- `incoterm` (enum, required)
- `customerWonTons12m` (string, decimal, required, "0" for none)
- per line: `lastWonPricePerTon` (string, optional), `lastWonAt` (date, optional)
Acceptance criteria:
- [x] Bekleyen opens oldest first; a click on a column header sorts by that column and the sort survives a page reload (URL).
- [x] Rep and country filters plus search narrow the list and the "x–y / n kayıt" count; "Filtreleri temizle" resets them.
- [x] Each row shows amount + currency, tons, largest discount as % and per ton (red "taban altı" when below floor), payment term · Incoterm, the customer's 12-month won tons and waiting time; the decided tabs show the decision date and the decider.
- [x] The decision drawer shows the customer's last won price per ton for each line's product family, or "Daha önce satış yok".
- [x] Sorting by Tutar never mixes currencies: rows are grouped by currency, then by amount.
- [x] `GET /api/price-approvals?sort=foo` answers 400; a rep calling the list gets only their own requests (as today), and approve/reject stay 403 for a rep.
- [x] Integration tests cover each filter, each sort and the default orders; web tests cover the URL state.
- [x] Phone (390 px): cards readable, no sideways scroll.
Impact: High (the manager's daily decisions) | Effort: M
Assumptions:
- The reason is free text (max 500 characters), so it is searched, not offered as a drop-down. A fixed reason list would be a separate change.
- "En büyük indirim" is measured against the list price stored on the approval line, not against today's list price.
- "Same product family" for the last won price means the same product category (galvaniz tel, siyah tavlı tel, hasır, rulo çit, ...), not the exact diameter or coating; the price is per ton in its own currency and is never converted.
- At 1440 px the seven columns must fit without sideways scroll; if they don't, "Ödeme · Teslim" moves to the customer cell's second line.

## Domain review (2026-11-29)
Applied:
1. B3: team 1 manager + 6 export reps + 1 domestic rep (not 8 reps).
2. B4: 120–180 active customers out of about 450, 60–80 with wins; market mix and 10–15 % domestic tons added.
3. B5: average quote 1–1,5 containers (wire 20–35 t, mesh/rolls 14–20 t per container) plus small 5–15 t quotes; monthly 4.000–6.000 t quoted, 1.200–2.000 t won.
4. B9: discounts asked are mostly 1–5 % (EUR 10–50/t), rarely 6–8 %, about 20 % below floor; loss reasons and competitor origins weighted.
5. B7: the "loses to China" rep covers South America, Africa and MENA (EU trade measures); the strong closer wins on repeat EU customers.
6. C1: added the payment term · Incoterm, the discount per ton, the customer's 12-month won tons and the last won price per product family.

Figures are industry estimates, not the company's: verify plant capacity, team size, the domestic share and the price bands against the company's price list before showing the demo as "our numbers".

## Implementation notes

### B. Demo dataset (done)
- `backend/dev-data/demo_data.sql`, loader `load-demo-data.ps1` (also flushes Redis), `.\dev.cmd -DemoData` (reloads, then starts), validation `validate_demo_data.sql` (0 violations). README has the rep profiles.
- Logins (password `MockPass!2026`): `manager@example.test` (Hakan Yildiz), `rep1@example.test` (Ayse Yilmaz, strong closer), `rep2@example.test` (Mehmet Ozturk), `rep03..rep07@mock.example.test` (rep03 slow follow-up, rep05 loses to China, rep07 domestic).
- The floor in this dataset is 5 % below the list price (the mock set uses 3 %); about 20 % of the approval lines are below it.

### C. API contract `GET /api/price-approvals` (BE-18, done)
Query parameters, all optional, combined with AND:

| Parameter | Type | Meaning |
|---|---|---|
| `status` | `PENDING` / `APPROVED` / `REJECTED` | existing |
| `quoteId` | uuid | existing (the quote page uses it) |
| `repId` | uuid | requests made by this rep |
| `country` | 2 letters, any case (`DE`, `de`) | the customer's country; format is checked, an unused code just returns no rows |
| `q` | text, max 100 chars | contains-match on customer name, quote no and reason; ignores case and Turkish letters (`sahin` finds `Şahin`, `ÇİNLİ` finds `çinli`); `%` and `_` are literal; blank = no filter |
| `sort` | `createdAt` `total` `tons` `maxDiscount` `decidedAt`, optionally `,asc` or `,desc` | no direction = ascending |
| `page`, `size` | int | existing (page 0-based, size 1..200, default 50) |

- Default `sort`: `status=PENDING` gives `createdAt,asc`; `status=APPROVED` or `REJECTED` gives `decidedAt,desc`; no status keeps `createdAt,desc` (as before; the quote page lists all statuses of one quote).
- `total` sorts by currency (EUR, TRY, USD), then amount; both follow the direction. `tons` ties: complete quotes before incomplete (`tonsIncomplete`) in both directions. `maxDiscount` = `maxDiscountPct`. `decidedAt`: undecided requests last in both directions. Every sort ends with the approval id.
- Totals: `totalItems` counts the filtered rows. The sidebar badge must keep using `GET /api/price-approvals?status=PENDING&size=1` WITHOUT other filters.
- 400 `VALIDATION_ERROR` for an unknown sort key or direction (`sort=foo`, `createdAt,sideways`, `a,asc,b`), a `country` that is not two letters, a malformed `repId`/`status`, `q` longer than 100. The check runs for every role.
- Permissions are exactly as before (not changed by this feature): a manager sees all requests; a REP gets 200 with only their own requests (the new filters apply on top, `repId` of someone else gives an empty list). The list is not 403 for a rep: the quote page needs it (`?quoteId=`). The manager-only screen is a web-route rule; approve and reject stay manager-only (403 for a rep).

Response `{ items, page, size, totalItems }`. New item fields (existing ones unchanged):

| Field | Type | Meaning |
|---|---|---|
| `maxDiscountPct` | string, decimal | the largest `discountPct` of the request lines (lowest line on a tie) |
| `maxDiscountPerTon` | string, decimal, quote currency | `listPricePerTon - pricePerTon` of that line |
| `belowFloor` | boolean | that line's `pricePerTon` is under its `floorPricePerTon` |
| `paymentTerms` | string or null | short Turkish text from the quote: `%30 peşin + CAD`, `CAD`, `%100 peşin`, `Vadeli L/C`; null when neither advance nor balance method is set |
| `advancePercent`, `balanceMethod` | int / enum or null | the raw quote fields behind `paymentTerms` (`CAD_DP`, `DA`, `LC_AT_SIGHT`, `LC_DEFERRED`, `OPEN_ACCOUNT_INSURED`) |
| `incoterm` | enum or null | the quote's Incoterm; null only for an incomplete draft |
| `customerWonTons12m` | string, decimal | tons won from this customer in the last 12 months (won date after today minus 12 months); `"0"` when none, else 3 decimals |
| `customerWonTonsIncomplete` | boolean | some of those tons are unknown: show "≥" |

New line fields: `productCategory` (enum, the quote line's category), `belowFloor` (boolean), `lastWonPricePerTon` (string or null), `lastWonCurrency` (`USD`/`EUR`/`TRY` or null), `lastWonAt` (date or null). The last won price is the customer's most recent won line of the same product category, from a quote won on or before the request date and with another quote number; the currency is the currency of that won quote and is never converted (it can differ from the request's `currency`: show it). `null` = "Daha önce satış yok".

Example item (`GET /api/price-approvals?status=PENDING`):
```json
{
  "id": "0198e5c0-6f0a-7c11-9a53-3a1d2b7f9e10",
  "quoteId": "0198e5bf-2c44-7d0e-8b1a-52c9d3a4f001",
  "quoteNo": "Q-2026-00417",
  "revisionNo": 1,
  "customer": { "id": "0198e5be-91b2-7a33-b0c4-1e2f3a4b5c6d", "name": "Beta Trafilati S.r.l.", "countryCode": "IT" },
  "requestedBy": "0198e5a0-1111-7000-8000-000000000001",
  "requestedByName": "Ayşe Yılmaz",
  "status": "PENDING",
  "reason": "Çinli rakip daha ucuz teklif verdi",
  "competitorInfo": null,
  "decidedBy": null, "decidedByName": null, "decidedAt": null, "decisionNote": null,
  "createdAt": "2026-11-26T08:15:30.120Z",
  "lines": [
    { "lineNo": 1, "pricePerTon": "960.00", "listPricePerTon": "1000.00", "floorPricePerTon": "970.00", "discountPct": "4.00",
      "productCategory": "GALVANIZED_WIRE", "belowFloor": true,
      "lastWonPricePerTon": "905.00", "lastWonCurrency": "EUR", "lastWonAt": "2026-09-04" },
    { "lineNo": 2, "pricePerTon": "784.00", "listPricePerTon": "800.00", "floorPricePerTon": "776.00", "discountPct": "2.00",
      "productCategory": "WELDED_MESH_PANEL", "belowFloor": false,
      "lastWonPricePerTon": null, "lastWonCurrency": null, "lastWonAt": null }
  ],
  "currency": "EUR", "quoteTotal": "20000.00", "totalTons": "20.000", "tonsIncomplete": false,
  "maxDiscountPct": "4.00", "maxDiscountPerTon": "40.00", "belowFloor": true,
  "paymentTerms": "%30 peşin + CAD", "advancePercent": 30, "balanceMethod": "CAD_DP", "incoterm": "FOB",
  "customerWonTons12m": "240.000", "customerWonTonsIncomplete": false
}
```
The same enriched item is returned by `POST /api/quotes/{id}/price-approval` and by approve / reject.

Assumptions: "same product family" = same `productCategory`; "En büyük indirim" = largest `discountPct` on the request's own lines (list price at request time); `paymentTerms` is composed on the server so web and mobile show the same text.

### A. Layout fixes (done)
- A1: the per-currency count and tons are a separate line under each amount (`BigNumber`); the amount line scales down with the card width.
- A2: the missing items are plain text ("Proforma · Peşinat · Akreditif", short labels `ordMissingShort`); the auto-close date joins that text; "▲ Gecikti" moved to the Gün column.
- A3: on Teklifler the validity cell shows the days left only when they matter (expiring soon, or expired as "doldu"); the full text is in the tooltip. On Kazanılan, Teslim and Ödeme are truncated with a tooltip.
- A4: one note under Kalemler ("Navlun dahil fiyatlar liste fiyatıyla kontrol edilmez.") replaces the per-line note.
- eslint now knows Node globals for `vite.config.js` (a lint error left from the earlier proxy change).

### C. Web (done)
- Columns: Müşteri (second line: payment term · Incoterm · "12 ay: X t" or "Yeni müşteri"), Teklif no, Satış temsilcisi, Tutar, Ton, En büyük indirim (% · per ton, "taban altı" in red), Bekliyor / Karar. "Ödeme · Teslim" sits under the customer, as the spec allows, so the list fits 1440 px. The old Neden column moved to the drawer (it stays searchable).
- The drawer shows "Son kazanılan: <price> · <date>" on its own line under each price row, in the won quote's own currency (`lastWonCurrency`), never converted.
- The search does not cover the rep's name; use the "Satış temsilcisi" filter for that.

### Verification (main session, 2026-11-29)
- Backend `./mvnw verify`: 482 tests (180 unit, 302 integration), 0 failures.
- Web: 219 tests, eslint and build pass.
- Browser at 1440×900 and 390×844 against the demo data: no sideways scroll on the changed pages, no English text, no page errors; a rep opening `/approvals` is sent to Bugün.

### Open points
- **Last won price, matching rule.** "Same product family" matches on the product category only. In the demo data, a galvanized mesh panel request showed the last won price of a PVC-coated mesh panel (1.676,75 vs 1.238,63 USD/t), which misleads. Recommended: match on category and coating. This changes the approved rule, so it waits for the owner's decision.
- **Below 1280 px** (for example 1024 px laptops), Teklifler, Siparişler and Kaçan satışlar still scroll sideways, because even the essential columns don't fit. This is outside this spec (1440 px); candidate fix: switch those tables to the card layout below 1280 px.
