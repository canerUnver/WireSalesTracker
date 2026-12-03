# Web UX improvements (audit 2026-11-14)

Status: **proposal, awaiting user approval.** Decisions are recorded as Q47–Q56 in `docs/frontend-decisions.md`.
Prototype: `web/prototype/ux-v2.html` (open in a browser; resize between 390 px and 1440 px).
Depends on: `web-frontend.md` (Phase 1 spec, screens S1–S20), `docs/features/date-rules.md` (business-analyst, in progress: which date pairs must be consistent).

## 1. Summary

The app works, and the Phase 1 rules (currency never summed, "≥" on incomplete tons, Turkish labels) are kept almost everywhere. With realistic data (~300k quotes, 25 reps) the screens break in three ways:

1. **Lists have no end and no address.** Bugün renders 431 follow-ups for one rep and 4.299 team orders for a manager in one card; Teklifler, Müşteriler and the report lists only have "Daha fazla göster", show no total, and lose the position on "back". The manager's quote list and the customer's quote card start with quotes from 2022.
2. **Dates are not Turkish.** Every date input is the browser's native `<input type=date>`; an English Chrome shows `mm/dd/yyyy` (screenshots: Teklifler filter, Yeni teklif "Talep tarihi"). Related dates (talep → gönderim → takip → geçerlilik; kazanıldı → proforma → peşinat; rapor başlangıç → bitiş) are not tied together.
3. **Some numbers are wrong or unreadable.** "Takip disiplini" shows "%2.190" instead of "%21,9"; the manager strip on Bugün breaks "1.773.669,1 t" over three lines; counts appear without thousands separators ("4299").

The fix is six small batches (section 10). Batches 1–2 are frontend-only; 3–6 need small, read-only backend parameters (section 9).

## 2. Findings

Severity: **Yüksek** = wrong number, blocked task or unusable at real data volume. **Orta** = slows the user down or confuses. **Düşük** = polish.
"Phone" = 390 px, "desktop" = 1440 px. Screens from `web-frontend.md`.

