# Date rules: consistency of every date a user enters

Status: approved by the user; backend implemented 2026-11-14 (see "Implementation notes" at the end), web pickers pending. Reviewed by the domain-expert (2026-11-14, see the Domain review section). Source: code as of 2026-11-14 (`QuoteDates`, `QuoteService`, `QuoteWorkflowService`, `QuoteRevisionService`, `QuoteOrderService`, `LeadService`, `TargetService`, `PricingService`, `TradeService`, `ReportPeriod`, `QuoteSummaryService`, `QuoteQueryService`, web `QuoteForm.jsx`, `QuoteDetail.jsx`, `FollowUpSheet.jsx`, `reports/common.jsx`, `Quotes.jsx`).

## Direct answer to the product owner

Yes. When one date logically comes after another, the app should stop the user from entering them in the wrong order, and most of these checks already exist: the validity end must be 1 to 30 days after the sent date, the follow-up date must fall between today and the validity end, and a report's "from" date cannot be later than its "to" date. Some checks are still missing. The biggest gaps: the sent date can be earlier than the inquiry date, a revision can be dated before the revision it replaces, and order dates (PI, advance, L/C) have no lower limit. Back-dated entries are normal: reps record yesterday's email or call today. So the app should block only orders of dates that cannot happen, allow back-dating within a short window, and show a soft warning (not a block) when an order is unusual but possible. One more gap is "when did the customer actually decide": a win logged on 2 November counts in November even if the customer accepted on 31 October.

---

### Date consistency rules

Problem: Reps can save dates in an order that cannot happen (a quote sent before the inquiry arrived, a revision sent before the revision it replaces, a PI dated in 2001). Back-dated wins and losses also fall into the wrong report month. As a result, managers cannot trust inquiry-to-quote times or monthly won figures.
Solution: Add the missing hard checks to the backend, add soft warnings to the existing `warnings` list in the quote response, add an optional "decision date" to closing follow-ups, and make the web date pickers enforce the same limits.
User: sales rep (enters quote and order dates), sales manager (reports, targets, prices, trade measures).

---

## 1. Inventory of user-entered dates

20 user-entered date inputs (15 business fields plus 5 report filters), plus 6 dates the system sets.