| ID | Sev. | Screen | What the user experiences | Fix (batch) |
|---|---|---|---|---|
| F01 | Yüksek | S3 Bugün (manager) | "Kesinleşmeyi bekleyen siparişler" lists the **whole team**: 4.299 rows, oldest first, starting "1723 gün önce kazanıldı". Everything else on the page is unreachable. The spec says Bugün shows own quotes only. | Call `/quotes/awaiting-confirmation?ownerId={me}`; team totals move to the "Ekip" card with a link to the report (B1, B4). |
| F02 | Yüksek | S3 Bugün (rep) | "Aranacaklar" renders all 431 due quotes (≈ 48.000 px on a phone). "Süresi bitmek üzere", "Süresi doldu" and the orders are never seen. | Show the first 10 per section + "Tümünü gör (431)" to a paged, filtered quote list (B4). |
| F03 | Yüksek | S3 Bugün | Every row has a filled primary "Takip gir" (431 primary buttons). On a phone the full-width button doubles the row height. | Rows get a compact **outline** "Takip gir" on the right; the only primary is "+ Yeni teklif" (B1). |
| F04 | Yüksek | S3 manager strip | Big numbers wrap: "≥" alone on a line, "1.773.669 ,1 t" split inside the number, "288.512, / 9 t". No visible heading says these are this week's numbers. | `white-space: nowrap`, "≥" as a small prefix on the same line, font `clamp(22px, 2.4vw, 34px)`; visible heading "Bu hafta (10–16 Kasım)" (B1). |
| F05 | Yüksek | All forms and filters | Dates show and must be typed as `mm/dd/yyyy` in an English browser; the calendar starts on Sunday with English month names. | In-house `DateField` / `DateRangeField` (section 4) on all 13 date fields (B2). |
| F06 | Yüksek | S17 Takip disiplini | "Hiç aranmadan süresi dolan" shows "%2.190", "%1.750". The API sends `percent` as percentage points ("21.9"), the formatter treats it as a ratio. | Backend sends a ratio like every other percent (spec 2.3) **or** the frontend uses a points formatter for this field; see BE-10 (B1). |
| F07 | Yüksek | S4 Teklifler (manager) | Default "Tümü" is sorted by `validUntil` ascending, so page 1 is 2022 lost/won quotes. The owner sees four-year-old data first. | Server-side sort, default "Gönderim tarihi, yeniden eskiye"; sortable columns (B3, BE-03). |
| F08 | Yüksek | S10 Müşteri detayı | "Teklifler" card starts with Q-2022-12676 (oldest first; the spec says newest first). The customer's own name is repeated on every row. | `sort=sentAt&dir=desc`; drop the customer name from these rows; desktop table (B3). |
| F09 | Orta | S4, S9, S10, S12, S13, S19 | Paging is "Daha fazla göster" only: no total, no "where am I", back button returns to page 1, a link cannot point to page 3. | `Pagination` component with "1–50 / 3.719", page numbers, page size, page in the URL (section 3, B3). |
| F10 | Orta | S9 Müşteriler | No filters, no sort, only name/country/segment/group. A rep cannot answer "which of my German distributors have not had a quote for 6 months?". On a phone, country and segment float right and wrap differently on each row. | Filters, sort and business columns (section 7, B5). |
| F11 | Orta | S12/S13 reports (phone) | Seven stacked drop-downs (≈ 600 px) before the first number. | Phone: one button "Filtrele (2)" opens a sheet; active filters as removable chips under it (B6). |
| F12 | Orta | Reports (phone) | Period chips overflow; "Tarih seç" is cut off at the right edge and looks missing. | Chips wrap to a second line (no horizontal scroll for 5 chips) (B1). |
| F13 | Orta | S15, S17 | Two unlabelled chip rows ("Bu ay" and "Ay"/"Hafta"/"Gün"). Users cannot tell the difference. The manager tables do not show buckets, so the second row has no visible effect there. | Hide the granularity chips where no bucket list is shown; where shown, label it "Gruplama" (B6). Verify against the API. |
| F14 | Orta | S11 Haftalık özet | "Bu hafta süresi dolacaklar" renders 4.870 rows inline. | Backend caps lists at 10 + count; UI "Tümünü gör (4.870)" (B6, BE-08). |
| F15 | Orta | S12 Kaçan satışlar | 15 reason bars before the list (phone ≈ 1.400 px). "Neden girilmedi" (2.225) dominates but is a data-entry gap, not a loss reason. | Show top 5 + "Tüm nedenler (15)"; "Neden girilmedi" becomes an amber call to action "2.225 teklifte neden girilmedi → Listeyi gör" filtering `reason=NO_REASON_YET` (B6). |
| F16 | Orta | S10, S5 "Son fiyatlar" | "Ülke ortalaması" shows English codes `FREIGHT_EXCLUDED` / `FREIGHT_INCLUDED`. Contact language shows "hr". | Labels "Navlun hariç" / "Navlun dahil"; language as upper-case code "HR" (B1). |
| F17 | Orta | S6 Teklif detayı (phone) | Each line is a vertical list of 5 label/value pairs and "Ton fiyatı" appears twice. A 4-line quote is ≈ 2.000 px. | Two-column mini grid per line (Miktar / Birim fiyat / Ton / Tutar), price check once (B1). |
| F18 | Orta | S5 Yeni teklif (phone) | The sticky save bar is two rows (≈ 120 px) above the tab bar; together ≈ 200 px of a 844 px screen. Label reads "Birim fiyat (—/ton)" before a currency is picked. | One-row bar: primary + "Taslak" text button; hide the tab bar on form routes; label "Birim fiyat (önce para birimi seçin)" (B1). |
| F19 | Orta | S3 Bugün | If `/my-follow-ups` fails the whole page shows an error, although orders and the strip loaded. | Error per section: "Bu bölüm yüklenemedi." + "Tekrar dene" (B4). |
| F20 | Orta | All counts | Counts without thousands separator: "4299", "3719", "4870", "1148", "12470 teklif". | All counts through `formatNumber` (B1). |
| F21 | Orta | S15 Satış temsilcisi performansı | The table cannot be sorted; the owner wants "who won the most tons". | Sort on the client is allowed here (≤ 30 rows, complete list, not paged): Gönderilen ton, Kazanılan ton, Kaçan ton, Kazanma oranı, Takip sayısı. Never sort by money across currencies (B6). |
| F22 | Düşük | S17 | "(n = 209)" is statistics jargon. | "209 teklif" (B1). |
| F23 | Düşük | S4 (phone) | Status chips scroll sideways with no hint; "Kazanıldı", "Tümü" are hidden. | Wrap chips (B1). |
| F24 | Düşük | S1 Giriş | "Giriş yap" is disabled (pale) until both fields are filled; users don't know why. | Always enabled; inline "E-posta adresinizi yazın." on submit (B1). |
| F25 | Düşük | Desktop shell | On long pages the blue sidebar ends at ~890 px (seen in full-page captures). | Sidebar `position: sticky; top: 0; height: 100vh` (verify in a real browser) (B1). |
| F26 | Düşük | S3 desktop | Bugün is centred at 800 px while every other page is left-aligned at 1200 px. | Left-align like the other pages, keep max 880 px (B4). |
| F27 | — | S18, S19 | Not audited from screenshots: `manager-*-approvals.png` and `manager-*-reports_reorder.png` show the login page (session ended during capture). Reviewed from code only. Re-capture. | — |

## 3. Proposal 1: paging

### Options
- **A. Numbered pages everywhere (recommended).** Above and below the list: "1–50 / 3.719 kayıt". Below: "‹ Önceki", page numbers with gaps ("1 2 3 … 75"), "Sonraki ›", and on desktop "Sayfada: 25 / 50 / 100". Page and size live in the URL (`?page=3&size=50`). Phone: "‹ Önceki · Sayfa 3 / 75 · Sonraki ›" with 44 px buttons and the same range line.
- **B. "Daha fazla göster" with a counter.** Keep today's button, add "50 / 3.719 gösteriliyor". Cheap, but the back button still returns to the first 50, a long scroll of 500 rows becomes slow, and a link cannot say "page 3".
- **C. Hybrid:** numbered pages on desktop, "Daha fazla göster" on the phone.

**Recommendation: A.** One pattern to learn and to test. The owner can say "page 3" on the phone to a rep. The back button and shared links restore the exact page, sort and filters (rule "every list is navigable"). The data is already paged on the server and every list endpoint already returns a total (`totalItems` or `X-Total-Count`), so A needs **no backend change**. C was rejected because the same list should behave the same on both devices.

### Rules
- URL: `page` is 1-based in the URL (people read it), the API gets `page - 1`. `size` only in the URL when not the default (50). Changing a filter or sort resets to page 1.
- After a page change: scroll to the top of the list (not the page) and move focus to the list heading (screen readers).
- Keep the previous page on screen while the next one loads (React Query `placeholderData: keepPreviousData`), with a thin loading bar over the list. No blank flash.
- A page number beyond the last page (old link) shows the last page.
- Lists with ≤ 1 page show only the range line "12 kayıt".
- Report pages (S12, S13): the page change only reloads the list. Assumption: the backend returns summary + list in one response; the UI keeps the tiles of page 1 and reads `list` from the new response. A separate list endpoint would be cheaper (BE-09, optional).