| # | Field | Where entered (endpoint / web) | Meaning in the sales process | Backend validation today (400 `VALIDATION_ERROR`, field, message) |
|---|---|---|---|---|
| 1 | `inquiryReceivedAt` | Quote create/update (`QuoteRequest`); QuoteForm | Day the customer's RFQ arrived. Starts the "time to quote" clock (R18). Copied unchanged to every revision. | Not after today: "Gelecek bir tarih olamaz." Not more than 14 days before the quote's creation date: "Teklif oluşturulmadan en fazla 14 gün önce olabilir." Defaults to the creation date. Web: min today−14, max today. |
| 2 | `freightValidUntil` | Quote create/update/revise; QuoteForm (only for freight-included Incoterms) | Last day the freight rate (from the shipping line or forwarder) inside a CFR/CIF/CPT/CIP/DAP/DPU/DDP price is valid. | Only allowed with a freight-included Incoterm: "Yalnızca navlunu içeren Incoterm'lerde (CFR, CIF, CPT, CIP, DAP, DPU, DDP) girilebilir." At send/revise it must not be before `sentAt`: "Gönderim tarihinden önce olamaz." There is no check on drafts. `freightExpired` flag shown when < today on open quotes. Web: no min/max. |
| 3 | `sentAt` | Send (`SendRequest`), revise (`ReviseRequest`); QuoteForm send card, SendSheet | Day the quote actually went to the customer, often by email before it is logged in the app. | Default today. Not after today: "Gelecek bir tarih olamaz." Not more than 7 days back: "En fazla 7 gün öncesi olabilir." Web: QuoteForm min today−7, max today; the SendSheet has max today only (no min). |
| 4 | `validityDays` / `validUntil` | Send, revise (web sends only `validityDays`) | Last day the customer can accept the offered price. After it the quote auto-expires (daily job, `validUntil < today`). | `validityDays` 1–30: "1 ile 30 gün arasında olmalıdır." `validUntil` from sentAt+1 to sentAt+30: "Gönderim tarihinden 1 ile 30 gün sonrası arasında olmalıdır." Both sent but different: "Geçerlilik gün sayısıyla uyuşmuyor." Not before today: "Geçerlilik süresi zaten dolmuş (bitiş tarihi bugünden önce)." Default: setting `quote.defaultValidityDays` (7, range 1–30). |
| 5 | `nextFollowUpDate` (send/revise) | Send, revise | First day the rep should chase the customer. | From today to `validUntil`: "Bugün ile geçerlilik bitiş tarihi arasında olmalıdır." Default: sentAt + `quote.followUpBusinessDays` (3, range 1–10) business days (Saturday and Sunday skipped), then moved up to today if earlier and down to `validUntil` if later. Web: min today. |
| 6 | `nextFollowUpDate` (follow-up) | `FollowUpRequest`; FollowUpSheet | Next time the rep should chase the customer after this contact. | Required for non-closing outcomes: "Bu sonuç için zorunludur." Must be empty for ACCEPTED/REJECTED: "Teklif kazanıldığında veya kaybedildiğinde boş bırakılmalıdır." From today to `validUntil`: "Bugün ile geçerlilik bitiş tarihi arasında olmalıdır." Web: min today, max validUntil; quick chips +1/+3/+7 **calendar** days, replaced by the validity end when later. |
| 7 | `validUntil` (reopen) | `ReopenRequest` (manager) | New validity end when a WON/LOST quote is reopened. | From tomorrow to today+30: "Yarın ile bugünden itibaren 30 gün sonrası arasında olmalıdır." Default: kept, or today + defaultValidityDays if already past. The follow-up date is set automatically. |
| 8 | `piDate` | `PATCH /quotes/{id}/order`; QuoteDetail order card | Date of the proforma invoice issued after the customer accepts. Confirms the order when no advance and no L/C is required. | Not after today: "Gelecek bir tarih olamaz." **No lower limit.** Cannot be cleared. Web: max today. |
| 9 | `advanceReceivedAt` | Same | Day the advance payment (T/T) arrived. | Same as 8. |
| 10 | `lcReceivedAt` | Same | Day the L/C was received/advised. | Same as 8. |
| 11 | Lead `nextFollowUpDate` | Lead create/update (`CreateLeadRequest`, `UpdateLeadRequest`); no web screen yet | Next contact with a prospect (fair card, website form). | Not before today: "Geçmiş bir tarih olamaz." **No upper limit.** |
| 12 | Target `month` | `PUT /targets/{repId}/{yyyy-MM}` (manager); no web input | Month the tons/value target applies to. | Format `yyyy-MM`: "yyyy-MM biçimini kullanın (örn. 2026-11)." Any month, past included. |
| 13 | Trade measure `expectedDate` | Trade measure create/update (manager); no web input | Expected date of the next step (provisional/definitive duty, expiry), depending on status. | **None.** |
| 14 | Price base `validFrom` | Pricing (manager); no web input | First day a base price per ton applies; the newest `validFrom` ≤ the check date is "current". | Defaults to today. Duplicate category+currency+date is a 409 `DUPLICATE_PRICE`. **No date limit.** |
| 15 | Price extra `validFrom` | Same | Same, for extras (coating, zinc, small lots). | Defaults to today. **No date limit.** |
| 16–17 | Report `from`, `to` | 11 report endpoints (`ReportPeriod`) + `GET /quotes/summary`; web report filter bar | Reporting period, inclusive, Istanbul dates. | Default: the current month. `from` after `to`: "Bitiş tarihinden sonra olamaz." (field `from`). DAY granularity over 366 days is rejected, but the message is a broken mix of English and Turkish (see section 5). The summary endpoint only checks from ≤ to. Web: no min/max. |
| 18–19 | `sentFrom`, `sentTo` | Team quotes list; Quotes.jsx | Filter on `sentAt`. | Checked only when both are given: "Bitiş tarihinden sonra olamaz." (field `sentFrom`). |
| 20 | `weekStart` | Weekly digest; Weekly.jsx, Today.jsx | Week to summarise. | Moved back to its Monday; any week is accepted. |

System-set dates (the user cannot enter them today): `wonAt` (date the ACCEPTED follow-up is logged), `missedAt` (date of REJECTED or of auto-expiry; kept when an expired quote is closed as lost), `confirmedAt` (latest required received date, or `piDate`), `cancelledAt` (date the cancel is logged), lead `convertedAt` (date logged), activity `createdAt` (timestamp the record is saved).

---

## 2. Rules between dates (pairs and chains)

Legend: **E** = exists today, **G** = gap (missing), **Hard** = 400 `VALIDATION_ERROR` with `{field, message}`, **Soft** = entry in the existing `warnings` list of the response (code + message); a soft warning never blocks the action.

The main chain of a quote:
`inquiryReceivedAt ≤ sentAt ≤ nextFollowUpDate ≤ validUntil` and `sentAt < validUntil ≤ sentAt + 30`, with `sentAt ≤ today ≤ validUntil` at the moment of sending.
After a win: `sentAt ≤ decisionDate (wonAt) ≤ piDate ≤ advance/L/C received ≤ today` (with soft warnings where the order differs, explained below).

| ID | Dates involved | Rule needed? | Proposed rule | Type | Status | Turkish message (shown to the user) |
|---|---|---|---|---|---|---|
| D1 | `inquiryReceivedAt` vs today / creation | Yes | ≤ today; ≥ creation date − 14 | Hard | E | "Gelecek bir tarih olamaz." / "Teklif oluşturulmadan en fazla 14 gün önce olabilir." |
| D2 | `sentAt` vs `inquiryReceivedAt` | Yes. A quote cannot be sent before the inquiry arrived. Today this is possible: the quote is created today with inquiry date = today, and `sentAt` is back-dated 5 days. | At send and revise: `sentAt ≥ inquiryReceivedAt`. Same day is allowed. | Hard | **G** | "Gönderim tarihi, talep tarihinden ({dd.MM.yyyy}) önce olamaz." |
| D3 | `sentAt` vs today | Yes | today − 7 ≤ sentAt ≤ today | Hard | E | "Gelecek bir tarih olamaz." / "En fazla 7 gün öncesi olabilir." |
| D4 | `sentAt` vs quote creation date | No. The rep often emails the quote from Excel first and logs it the next day. | No rule. | — | — | — |
| D5 | Revision `sentAt` vs previous revision `sentAt` | Yes. R2 cannot go out before R1. Today R2 can be back-dated 7 days, which can fall before R1's date. | `R(n).sentAt ≥ R(n−1).sentAt`. Same day is allowed. | Hard | **G** | "Revizyonun gönderim tarihi, önceki revizyonun gönderim tarihinden ({dd.MM.yyyy}) önce olamaz." |
| D6 | `validUntil` vs `sentAt` (the owner's example) | Yes | sentAt + 1 ≤ validUntil ≤ sentAt + 30, matching `validityDays` | Hard | E | "Gönderim tarihinden 1 ile 30 gün sonrası arasında olmalıdır." |
| D7 | `validUntil` vs today at send | Yes. A back-dated quote must not be already expired. | validUntil ≥ today | Hard | E | "Geçerlilik süresi zaten dolmuş (bitiş tarihi bugünden önce)." |
| D8 | `nextFollowUpDate` vs today and `validUntil` (send, revise, follow-up) | Yes | today ≤ date ≤ validUntil. Implies ≥ sentAt. | Hard | E | "Bugün ile geçerlilik bitiş tarihi arasında olmalıdır." |
| D9 | `nextFollowUpDate` on Saturday/Sunday | Yes, but soft (some reps do work weekends) | If the picked date is a Saturday or Sunday, warn. Auto-calculated dates already skip weekends. A date clamped to today or validUntil can still land on a weekend; that is acceptable. | Soft | **G** | "Seçilen takip tarihi hafta sonuna denk geliyor." |
| D10 | `freightValidUntil` vs `sentAt` | Yes. Freight that has expired before sending makes the CFR/CIF price stale. | At send/revise: ≥ sentAt | Hard | E | "Gönderim tarihinden önce olamaz." Proposed clearer text: "Navlun geçerliliği gönderim tarihinden önce bitmiş. Navlunu güncelleyin." |
| D11 | `freightValidUntil` vs `validUntil` | Yes, soft. In real life freight rates are often valid for a shorter time than the price, so the rep must know the freight part may change. | If freightValidUntil < validUntil at send/revise, warn (code `FREIGHT_EXPIRES_BEFORE_VALIDITY`). | Soft | **G** | "Navlun geçerliliği ({dd.MM.yyyy}) teklif geçerliliğinden ({dd.MM.yyyy}) önce bitiyor; navlun değişebilir." |
| D12 | `freightValidUntil` in a DRAFT before today | Soft | Warn when the draft is saved with a date before today. | Soft | **G** | "Navlun geçerliliği geçmiş bir tarih; göndermeden önce güncelleyin." |
| D13 | Follow-up contact date (new `contactedOn`) vs today and `sentAt` | Yes. A rep logs yesterday's call today; today every activity is dated "now". | Optional field, default today. `max(sentAt, last follow-up contactedOn) ≤ contactedOn ≤ today`, and ≥ today − 7. | Hard | **G** (new field) | "Görüşme tarihi gönderim tarihinden önce olamaz." / "Gelecek bir tarih olamaz." / "En fazla 7 gün öncesi olabilir." / "Önceki takip kaydından ({dd.MM.yyyy}) önce olamaz." |
| D14 | `wonAt` / `missedAt` vs `sentAt` | Yes. Today they are always the logging date, so a 31 October acceptance logged on 2 November counts as November. | For ACCEPTED/REJECTED: `wonAt` / `missedAt` = `contactedOn` (D13), so sentAt ≤ wonAt ≤ today. Auto-expiry keeps `missedAt` = expiry day. Close-as-lost keeps the existing `missedAt`. | Hard (through D13) | **G** | Same as D13. |
| D15 | Next follow-up vs contact date | Yes | nextFollowUpDate ≥ today (already) and > contactedOn. Follows from D8 when contactedOn ≤ today. | Hard | E (implied) | — |
| D16 | `piDate`, `advanceReceivedAt`, `lcReceivedAt` vs today | Yes | ≤ today | Hard | E | "Gelecek bir tarih olamaz." |
| D17 | Order dates lower limit | Yes. Today a PI dated 2001 is accepted. A PI cannot exist before the inquiry. An advance or L/C can: regular customers keep money on account, or use a revolving/standing L/C opened months earlier that covers several orders. (Domain review.) | piDate ≥ `inquiryReceivedAt` (hard). advanceReceivedAt, lcReceivedAt ≥ today − 365 (hard, catches typos) and soft warning `PAYMENT_BEFORE_INQUIRY` when < `inquiryReceivedAt`. | Hard (PI) / Hard + Soft (advance, L/C) | **G** | Hard: "Talep tarihinden ({dd.MM.yyyy}) önce olamaz." / "En fazla 1 yıl öncesi olabilir." Soft: "Bu tarih talep tarihinden ({dd.MM.yyyy}) önce; cari hesaptaki avans veya mevcut bir akreditif ise sorun yok." |
| D18 | Order dates vs `wonAt` (decision date) | Soft. A PI or advance can come before the win is logged (late logging, or the customer pays before formally accepting). | Warn when piDate, advanceReceivedAt or lcReceivedAt < wonAt (code `ORDER_DATE_BEFORE_WIN`). | Soft | **G** | "Bu tarih, teklifin kazanıldığı tarihten ({dd.MM.yyyy}) önce. Lütfen kontrol edin." |
| D19 | advance / L/C received vs `piDate` | Soft. The advance is normally paid against the PI, and the buyer's bank normally opens the L/C on the PI, but an L/C can also be opened on the customer's purchase order or a contract, and a regular customer may pay first. (Confirmed by domain review: soft is right.) | Warn when advanceReceivedAt or lcReceivedAt < piDate (code `PAYMENT_BEFORE_PI`). | Soft | **G** | "Avans/akreditif tarihi proforma tarihinden ({dd.MM.yyyy}) önce. Lütfen kontrol edin." |
| D20 | `confirmedAt` | Derived; no user rule. Equals the latest required received date, or piDate when nothing is required. | Keep. | — | E | — |
| D21 | Order cancel date | Low. Today = the logging date. | MVP: keep as system date. Enhancement: optional `cancelledOn`, wonAt ≤ cancelledOn ≤ today. | Hard (enhancement) | G (low) | "Kazanılma tarihinden önce olamaz." |
| D22 | Reopen `validUntil` vs today | Yes | tomorrow ≤ validUntil ≤ today + 30 | Hard | E | "Yarın ile bugünden itibaren 30 gün sonrası arasında olmalıdır." |
| D23 | Revise of EXPIRED quote vs `validUntil` | Yes | Allowed until validUntil + 30 days, otherwise 409 | Hard | E | "Süresi dolmuş bir teklif, geçerlilik bitişinden en fazla 30 gün sonrasına kadar revize edilebilir…" |
| D24 | Lead `nextFollowUpDate` | Yes | ≥ today (exists). Add an upper limit: ≤ today + 365. | Hard | E / **G** (upper) | "Geçmiş bir tarih olamaz." / "En fazla 1 yıl sonrası olabilir." |
| D25 | Report `from` ≤ `to` | Yes | from ≤ to (exists on every report, the summary, and sentFrom/sentTo). Web: the `to` picker gets `min = from`. | Hard | E (backend) / **G** (web) | "Bitiş tarihinden sonra olamaz." Proposed clearer text: "Başlangıç tarihi bitiş tarihinden sonra olamaz." |
| D26 | Report maximum range | Yes | DAY granularity: ≤ 366 days (exists, message broken). All other granularities and the summary: ≤ 5 years (prevents very slow queries). | Hard | E (DAY, bad text) / **G** (others) | "Günlük raporda en fazla 366 gün seçilebilir." / "En fazla 5 yıllık dönem seçilebilir." |
| D27 | Target `month` | Yes | Month between January of (current year − 2) and December of (current year + 1). Editing a past month is allowed but warned, because it changes historical attainment. | Hard + Soft | **G** | "Hedef ayı {yyyy} ile {yyyy} arasında olmalıdır." / Soft: "Geçmiş bir ayın hedefini değiştiriyorsunuz; hedef gerçekleşme raporu değişecek." |
| D28 | Price `validFrom` (base and extras) | Yes | ≤ today + 365 (hard). A date in the past is allowed (correction) but warned. | Hard + Soft | **G** | "En fazla 1 yıl sonrası olabilir." / Soft: "Geçmiş tarihli fiyat; gönderilmiş tekliflerin fiyat kontrolü değişmez, yalnızca raporlar etkilenir." |
| D29 | Price-list check date vs `sentAt` | Yes. With a back-dated send, today's list (perhaps raised after a wire rod increase) is used, so the quote can be flagged "below floor" by mistake. | The list/floor lookup at send/revise uses `sentAt` instead of today. | Rule change | **G** | — |
| D30 | Trade measure `expectedDate` vs `status` | Soft | INVESTIGATION/REGISTRATION/PROVISIONAL: warn if expectedDate < today ("passed, update it"). EXPIRED: no rule. | Soft | **G** | "Beklenen tarih geçmiş; önlemin durumunu güncelleyin." |
| D31 | `weekStart` | No | Snapped to Monday (exists). | — | E | — |
| D32 | L/C latest shipment date and L/C expiry (new fields `lcLatestShipmentDate`, `lcExpiryDate`, entered with `lcReceivedAt`) | Yes (added by domain review). These two dates decide whether the company gets paid. Shipping after the latest shipment date, or presenting documents after expiry, makes the documents discrepant and the bank can refuse payment. | lcReceivedAt ≤ lcLatestShipmentDate ≤ lcExpiryDate (hard). Soft `LC_EXPIRY_TOO_CLOSE` when lcExpiryDate − lcLatestShipmentDate < 21 days (UCP 600 art. 14(c) default presentation period; documents may not be ready in time). | Hard + Soft | **G** (new) | "Son yükleme tarihi akreditif tarihinden önce olamaz." / "Akreditif geçerlilik tarihi son yükleme tarihinden önce olamaz." / Soft: "Son yükleme ile akreditif bitişi arasında 21 günden az var; evrak ibrazı yetişmeyebilir." |
| D33 | Planned loading date (new field `plannedLoadingDate` on the order) vs confirmation and L/C | Yes (added by domain review). The customer is given a lead time (e.g. 3–5 weeks after advance/L/C); the L/C latest shipment date must leave room for it. | plannedLoadingDate ≥ confirmedAt (hard, when confirmed). Soft `LOADING_AFTER_LC_SHIPMENT` when plannedLoadingDate > lcLatestShipmentDate (L/C amendment needed). | Hard + Soft | **G** (new) | "Planlanan yükleme tarihi sipariş onay tarihinden önce olamaz." / Soft: "Planlanan yükleme, akreditifteki son yükleme tarihinden ({dd.MM.yyyy}) sonra; akreditif değişikliği (amendment) gerekir." |
| D34 | L/C deadlines approaching | Yes (added by domain review), as a list/dashboard flag, not a validation. | Flag open orders whose lcLatestShipmentDate is within 10 days and not yet loaded, or already passed. | Flag | **G** (new) | "Akreditif son yükleme tarihine {n} gün kaldı." / "Akreditif son yükleme tarihi geçti." |
| D35 | Advance due after PI | Yes (added by domain review). Wire prices follow wire rod and zinc; a PI is normally valid only if the advance arrives within a few days (often 5–7). A late advance usually means re-pricing. | Optional `piValidUntil` (default piDate + 7, calendar days). Flag when advance or L/C is required, not received, and today > piValidUntil. | Flag (soft) | **G** (new, enhancement) | "Proforma süresi doldu, avans/akreditif gelmedi; fiyatı yeniden kontrol edin." |

---

## 3. Business date, weekends and holidays

- **Business date:** every "today" is the Europe/Istanbul calendar date (`BusinessClock.today()` on the backend, `todayIso()` on the web). A rep at a fair abroad after 21:00–23:00 local time (Americas) may already be on the next Istanbul day; the existing `timezoneNote` under the send card covers this. No change.
- **Auto-expiry:** a quote is still valid on its `validUntil` day and becomes EXPIRED from the next Istanbul day.
- **Business days:** only the default follow-up (sentAt + N business days) skips Saturday and Sunday. Gaps:
  - The FollowUpSheet quick chips ("Yarın", "+3", "1 hafta") use calendar days, so "Yarın" on a Friday is a Saturday. Proposed: the chips use business days (same rule as the backend default), still replaced by the validity end when later.
  - A user-picked weekend follow-up date gets the soft warning D9.
- **Public holidays:** not handled (stated in `QuoteDates`). They matter on both sides: Turkish holidays (Ramazan and Kurban Bayramı, 29 Ekim, 1 Ocak, 23 Nisan, 1 Mayıs, 19 Mayıs, 15 Temmuz, 30 Ağustos) and customer-side holidays (Eid in the Middle East and North Africa, Christmas/New Year in the EU, Chinese New Year). Enhancement (not MVP): a manager-maintained `holiday` table (date, country code or "TR", name) that business-day calculations skip, plus a soft warning "Seçilen tarih resmi tatile denk geliyor ({ad})."
- **Validity days stay calendar days.** The customer reads "valid until {date}", so business days must not be used there.

---

## 4. Data fields (new or changed)

| Field | Type | Required | Where |
|---|---|---|---|
| `contactedOn` | LocalDate | No (default today) | `FollowUpRequest`; stored on `quote_activity` (new column `contacted_on`, backfill = `created_at` Istanbul date) |
| `wonAt`, `missedAt` | LocalDate | — | Now set from `contactedOn` for ACCEPTED/REJECTED |
| `warnings[]` codes | String | — | New codes on `QuoteDetail.warnings`: `FREIGHT_EXPIRES_BEFORE_VALIDITY`, `FREIGHT_DATE_PAST`, `FOLLOW_UP_WEEKEND`, `ORDER_DATE_BEFORE_WIN`, `PAYMENT_BEFORE_PI` |
| `warnings[]` | List | — | New on the target, price and trade measure responses (same `{code, message}` shape): `TARGET_PAST_MONTH`, `PRICE_BACKDATED`, `TRADE_DATE_PASSED` |
| `cancelledOn` | LocalDate | No | Enhancement only (D21) |
| `lcLatestShipmentDate`, `lcExpiryDate` | LocalDate | Recommended when L/C is required | Order (D32, D34) |
| `plannedLoadingDate` | LocalDate | No | Order (D33) |
| `piValidUntil` | LocalDate | No (default piDate + 7) | Order, enhancement (D35) |
| `warnings[]` codes (domain review) | String | — | `PAYMENT_BEFORE_INQUIRY`, `LC_EXPIRY_TOO_CLOSE`, `LOADING_AFTER_LC_SHIPMENT` |

Message placeholders use `dd.MM.yyyy` (Turkish display format).

---

## 5. Defects found while investigating (fix together with this feature)

1. `ReportPeriod`: the DAY-range message reads "A DAY report covers at most 366 gün sonrası arasında olmalıdır." (mixed English/Turkish and wrong meaning). Replace it with "Günlük raporda en fazla 366 gün seçilebilir."
2. Web SendSheet (`QuoteDetail.jsx`): the `sentAt` picker has no `min` (today − 7), unlike QuoteForm. The backend still rejects the date, but only after the user submits.
3. Web QuoteForm: the `inquiryReceivedAt` picker uses min = today − 14, while the backend uses creation date − 14. When an older draft is edited, the two limits disagree. Use the quote's creation date when editing.
4. Web QuoteForm: `freightValidUntil` has no `min`. After D2/D10 it should be min = sentAt (or today when sentAt is empty).
5. Web report filter: the `to` picker has no `min = from` (D25).

---

## 6. Acceptance criteria

- [x] Send/revise with `sentAt` before `inquiryReceivedAt` → 400, field `sentAt`, message D2. Same day is accepted.
- [x] Revise with `sentAt` before the previous revision's `sentAt` → 400, field `sentAt`, message D5.
- [x] Send/revise with `freightValidUntil` ≥ sentAt but < validUntil → 200 with warning `FREIGHT_EXPIRES_BEFORE_VALIDITY`.
- [x] Follow-up with `contactedOn` = yesterday and outcome ACCEPTED → `wonAt` = yesterday; the won report places it in yesterday's period.
- [x] Follow-up with `contactedOn` in the future, more than 7 days back, before `sentAt`, or before the previous follow-up's `contactedOn` → 400, field `contactedOn`.
- [x] Follow-up without `contactedOn` → behaves exactly as today (`contactedOn` = today).
- [x] Order PATCH with piDate before `inquiryReceivedAt` → 400. Advance/L/C more than 365 days back → 400; before `inquiryReceivedAt` → 200 with `PAYMENT_BEFORE_INQUIRY`. Any of them before `wonAt` → 200 with `ORDER_DATE_BEFORE_WIN`. Advance or L/C before piDate → 200 with `PAYMENT_BEFORE_PI`.
- [x] Follow-up or send with a Saturday/Sunday `nextFollowUpDate` → 200 with `FOLLOW_UP_WEEKEND`.
- [ ] FollowUpSheet "Yarın" on a Friday proposes Monday.
- [x] Price list check at a back-dated send uses the list valid on `sentAt`.
- [x] Lead follow-up more than 365 days ahead → 400. Target month outside [Y−2, Y+1] → 400. Price `validFrom` more than 365 days ahead → 400.
- [x] A MONTH/WEEK/QUARTER/YEAR report or the summary over more than 5 years → 400. The DAY-range message is the Turkish text above.
- [ ] Web pickers mirror the hard limits (min/max) so the user cannot pick a date the backend rejects. Soft warnings are shown in yellow and never block saving.
- [x] All existing rules E (section 2) keep working unchanged.

Impact: High (trustworthy inquiry-to-quote times and monthly won figures, fewer manual corrections) | Effort: M overall. D2, D5, D17, D26 and the defects: S. D13/D14 contact date: M. Soft warnings: S–M.

## 7. Priority: first 5 to build

1. **D2** sentAt ≥ inquiryReceivedAt (S, hard): stops impossible quotes and negative inquiry-to-quote times in R18.
2. **D13/D14** follow-up contact date drives wonAt/missedAt (M): wins and losses land in the month they happened, which matters for month-end targets.
3. **D17 + D18 + D19** order date lower limit and PI/payment order (S): stops typos like 2001, and warns on unusual order.
4. **D5** revision sentAt ≥ previous revision sentAt (S, hard).
5. **D11** freight validity shorter than quote validity (S, soft): protects the margin on CFR/CIF quotes.

Next: D29 (price check on sentAt), D9 plus business-day chips, D26 and the defects in section 5, D24/D27/D28/D30.

## Assumptions

- A 7-day back-dating window (same as `sentAt`) is enough for follow-up contact dates.
- The deal start (`inquiryReceivedAt`, shared across revisions) is a safe hard floor for the PI date only. Advance and L/C dates can be older (money on account, revolving L/C), so they get a one-year hard floor and a soft warning (domain review). PI and payment before the logged win are possible, so they are only soft-warned.
- Customers sometimes pay an advance or open an L/C before the PI (confirmed as normal industry practice, rare); D19 stays a soft warning.
- Freight rates are usually valid for a shorter time than the product price: sea freight typically until the 14th/15th or the end of the month (lines change rates on the 1st and 15th), truck freight to the EU typically 1–2 weeks (domain review; actual forwarder terms must be verified with the company).
- A 5-year maximum report range is acceptable to managers.
- Target months older than two years are never edited.
- A back-dated price `validFrom` does not change snapshots already taken on sent quotes (true today: the price check is snapshotted at send).

## Open questions for the company

1. When a rep logs a win late, which date should count for targets and reports: the customer's decision date (proposed) or the date it was entered?
2. Is 7 days the right back-dating limit for sent dates and contact dates, or do reps sometimes log a full trip (fairs, customer visits) 2–3 weeks later?
3. Is a freight validity date mandatory for CFR/CIF quotes, and what is the usual freight validity from your forwarders?
4. Do customers ever pay the advance or open the L/C before the PI is issued?
5. Should follow-up dates skip Turkish public holidays, customer-country holidays, or both? Who would keep the holiday list?
6. May a manager change a past month's target after the month has closed, or should past targets be locked?
7. Should the price-list check use the date the quote was sent (proposed) or the date it was entered in the app?
8. Do you need a back-dated order cancellation date, or is "the day it was logged" enough?

---

## Domain review (2026-11-14)

**Overall:** the hard/soft split fits export wire and mesh practice. Hard blocks only cover orders that cannot happen (quote before inquiry, R2 before R1, PI before inquiry, future dates). Soft warnings cover orders that are unusual but real (payment before PI or before the logged win, freight shorter than price validity). Reps will accept this because nothing blocks a real case.

**Confirmed without change:** D2, D5 (a revision is a new offer; its validity restarts from its own sentAt), D6/D7, D8, D10, D11, D12, D18, D19 (soft is right: an L/C is usually opened on the PI but can be opened on a PO/contract; regular customers sometimes pay first), D29 (important: wire rod/zinc lists change often, so a back-dated quote must be checked against the list valid on its sent date).

**1–30 day validity, default 7:** sensible. Because of wire rod, zinc and FX volatility, wire quotes are usually valid 3–15 days, and 30 days is a safe upper limit. Keep validity in calendar days.

**7-day back-dating:** right as the default for daily work. Trips and fairs (customer visits in Italy/Germany, trade fairs) can mean logging 2–3 weeks later. Recommendation: make it a setting (`quote.maxBackdateDays`, default 7, range 1–21) shared by sentAt and contactedOn, not a hard-coded 7. Must be verified with the company.

**Changed in this file:**
- D17: the hard lower limit `≥ inquiryReceivedAt` is kept for piDate only. Advance and L/C get a one-year hard floor plus the soft warning `PAYMENT_BEFORE_INQUIRY`, because money on account and revolving/standing L/Cs predate the inquiry.
- D18, D19 Turkish messages: added "Lütfen kontrol edin."; "Ödeme" changed to "Avans", the usual Turkish trade term.
- Added D32–D35 (missing rules): L/C latest shipment date and expiry (with the 21-day UCP 600 presentation period), planned loading date vs confirmation and L/C, L/C deadline flags, and PI validity / late advance. D32 and D33 should go in the first build together with D17–D19: a missed L/C shipment date is a payment risk, not just a data-quality problem.
- Section 4, acceptance criteria and assumptions updated to match.

**Answers to the open questions (industry default; the company must confirm):**
1. The customer's decision date (date of the PO or acceptance email) counts, as proposed. Risk: wins back-dated into a month that has already closed after month-end. Proposed: a soft warning when wonAt falls in a previous month, visible to the manager.
2. 7 days as the default, configurable up to 21 (see above).
3. Do not make it a hard requirement. Add a soft warning when a CFR/CIF/DAP quote is sent with no freight validity. Typical validity: sea freight until the 14th/15th or end of month; truck freight 1–2 weeks.
4. Yes, sometimes (regular customers, revolving L/C, L/C opened on a PO). Soft warning only.
5. MVP: Turkish public holidays only (production and loading stop). Customer-country holidays matter mainly for follow-ups (August in Italy and Spain, Christmas to New Year in the EU, Eid in MENA) and can be added later. The manager maintains the list once a year.
6. Usual practice: a past month's target is locked after month close; a manager can change it only with the warning in D27. The company must confirm.
7. Use the sent date, as proposed.
8. The logging date is enough for the MVP.

**Turkish messages:** natural and clear. Minor style options (no change made): "Gelecek bir tarih olamaz." could read "İleri bir tarih seçilemez."; D25's proposed "Başlangıç tarihi bitiş tarihinden sonra olamaz." is better than the current text and should be used.

**Open points:**
- D9 (weekend warning) may be noisy for reps who follow up on weekends; consider showing it only as a hint in the UI instead of a response warning.
- Whether the order card should hold L/C details (D32) or whether these already live in another system (ERP or bank portal) must be verified with the company.
- Lead time (weeks after confirmation) per product (wire, mesh, fence rolls) is company-specific and is needed to default `plannedLoadingDate`.

---

## Implementation notes (backend, 2026-11-14)

Flyway `V18__date_rules.sql`: setting `quote.maxBackdateDays`, `quote_activity.contacted_on` (backfilled for FOLLOW_UP rows with the Istanbul date of `created_at`), order columns `lc_latest_shipment_date`, `lc_expiry_date`, `planned_loading_date`, `pi_valid_until`.

**Decisions**
- **Back-dating window (approved):** setting `quote.maxBackdateDays`, default 7, range 1 to 21 (`PUT /api/settings/quote.maxBackdateDays`, manager). Used by `sentAt` (send and revise) and `contactedOn`. `GET /api/quotes/defaults` returns it as `maxBackdateDays` so the web pickers can mirror it. With a window above the default validity, a back-dated quote needs `validityDays` large enough to still be valid today (D7 is unchanged).
- **Warnings are derived from the stored dates**, not from the request. Every response that carries a quote (create, update, send, revise, follow-up, order PATCH, detail) has them in `warnings[]` as `{code, message, tradeMeasureId: null}`, next to the trade warnings. They never block. Consequence: a warning stays visible while its condition holds (for example a weekend follow-up date stays flagged until the date changes). New quote codes: `FREIGHT_DATE_PAST` (draft only), `FREIGHT_EXPIRES_BEFORE_VALIDITY`, `FOLLOW_UP_WEEKEND` (open, sent quotes), `ORDER_DATE_BEFORE_WIN`, `PAYMENT_BEFORE_INQUIRY`, `PAYMENT_BEFORE_PI`, `LC_EXPIRY_TOO_CLOSE`, `LOADING_AFTER_LC_SHIPMENT`, `LC_SHIPMENT_DEADLINE` (6 days left, passed, 0 to 10 days; there is no "loaded" state yet, so every non-cancelled order with an L/C shipment date is flagged), `PI_EXPIRED`. Order warnings apply to WON quotes whose order is not cancelled.
- **Warnings on other modules:** `warnings[]` (same shape) on the target `PUT` response (`TARGET_PAST_MONTH`), on price base/extra create and update responses (`PRICE_BACKDATED`) and on trade measure responses (`TRADE_DATE_PASSED`, status INVESTIGATION, REGISTRATION or PROVISIONAL with a past `expectedDate`). Lists of base prices and extras carry an empty array; the Redis-cached measures embedded in a quote detail carry none.
- **Contact date (D13/D14/D15):** `contactedOn` on the follow-up request (optional, default today). `wonAt` / `missedAt` take it for ACCEPTED / REJECTED. The follow-up activity returns `contactedOn`. Close-as-lost and auto-expiry are unchanged.
- **Order PATCH** new fields: `lcLatestShipmentDate`, `lcExpiryDate`, `plannedLoadingDate`, `piValidUntil` (all optional, null = unchanged); `OrderInfo` returns them. Hard checks use the merged values: `lcReceivedAt <= lcLatestShipmentDate <= lcExpiryDate`, `plannedLoadingDate >= confirmedAt` (when confirmed), `piValidUntil >= piDate` (assumption: the spec gives no hard rule for D35; this keeps the value meaningful). Advance and L/C dates are checked at most 365 days back, the PI date not before `inquiryReceivedAt`.
- **D29:** the list/floor check at send and revise reads the price list valid on `sentAt` (a draft still shows today's list).
- **D25/D26:** every report and `GET /api/quotes/summary` use "Başlangıç tarihi bitiş tarihinden sonra olamaz." and a 5-year maximum ("En fazla 5 yıllık dönem seçilebilir."); the DAY message is "Günlük raporda en fazla 366 gün seçilebilir." `sentFrom`/`sentTo` use the D25 text.
- D24 lead follow-up at most today + 365; D27 target month in [Y-2, Y+1] with `TARGET_PAST_MONTH`; D28 price `validFrom` at most today + 365 with `PRICE_BACKDATED`; D30 `TRADE_DATE_PASSED`.

**Not implemented** (outside the first build or needing a company decision): D21 `cancelledOn`, public-holiday handling, the business-day quick chips and every web picker limit (frontend), the "soft warning when a CFR/CIF/DAP quote is sent without a freight validity" and the "wonAt in a previous month" warning from the domain review answers (not part of the D-rules table).