### Where
| Screen | Endpoint | Default size | Notes |
|---|---|---|---|
| S4 Teklifler | `/quotes/my-open`, `/quotes/mine`, `/quotes/team` | 50 | |
| S9 Müşteriler | `/customers` | 50 | search results also paged (BE-05) |
| S10 Müşteri detayı → Teklifler | `/quotes/mine` or `/quotes/team` `?customerId=` | 20 | |
| S12 Kaçan satışlar list | `/reports/missed` | 50 | |
| S13 Kazanılan satışlar list | `/reports/won` | 50 | |
| S18 Tekrar sipariş radarı | `/reports/reorder-radar` | 50 | needs BE-07 |
| S19 Onaylar | `/price-approvals` | 20 | |
| Rep page `/reps/:id` | as S4 | 20 | |
| Bugün sections | not paged | 10 | capped + "Tümünü gör" to S4 (section 6) |

## 4. Proposal 2: Turkish dates (DateField, DateRangeField)

### Options
- **A. In-house `DateField` and `DateRangeField` (recommended):** a text input that accepts typed `gg.aa.yyyy` with an automatic mask, plus a calendar button that opens a Monday-first Turkish calendar. ~250 lines, no dependency.
- B. A date library (react-day-picker + date-fns/locale/tr). Mature, but two dependencies and styling to fight, against decision Q3 (small in-house component set).
- C. Keep the native input and set `lang="tr"`. **Does not work:** Chrome and Edge format native date inputs by the browser/OS language, not by the page's `lang`.

**Recommendation: A.** Typing is the fastest path for a rep who already knows the date ("12112026"); the calendar is the fallback. The app already keeps dates as ISO strings, so the component only changes the input, not the data.

### DateField (single date)
- **Look:** like `TextInput` (48 px high, 16 px text), placeholder "gg.aa.yyyy", a 44×44 px calendar button inside the right edge (icon + `aria-label="Takvimi aç"`). Label above, hint below, error below in red with "!".
- **Typing:** `inputmode="numeric"`, `autocomplete="off"`. Digits only; dots are inserted automatically after day and month ("1211" → "12.11."). Also accepted on blur: `12.11.2026`, `12/11/2026`, `12-11-2026`, `12.11.26` (→ 2026), `1.2.2026` (→ 01.02.2026). The value is checked on blur and on Enter, never while typing.
- **Value:** the component emits ISO `yyyy-mm-dd` or `''`. While the text is incomplete or invalid, the form value stays the last valid one and the field shows the error; on submit an invalid field blocks the save with its message (never lose the typed text).
- **Calendar popover** (desktop: under the field, 320 px; phone < 768 px: bottom sheet, full width, cells 44×44 px):
  - Header: "‹" previous month, "Kasım 2026" (month name + year; tapping it switches to a month grid "Oca Şub Mar Nis May Haz Tem Ağu Eyl Eki Kas Ara" and then a year list), "›" next month.
  - Weekday row: **Pzt Sal Çar Per Cum Cmt Paz** (Monday first).
  - Today: outlined ring and `aria-current="date"`. Selected: filled `#26418F`, white text. Out of range (min/max): grey `#9AA6B8`, strike-through, not selectable, `aria-disabled="true"`, and the reason as the title/`aria-label` suffix (e.g. "Seçilemez: talep tarihinden önce").
  - Footer: "Bugün" (only when today is inside min/max) and "Temizle" (only when the field is optional).
  - Keyboard: arrows move by day/week, PageUp/PageDown by month, Home/End to week start/end, Enter selects, Esc closes and returns focus to the input. Opening the popover focuses the selected day, or today.
- **Names come from `tr.js`** (`t.dates.months`, `t.dates.monthsShort`, `t.dates.weekdaysShort`), never from the browser locale.
- **Props:** `value`, `onChange(iso)`, `min`, `max`, `minReason`, `maxReason` (Turkish text used in messages and disabled-day labels), `required`, `quickChips` (e.g. "Yarın", "3 gün sonra", "1 hafta sonra"), `hint`, `error`.
- **Messages** (in `tr.js`, `t.dates.*`):
  - Wrong format: "Tarihi gün.ay.yıl olarak yazın, örneğin 14.11.2026."
  - Impossible date: "Böyle bir tarih yok (31.02.2026)."
  - Before min: "{label} en erken {min} olabilir: {minReason}." e.g. "Gönderim tarihi en erken 03.11.2026 olabilir: talep tarihinden önce olamaz."
  - After max: "{label} en geç {max} olabilir: {maxReason}."
  - Required: "Tarih seçin."
- **Shown dates** everywhere else keep `formatDate` (`12.11.2026`) and `formatLongDate` ("14 Kasım 2026, Cumartesi"); those already use `tr-TR` explicitly and are not affected by the browser language.

### DateRangeField (from–to)
- Two DateFields side by side with labels "Başlangıç" and "Bitiş" (phone: still side by side, each ≥ 165 px; typed text fits). One calendar popover for both: the first tap sets Başlangıç, the second Bitiş; days between are tinted `#E6F0FD`. Desktop shows two months next to each other; phone one month.
- Bitiş's calendar has `min = Başlangıç`; Başlangıç's has `max = Bitiş`.
- If the typed Bitiş is before Başlangıç: message "Bitiş tarihi başlangıçtan önce olamaz." with a link "Tarihleri yer değiştir". The list/report is **not** reloaded until the range is valid; the previous result stays on screen.
- Under a valid range: "{from} – {to} · {n} gün" (n is the inclusive day count, a display helper only).
- Report period chips stay ("Bu hafta", "Bu ay", "Geçen ay", "Bu yıl", "Tarih seç"); "Tarih seç" reveals the DateRangeField prefilled with the last chip's range, so the user edits instead of starting empty.

### Every date field it replaces
| # | Screen / component | Field (Turkish label) | API field | Today | Bounds the UI applies (rule source) |
|---|---|---|---|---|---|
| 1 | S5 Yeni teklif / Düzenle, Card "Talep" | "Talep tarihi" | `inquiryReceivedAt` | native, min today−14, max today | min today−14, max today (S5); and ≤ "Müşteriye gönderdiğiniz tarih" (date-rules) |
| 2 | S5 Card "Teslim ve ödeme" | "Navlun geçerlilik tarihi" | `freightValidUntil` | native, no bounds | per date-rules (pair with `sentAt`) |
| 3 | S5 Card "Gönderim" | "Müşteriye gönderdiğiniz tarih" | `sentAt` | native, min today−7, max today | min max(today−7, inquiryReceivedAt), max today |
| 4 | S5 Card "Gönderim" | "İlk takip tarihi" | `nextFollowUpDate` | native, min today | min today; max = last valid day when the backend exposes it (date-rules) |
| 5 | S8 Revize et | "Müşteriye gönderdiğiniz tarih" | `sentAt` | as #3 | as #3 |
| 6 | S8 Revize et | "İlk takip tarihi" | `nextFollowUpDate` | as #4 | as #4 |
| 7 | S8 Revize et | "Navlun geçerlilik tarihi" | `freightValidUntil` | as #2 | as #2 |
| 8 | S6 Teklif detayı → "Gönderildi işaretle" sheet | "Müşteriye gönderdiğiniz tarih" | `sentAt` | native, max today, **no min** | same as #3 (the sheet must match the form) |
| 9 | S6 → "Gönderildi işaretle" sheet | "İlk takip tarihi" | `nextFollowUpDate` | native, min today | as #4 |
| 10 | S7 Takip gir | "Bir sonraki takip" | `nextFollowUpDate` | native, min today, max `validUntil` | min today, max `validUntil`; quick chips keep working |
| 11 | S6 Sipariş | "Proforma tarihi" | `piDate` | native, max today | max today; min `wonAt` if date-rules says so |
| 12 | S6 Sipariş | "Peşinatın geldiği tarih" | `advanceReceivedAt` | native, max today | max today; min per date-rules (`wonAt` / `piDate`) |
| 13 | S6 Sipariş | "Akreditifin geldiği tarih" | `lcReceivedAt` | native, max today | as #12 |
| 14 | S4 Teklifler (manager filter) | "Gönderim tarihi" Başlangıç / Bitiş | `sentFrom`, `sentTo` | two native inputs | DateRangeField, max today |
| 15 | Reports `PeriodPicker` "Tarih seç" (S12, S13, S15, S17, rep page) | "Başlangıç" / "Bitiş" | `from`, `to` | two native inputs | DateRangeField |
| Phase 2 | Hedefler (month), Talepler | — | — | not built | use the same components; a month picker variant ("Kasım 2026") for targets |

## 5. Proposal 3: related dates (how the UI enforces and explains them)

The rules themselves are owned by `docs/features/date-rules.md` (business-analyst) and enforced by the backend. The UI only mirrors them for guidance; if the UI and the backend disagree, the backend message wins. Until `date-rules.md` is approved, the UI applies only the bounds already in `web-frontend.md` (S5, S6, S7).

1. **One place for the mirrored rules:** `src/lib/dateRules.js` exports one entry per rule ID from `date-rules.md` (e.g. `DR-03`), each with `{ field, min(values), max(values), minReason, maxReason }`. Forms call `boundsFor('sentAt', formValues)`; nothing else in the UI hard-codes a date relation. A comment links each entry to the rule ID.
2. **Prevent:** the picker greys out impossible days (min/max) and explains why on hover/focus ("Seçilemez: talep tarihinden önce").
3. **Explain before the error:** when a bound is not the obvious "today", the hint under the field says it in words, e.g. "En erken 03.11.2026 (talep tarihi), en geç bugün." / "Geçerlilik sonuna kadar: 22.11.2026."
4. **Typed out of range:** inline red message with the rule's reason (section 4). The value is **not** clamped silently.
5. **Anchor changes later:** if the user changes the first date of a pair so that the second becomes invalid (e.g. moves "Talep tarihi" after "Gönderim"), the second field keeps its value, turns red and says "Talep tarihini değiştirdiniz; gönderim tarihi artık talep tarihinden önce. Gönderim tarihini düzeltin." Nothing is cleared.
6. **Backend says no:** a `VALIDATION_ERROR` with `details.fields.{field}` shows the backend's Turkish text under that field (decision Q45) and scrolls to it.
7. **Report ranges:** Başlangıç ≤ Bitiş as in section 4; the report is not requested until the range is valid. A rep cannot pick a range longer than the backend allows if `date-rules.md` sets a maximum; the message then names it ("En fazla 366 gün seçebilirsiniz.") — only if the rule exists.
8. **Read-only pairs** (quote detail, report rows) show the related dates next to each other so the order is visible: "Talep 01.11 → Gönderildi 03.11 → Geçerlilik 13.11.2026".

## 6. Proposal 4: Bugün redesign

### Should "Kesinleşmeyi bekleyen siparişler" be a table?
**No, not on Bugün; yes, in its own report.**
- **Bugün is a to-do list** ("Bugün kimi aramalıyım, neye bakmalıyım?"). Each row is one thing to do: chase the proforma, the advance or the L/C. A row with the customer, what is missing, how late it is, the amount, and one action ("Sipariş bilgisi gir") answers that. A table invites comparing columns, which is not the job here, and it would be the only table on a page of cards.
- **Desktop:** the rows fit in one line each anyway (customer · missing items · days · amount · action), so a table adds header chrome but no information. If the list is long, the problem is volume, not layout: show the 5 most urgent and link to the full list.
- **Phone:** a table cannot show 5 columns at 390 px; it would collapse into cards (our rule), so the phone gets cards either way.
- **The full list deserves a table:** the backend already has R23 `/reports/order-confirmation` (with `awaiting[]` and CSV). Add it to Raporlar as "Kesinleşmeyi bekleyen siparişler" (table on desktop: Kazanıldı, Müşteri, Satış temsilcisi, Eksik, Gün, Ton, Tutar, Proforma no; sortable; paged; CSV). That is where the manager compares and chases; Bugün links to it.

### New layout (both roles)
```
Bugün                                              [+ Yeni teklif]
14 Kasım 2026, Cumartesi
[manager only] Bu hafta (10–16 Kasım)  ── 4 tiles ──
[manager only] Ekip ── 3 lines with links ──
Bugünün işi:  ▲ 431 aranacak · ⏳ 3 süresi bitiyor · 2 süresi doldu · 4 sipariş bekliyor   (jump links)
1. Aranacaklar (431)            first 10   [Tümünü gör (431) →]
2. Süresi bitmek üzere (3)      first 10
3. Kesinleşmeyi bekleyen siparişler (4)  first 5  [Tümünü gör →]
4. Süresi doldu, son 7 gün (2)  first 10
```
- **Order of sections** (most money at risk first): Aranacaklar → Süresi bitmek üzere → Kesinleşmeyi bekleyen siparişler → Süresi doldu (son 7 gün). Orders move up one place: a won order that is not confirmed is money already promised. Expired quotes move last: they are the least recoverable. Within a section the API order is kept.
- **"Bugünün işi" line:** one line of counters (formatted with thousands separators) that jump to their section. Gives the rep the size of the day before scrolling. Hidden when all are 0.
- **Caps:** Aranacaklar, Süresi bitmek üzere, Süresi doldu: first 10 rows. Orders: first 5. Then a full-width link button "Tümünü gör (431)" → `/quotes?followUp=due` (S4 with a new chip "Takibi gelen"), `/quotes?expiring=soon` ("Süresi bitiyor"), `/reports/orders` (new report page). Needs BE-01/BE-02; until then the link goes to `/quotes` and the cap is applied on the loaded list (display only).
- **Row (quotes):**
  - Line 1: customer name (bold, 17 px) + country (muted).
  - Line 2: `Q-2026-76411 · Siyah tavlı tel +4 kalem` + status badge.
  - Line 3: "▲ 21 gün gecikti" (red) or "Bugün" (blue) · "Geçerlilik bugün bitiyor" (amber badge when ≤ 3 days) · "Navlun süresi doldu" (amber badge).
  - Right: amount (bold) + tons under it.
  - Action: **outline** button "Takip gir" (44 px). Tapping elsewhere on the row opens the quote. Expired rows: "Revize et" (outline) and "Kaybedildi olarak kapat" (red text button).
  - Phone: lines 1–3, then a last line with amount + tons on the left and "Takip gir" on the right (no full-width button). Row ≈ 130 px instead of ≈ 190 px.
- **Row (orders):** customer + country; "Q-2025-09354 · 12 gün önce kazanıldı"; **what is missing** as badges: "Proforma yok", "Peşinat bekleniyor", "Akreditif bekleniyor" (from BE-04); red "▲ Gecikti" when `overdue`; right: won amount + tons; outline action "Sipariş bilgisi gir" → `/quotes/{id}#siparis`.
- **Manager:**
  - **Strip "Bu hafta (10–16 Kasım)"** (visible heading with the dates; the label "Bu ay" is not used, decision Q31). Four tiles, each a link: "Kazanılan ton", "Açık teklif tonu", "Onay bekleyen fiyat" (count, amber), "Kaçan ton" (red). Numbers on one line (`nowrap`), "≥" as a small prefix, font `clamp(22px, 2.4vw, 34px)`; phone 2×2.
  - **Card "Ekip"** (manager only, three lines, each a link, no lists): "Onay bekleyen fiyat: 359 teklif → Onaylara git"; "Ekipte geciken takip: 4.210 teklif → Takip disiplini"; "Kesinleşmeyi bekleyen sipariş (ekip): 4.299 → Listeyi gör". Counts from BE-06 (or the existing reports until then).
  - **Own sections** below, exactly as for a rep, with `ownerId = me` on `/awaiting-confirmation` (F01).
- **Density:** desktop column left-aligned, max 880 px; row padding 12 px; 10 rows ≈ 1.000 px, so all four sections are within ~3 screens.
- **States:**
  - Loading: skeleton per section (3 rows each); the strip skeleton separately.
  - Error: per section, "Bu bölüm yüklenemedi." + "Tekrar dene"; the other sections stay (F19).
  - Empty section: hidden; its counter in "Bugünün işi" shows 0 in grey.
  - All empty (rep): "Bugün için bekleyen iş yok. Yeni bir talep mi geldi?" + primary "Yeni teklif".
  - All own empty (manager): "Size ait takip yok. Ekibin durumu yukarıda." (strip and "Ekip" card stay).
  - After "Takip gir" saves: the row leaves the section, counters update from the refetched lists, toast "Takip kaydedildi. Sonraki takip: 17.11.2026."

## 7. Proposal 5: Müşteriler filters and sort

### What a wire/mesh export rep and the owner ask of the customer list
- "Almanya'daki bayilerim hangileri?" → **Ülke**, **Segment**
- "Kimin müşterisi?" (manager) → **Satış temsilcisi**
- "Hangi müşterilere 6 aydır teklif vermedik?" → **Son teklif** (window)
- "Masada teklifi olan müşteriler" → **Açık teklif** (var / yok)
- "En çok alan müşteriler" / "son siparişi ne zaman?" → sort by **Son 12 ay kazanılan ton**, **Son sipariş**

### Layout
- Title "Müşteriler" + primary "Yeni müşteri". Search "Müşteri adı yazın (en az 2 harf)" (unchanged; search also paged).
- **Desktop filter row:** "Ülke" (searchable select from `filterOptions.countries`), "Segment", "Satış temsilcisi" (manager), "Son teklif" (Tümü · Son 30 gün · Son 90 gün · 6 aydan eski · Hiç teklif yok), "Açık teklif" (Tümü · Var · Yok). Link "Filtreleri temizle" when any filter is set.
- **Phone:** button "Filtrele (2)" opens a sheet with the same fields and "Sonuçları göster (128)"; "Sırala" select + direction button (pattern from reports, Q42). Active filters as removable chips under the search ("Almanya ×").
- **Table (desktop):** "Firma" (+ segment under the name), "Ülke", "Satış temsilcisi" (manager), "Açık teklif" (count), "Son teklif" (date), "Son sipariş" (date), "Son 12 ay" (tons). Sortable headers: Firma, Ülke, Son teklif, Son sipariş, Açık teklif, Son 12 ay. Default sort: Firma A–Z (Turkish collation, as today).
- **Phone card:** name (bold), "Almanya · Bayi / distribütör" (one meta line, always left-aligned, F10), "3 açık teklif · Son teklif 08.11.2026" and, for a manager, the rep name.
- Paging: `Pagination` (section 3).
- **Empty:** with filters "Bu filtrelerle müşteri yok." + "Filtreleri temizle"; with search "“{q}” ile eşleşen müşteri yok." + "Yeni müşteri ekle".

## 8. Shared component specs

### Pagination
- Props: `page` (1-based), `size`, `total`, `onPage(n)`, `onSize(n)`, `sizes = [25, 50, 100]`, `label` (the list's name, for `aria-label`).
- Range line: "{from}–{to} / {total} kayıt" (numbers `tr-TR`: "51–100 / 3.719 kayıt"). Shown above the list (right side of the list header) and in the bar below.
- Desktop bar: "‹ Önceki" · 1 … 4 **5** 6 … 75 · "Sonraki ›" · "Sayfada: [50 ▾]". At most 7 page buttons; current page `aria-current="page"`, filled brand. Buttons 44×44 px.
- Phone bar: "‹ Önceki" · "Sayfa 5 / 75" · "Sonraki ›" (each ≥ 44 px), page-size selector hidden (50).
- Disabled previous/next on the first/last page are **hidden**, not greyed (no disabled clutter).
- `<nav aria-label="{label} sayfaları">`.

### Sortable and filterable list pattern
- State in the URL: `q`, filters, `sort`, `dir`, `page`, `size` (`useUrlFilters`). Any change except `page` resets `page`.
- Sorting and filtering of paged data on the server only. Small complete lists (≤ 1 page, not paged, e.g. rep performance) may sort in the browser.
- Desktop: `SortTh` headers (exists) with ▲/▼ and `aria-sort`. Phone: "Sırala" select + direction button (exists, `SortPhone`).
- Filters: up to 5 drop-downs; on the phone behind "Filtrele (n)" in a `Sheet`; active filters as chips "Ülke: Almanya ×". "Filtreleri temizle" link whenever ≥ 1 filter is set.
- Never sort by money when rows have different currencies; sort keys are dates, tons, counts and text.
- Table on desktop, cards on phone (< 768 px), with the same fields in the same order.

### DateField / DateRangeField
See section 4.

## 9. Backend changes needed (all read-only query parameters or response fields; no business rule changes)

| ID | Endpoint | Change | Used by |
|---|---|---|---|
| BE-01 | `GET /api/quotes/my-open`, `/mine`, `/team` | New filters `followUp=due` (nextFollowUpDate ≤ today, same rule as `/my-follow-ups` due) and `expiring=soon` (same 0–3 day window as `expiringSoon`). Closes G9. | Bugün "Tümünü gör", S16 tiles |
| BE-02 | `GET /api/quotes/my-follow-ups` | `?limit=10` caps each list; add `counts {due, expiringSoon, recentlyExpired}`. Without `limit` the response is unchanged. | Bugün |
| BE-03 | `GET /api/quotes/my-open`, `/mine`, `/team` | `sort` = `sentAt` \| `validUntil` \| `nextFollowUpDate` \| `customer` \| `tons` \| `status`, `dir` = `asc` \| `desc`. Defaults: `/team` and `/mine` `sentAt desc`; `/my-open` unchanged (`validUntil asc`). `status` on `/team` accepts a list (like `/mine`). Max `size` 100. | S4, S10, rep page (F07, F08) |
| BE-04 | `GET /api/quotes/awaiting-confirmation` | Add `advanceRequired`, `lcRequired` (as on the quote's `order`) to `AwaitingOrder`; add `page`, `size`, `totalItems`. | Bugün order rows ("Peşinat bekleniyor") |
| BE-05 | `GET /api/customers` | Filters `countryCode`, `segment`, `ownerId` (manager; ignored for a rep), `openQuotes=true\|false`, `lastQuote=D30\|D90\|OVER_180\|NEVER`; `sort` = `name` \| `country` \| `lastQuoteAt` \| `lastWonAt` \| `openQuoteCount` \| `wonTons12m`, `dir`; paging also with `q` (drop the 20-result cap). Response fields per customer: `openQuoteCount`, `lastQuoteAt` (latest `sentAt`, non-superseded), `lastWonAt`, `wonTons12m` (+ `wonTons12mIncomplete`). Body or header `filterOptions {countries[], segments[]}` of the caller's scope. Total stays in `X-Total-Count`. | S9 |
| BE-06 | `GET /api/me/badges` (manager) | Add `teamOverdueFollowUps`, `teamAwaitingConfirmation` counts. | Bugün "Ekip" card |
| BE-07 | `GET /api/reports/reorder-radar` | `page`, `size`, `sort` (`expectedNextOrder`, `lastWonAt`, `wonTons12m`, `customer`), `dir`, `status` filter (the count chips). | S18 |
| BE-08 | `GET /api/reports/weekly-digest` | Cap each list at 10 and add `{list}Count` per list (e.g. `expiringThisWeekCount`). | S11 (F14) |
| BE-09 (optional) | `GET /api/reports/missed`, `/won` | `listOnly=true` returns only `list` (cheaper page changes). | S12, S13 |
| BE-10 | `GET /api/reports/follow-up` | `expiredWithoutContact.percent` as a ratio string ("0.2190") like every other percent (spec 2.3). Or keep and the frontend formats points; pick one. | S17 (F06) |
| BE-11 | `GET /api/reports/order-confirmation` | Add `page`, `size`, `sort`, `dir`, `ownerId` filter on `awaiting[]` (CSV exists). | New report "Kesinleşmeyi bekleyen siparişler" |

### Backend implementation notes (2026-11-14)
BE-01 to BE-08, BE-10 and BE-11 are implemented; BE-09 (`listOnly`) was not (optional).
- **BE-01/03:** params `followUp=due`, `expiring=soon`, `sort`, `dir` on `/quotes/my-open`, `/mine`, `/team`; `/team` takes `status` as a list; max `size` 100. Defaults: `/mine` and `/team` `sentAt desc` (rows without a sent date last), `/my-open` `validUntil asc`. A given `sort` without `dir` sorts ascending. Unknown values are 400 `VALIDATION_ERROR` (fields `sort`, `dir`, `followUp`, `expiring`).
- **BE-02:** `/quotes/my-follow-ups?limit=1..100` and always `counts {due, expiringSoon, recentlyExpired}` (full sizes).
- **BE-04:** `/quotes/awaiting-confirmation` is paged (`page`, `size` default 50, max 100) and returns `page`, `size`, `totalItems`; items have `advanceRequired`, `lcRequired`, `missing` (`PROFORMA`, `ADVANCE`, `LC`).
- **BE-05:** `filterOptions` is its own endpoint `GET /api/customers/filter-options` (`{countries[], segments[]}`), because the list body is a plain array. The list items carry `openQuoteCount`, `lastQuoteAt`, `lastWonAt`, `wonTons12m`, `wonTons12mIncomplete`. `lastQuote` is `D30`, `D90`, `OVER_180` (has quotes, the latest older than 180 days) or `NEVER` (no sent quote). Search is paged like the browse list (default size 50, no 20-row cap). `sort=country` sorts by country code.
- **BE-06:** `/me/badges` adds `teamOverdueFollowUps` (live quotes with a follow-up date before today) and `teamAwaitingConfirmation`; both null for a rep.
- **BE-07:** `/reports/reorder-radar` takes `status`, `sort` (`expectedNextOrder`, `lastWonAt`, `wonTons12m`, `customer`), `dir`, `page`, `size` (max 100) and returns `page`, `size`, `totalItems`; `counts` and `repeatRate` stay over the whole scope. CSV is not paged.
- **BE-08:** each digest list is capped at 10; counts in `expiringThisWeekCount`, `overdueFollowUpsCount`, `wonNotConfirmedCount`, `lateReordersCount`, `pendingPriceApprovalsCount`.
- **BE-10:** `expiredWithoutContact.percent` is unchanged (points); the new `ratio` ("0.2190") is the ratio.
- **BE-11:** `/reports/order-confirmation` takes `ownerId` (alias of `repId`), `sort` (`wonAt` default, `days`, `customer`, `rep`, `missing`, `tons`, `value`, `piNo`), `dir`, `page`, `size`; returns `awaitingPage`, `awaitingSize`, `awaitingTotalItems`; awaiting items have `advanceRequired`, `lcRequired`, `missing`. CSV is the whole sorted list.

## 10. Buildable batches (priority order)

### B1. Wrong numbers and quick fixes (frontend only, ~1 day)
F01 (ownerId=me), F03, F04, F06 (frontend formatter until BE-10), F12, F16, F17, F18, F20, F22, F23, F24, F25.
- [ ] A manager's Bugün calls `/quotes/awaiting-confirmation?ownerId={own id}`; no team order appears in his own sections.
- [ ] Bugün shows exactly one primary button ("+ Yeni teklif"); "Takip gir" is an outline button and on a phone sits on the amount line.
- [ ] The manager strip has the visible heading "Bu hafta ({dd}–{dd} {Ay})"; no tile number wraps at 390 px or 1440 px with "1.773.669,1 t".
- [ ] Takip disiplini shows "%21,9" for an API value of "21.9" (or "0.219" after BE-10).
- [ ] Every count on every screen uses thousands separators ("4.299").
- [ ] Price history shows "Navlun hariç" / "Navlun dahil"; no `FREIGHT_*` text is visible anywhere.
- [ ] Period chips and quote status chips wrap; "Tarih seç" is visible at 390 px.
- [ ] Quote detail lines on a phone show Miktar/Birim fiyat/Ton/Tutar in a 2-column grid and "Ton fiyatı" once.
- [ ] The quote form's save bar is one row on a phone and the tab bar is hidden on `/quotes/new`, `/quotes/:id/edit`, `/quotes/:id/revise`.
- [ ] "(n = 209)" reads "209 teklif".
- [ ] "Giriş yap" is never disabled before submit; empty fields get inline messages.

### B2. Turkish date fields (frontend only, ~2 days; bounds from date-rules.md when approved)
- [ ] `DateField` and `DateRangeField` exist in `src/components/` and replace all 15 fields in section 4; no `type="date"` remains in `src/`.
- [ ] In a Chrome set to English, every date input shows and accepts "14.11.2026"; the calendar shows "Kasım 2026" and "Pzt … Paz".
- [ ] Typing "14112026", "14/11/2026", "14.11.26" gives 2026-11-14; "31.02.2026" shows "Böyle bir tarih yok (31.02.2026)."
- [ ] Days outside min/max are not selectable and say why on focus; typing such a date shows the rule's Turkish message and does not clamp.
- [ ] The calendar works with the keyboard only (arrows, PageUp/PageDown, Enter, Esc) and is a bottom sheet with 44 px cells below 768 px.
- [ ] A report range with Bitiş before Başlangıç shows "Bitiş tarihi başlangıçtan önce olamaz." with "Tarihleri yer değiştir" and does not reload the report.
- [ ] "Gönderildi işaretle" sheet on the quote detail applies the same `sentAt` bounds as the quote form.
- [ ] Changing the first date of a related pair never clears the second; it marks it red with the explanation.
- [ ] All date bounds come from `src/lib/dateRules.js`, each entry referencing its rule ID in `date-rules.md`.

### B3. Pagination and server sort for quote lists (frontend + BE-03)
- [x] S4, S9, S10 quotes, S12, S13, S19 and the rep page use `Pagination`; no "Daha fazla göster" remains.
- [x] The range line reads "51–100 / 3.719 kayıt"; page and size are in the URL; reload, back button and a shared link restore page, sort and filters.
- [x] Changing a filter or sort returns to page 1; the old page stays visible while the new one loads.
- [x] The manager's Teklifler starts with the newest sent quote; columns Teklif no, Müşteri, Durum, Tonaj, Geçerlilik, Sonraki takip are sortable on the server.
- [x] The customer's "Teklifler" card is newest first and does not repeat the customer name.
- [x] Phone shows "‹ Önceki · Sayfa 2 / 75 · Sonraki ›" with 44 px targets.

### B4. Bugün redesign (frontend + BE-01, BE-02, BE-04, BE-06)
- [x] Sections in the order Aranacaklar, Süresi bitmek üzere, Kesinleşmeyi bekleyen siparişler, Süresi doldu (son 7 gün); API order kept inside each.
- [x] Each section shows at most 10 rows (orders 5) and "Tümünü gör (N)" when there are more, leading to the filtered paged list.
- [x] "Bugünün işi" counters match the section counts and jump to the sections.
- [x] Order rows say what is missing ("Proforma yok", "Peşinat bekleniyor", "Akreditif bekleniyor") from API fields only.
- [x] A manager sees the strip, then the "Ekip" card with three linked counts, then his own sections; a rep sees neither strip nor "Ekip".
- [x] A failing section shows "Bu bölüm yüklenemedi." + "Tekrar dene"; other sections still render.
- [x] The "Kesinleşmeyi bekleyen siparişler" report page (BE-11) shows the full list as a sortable, paged table with CSV on desktop and cards on a phone.
- [ ] At 390 px with 431 due quotes, all four section headings are reachable within 4 screen heights.

### B5. Müşteriler filters and sort (frontend + BE-05)
- [x] Filters Ülke, Segment, Satış temsilcisi (manager only), Son teklif, Açık teklif; all in the URL; "Filtreleri temizle" appears when one is set.
- [x] Sort by Firma, Ülke, Son teklif, Son sipariş, Açık teklif, Son 12 ay on the server; default Firma A–Z.
- [x] Columns show open quote count, last quote date, last order date and 12-month tons; a rep never sees the Satış temsilcisi filter or column.
- [x] Phone: "Filtrele (n)" sheet with "Sonuçları göster (N)", removable chips, "Sırala" select; every card's meta line is left-aligned.
- [x] Search results are paged too; "İlk 20 sonuç" text is gone.

### B6. Report polish (frontend + BE-07, BE-08)
- [ ] Phone report filters sit behind "Filtrele (n)"; the first KPI tile is visible without scrolling at 390 × 844.
- [ ] "Neden kaybettik?" shows the top 5 reasons and "Tüm nedenler (15)"; "Neden girilmedi" is an amber call to action that filters the list.
- [x] Weekly summary lists show at most 10 rows and "Tümünü gör (N)".
- [x] Granularity chips are hidden where no bucket list is shown, labelled "Gruplama" where shown.
- [x] Rep performance sorts by Gönderilen ton, Kazanılan ton, Kaçan ton, Kazanma oranı and Takip sayısı; never by money.
- [x] Reorder radar is paged and sortable on the server.

## 11. Assumptions
1. The "Bugün" caps (10 rows, 5 orders) are display choices, not business rules; the order inside a section always comes from the API.
2. "Kesinleşmeyi bekleyen siparişler" older than a year (seen in the mock data, up to 1.723 days) may be a data-hygiene issue. Whether old ones should be auto-cancelled or hidden is a business rule; not decided here (open question for the business-analyst).
3. Customer "Son teklif" windows (30 / 90 / 180+ days / never) are filter presets; the domain expert should confirm 180 days is the "dormant" feeling for this market (the reorder radar has its own rules).
4. The page-size choice (25/50/100) is a user convenience, not stored per user.
5. `DateField` is used for dates only; timestamps (activities) stay read-only text "12.11.2026 14:32".
