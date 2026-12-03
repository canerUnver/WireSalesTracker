# Web Frontend, Phase 1 (screen specification)

Problem: The backend now holds quotes, follow-ups, customers, price approvals and 15+ reports, but there is no screen. Reps track quotes in their heads, the manager cannot approve prices without calling, and the owner cannot see what was won or missed this month without asking someone to build an Excel file.

Solution: A responsive web app (`web/`, React + Vite, plain CSS, Turkish UI; see `docs/frontend-decisions.md`) that does the daily loop on a phone or a desktop: see today's follow-ups, record and follow up quotes, keep customers, approve prices, and read the key reports. Every screen does one job. Every number comes from the backend; the app only formats it.

Users:
- **Owner / boss** (role `MANAGER`): reads reports. Understands wire, tons and money. Must use it with no training.
- **Sales manager** (role `MANAGER`): approves prices, checks the team, also owns quotes.
- **Sales rep** (role `REP`): records quotes and follow-ups, often on a phone at a fair or a customer visit.

Depends on: `auth-and-roles.md`, `quote-follow-up-tracker.md`, `reporting-overview.md`, `reporting-mvp.md`, `aligned-improvements.md` (all built on the backend). Prototype: `web/prototype/index.html`.

---

## 1. Navigation

At most 5 items. Phone (< 768 px): bottom tab bar with icon + label. Tablet and desktop (≥ 768 px): fixed left sidebar (240 px; at 768–1023 px it collapses to 72 px with icons + small labels). Same items, same order. The top bar shows the page title on the left and the user's first name on the right; tapping the name opens **Hesabım**.

| # | Label | Route | REP | MANAGER | Badge |
|---|---|---|---|---|---|
| 1 | Bugün | `/today` | yes | yes | number of due follow-ups (red) |
| 2 | Teklifler | `/quotes` | yes | yes | — |
| 3 | Müşteriler | `/customers` | yes | yes | — |
| 4 | Raporlar | `/reports` | yes | yes | — |
| 5 | Onaylar | `/approvals` | **hidden** | yes | number of PENDING approvals (amber) |

- Start screen after login: `/today` for both roles.
- A rep sees 4 items; nothing disabled is shown.
- Phase 2 admin screens open from **Hesabım → Yönetim** (manager only), so the bar never grows past 5.
- Badges refresh on every navigation and every 5 minutes while the tab is visible.

Routes without navigation (full screen): `/login`, `/change-password` (when forced).

---

## 2. Shared rules

### 2.1 Design tokens (CSS custom properties in `src/styles/tokens.css`)
| Token | Value | Use |
|---|---|---|
| `--c-brand` | `#26418F` | sidebar, primary buttons, headings |
| `--c-accent` | `#2F80ED` | links, focus ring, "won/gain" bars, selected chip |
| `--c-danger` | `#D41920` | overdue, lost, missed, destructive buttons |
| `--c-warn` | `#FFC83D` | needs attention (expiring, pending); always with `--c-ink` text |
| `--c-ink` | `#13213C` | body text |
| `--c-muted` | `#50607A` | secondary text (contrast ≥ 4.5:1 on bg) |
| `--c-bg` | `#F3F7FC` | page background |
| `--c-surface` | `#FFFFFF` | cards, tables, forms |
| `--c-line` | `#D9E2EF` | borders, dividers |
| `--c-accent-soft` | `#E6F0FD` | blue badge background |
| `--c-danger-soft` | `#FDE8E9` | red badge background |
| `--c-warn-soft` | `#FFF4D6` | amber badge background |
| `--font` | `system-ui, -apple-system, "Segoe UI", Roboto, Arial, sans-serif` | everything |
| `--fs-body` | 16 px (never smaller for content) | text, inputs |
| `--fs-small` | 14 px | meta lines only (dates, "n = 12") |
| `--fs-h1` | 24 px phone / 28 px desktop | page title |
| `--fs-number` | 28 px phone / 34 px desktop, weight 700 | KPI numbers |
| `--radius` | 12 px (inputs and buttons 10 px) | |
| `--space` | 4, 8, 12, 16, 24, 32 px | |
| `--tap` | 44 px minimum height and width | every clickable element |

Colour meaning: blue = gain / neutral, red = loss / overdue, amber = needs attention. Never colour alone: every badge has a text label, and red rows also have an icon (▲ or "!").

### 2.2 Component list (`src/components/`)
| Component | Notes |
|---|---|
| `AppShell` | top bar, sidebar / bottom tabs, page container (max width 1200 px, 16 px side gutter on phone, 32 px on desktop) |
| `Button` | variants `primary` (one per screen), `secondary`, `danger`, `ghost`; full width on phone in forms |
| `Field` | label above input, hint below, error text in red below with "!" icon; wraps `input`, `select`, `textarea` |
| `ChipGroup` | single-select big chips (channel, outcome, status filter); keyboard arrows |
| `MoneyText`, `TonsText`, `DateText`, `PercentText` | the only places numbers are formatted (see 2.3) |
| `Kpi` | label, big number, optional sub-line; per-currency KPIs stack one line per currency |
| `StatusBadge` | quote, order, approval, radar statuses with Turkish label |
| `Card`, `ListRow` | list row: title line, meta line, right-aligned number; whole row clickable |
| `Bar` | in-house horizontal bar (`div` with width %), label left, value right |
| `Sheet` | modal dialog; full-screen on phone, centred 560 px on desktop; Esc and "Vazgeç" close it; asks "Girdiğiniz bilgiler silinsin mi?" if the form is dirty |
| `Banner` | info (blue), warning (amber), error (red); optional action button |
| `Toast` | short confirmation after a save, 4 s, `aria-live="polite"` |
| `EmptyState`, `Loading`, `ErrorState` | see 2.5 |
| `PeriodPicker` | chips "Bu hafta", "Bu ay", "Geçen ay", "Bu yıl", "Tarih seç" (two date inputs) |
| `RepPicker` | manager only; from `GET /api/users/options?includeInactive=true`; inactive shown as "Ad Soyad (ayrıldı)" |
| `CsvButton` | "Excel'e aktar" with a download icon; downloads the same URL with `format=csv` using the access token (fetch + blob) |

### 2.3 Number, money and date formatting (tr-TR)
- All numbers use `Intl.NumberFormat('tr-TR')`: thousands `.`, decimals `,`.
- The API sends money and tons as strings. Parse with `Number()` only for display; never add, subtract or divide them in the app.
- **Money:** amount + space + currency, always: `12.450,00 USD`, `8.900,00 EUR`, `1.250.000,00 TL`. `TRY` is shown as `TL` and followed by the small label "KDV hariç" on the quote detail and new quote form.
  - Quote detail and forms: 2 decimals. Lists, KPI tiles and reports: whole units (`1.245.300 USD`).
  - **Never summed across currencies.** A money list (`[{currency, value}]`) is shown as one line per currency, in the order USD, EUR, TL. An empty list shows "—".
- **Tons:** `245,5 t` (1 decimal) in lists, KPIs and reports; 3 decimals in quote lines (`24,500 t`). When the API says the total is incomplete (`tonsIncomplete`, `incomplete > 0`, `wonTonsIncomplete`): `≥ 245,5 t` plus the small text "bazı kalemlerde ağırlık yok". A line with `tonsUnknown`: "ağırlık bilinmiyor".
- **Containers:** `≈ 2,4 konteyner` (from `containerEstimate`; with "≥" when tons are incomplete).
- **Price per ton:** `612,00 USD/t`.
- **Percent:** the API sends ratios (`"0.5000"`); show `%50` (`Intl.NumberFormat('tr-TR', {style:'percent'})`, 0 decimals; 1 decimal for discounts). `null` shows "—" with the hint "en az 5 sonuçlanmış teklif gerekir" on win rates.
- **Dates:** `12.11.2026`. Relative words where they help: "Bugün", "Yarın", "Dün", "3 gün gecikti", "2 gün kaldı". Timestamps (activities): `12.11.2026 14:32`. Always Istanbul time; forms and lists with dates show the small note "Saatler Türkiye saatiyle (TRT)".
- **Quote number:** `Q-2026-00042` and, when `revisionNo > 1`, `Q-2026-00042 / R2`.
- **Country:** Turkish country name from a static ISO list in `src/i18n/countries.js` (e.g. `DE` → "Almanya"); unknown codes show the code.

### 2.4 Enum labels (put in `src/i18n/tr.js`)
| Enum | Values → Turkish |
|---|---|
| QuoteStatus | DRAFT Taslak · SENT Gönderildi · NEGOTIATING Pazarlıkta · WON Kazanıldı · LOST Kaybedildi · EXPIRED Süresi doldu · SUPERSEDED Eski revizyon · NOT_QUOTED Teklif verilmedi |
| Status badge colour | WON blue · LOST, EXPIRED red · NEGOTIATING, DRAFT amber · SENT blue outline · NOT_QUOTED, SUPERSEDED grey |
| ProductCategory | GALVANIZED_WIRE Galvaniz tel · BLACK_ANNEALED_WIRE Siyah tavlı tel · WELDED_MESH_PANEL Punta kaynaklı hasır (panel) · WELDED_FENCE_ROLL Kaynaklı rulo çit · OTHER Diğer |
| Coating | NONE Kaplamasız · GALVANIZED Galvanizli · PVC PVC kaplı |
| Unit | TON ton · KG kg · ROLL rulo · PIECE adet · M2 m² |
| Incoterm | shown as the code (EXW, FCA, FOB, CFR, CIF, CPT, CIP, DAP, DPU, DDP); freight terms get the badge "Navlun dahil" |
| BalanceMethod | CAD_DP Vesaik mukabili (CAD) · DA Kabul kredili (D/A) · LC_AT_SIGHT Görüldüğünde ödemeli akreditif (L/C) · LC_DEFERRED Vadeli akreditif (L/C) · OPEN_ACCOUNT_INSURED Açık hesap (sigortalı) |
| FollowUpChannel | EMAIL E-posta · PHONE Telefon · WHATSAPP WhatsApp · VISIT Ziyaret · OTHER Diğer |
| FollowUpOutcome | NO_RESPONSE Cevap yok · CUSTOMER_CONSIDERING Düşünüyor · COUNTER_OFFER Karşı teklif verdi · QUESTIONS Soru sordu · ACCEPTED Kabul etti (kazanıldı) · REJECTED Reddetti (kaybedildi) |
| LostReason | PRICE Fiyat yüksek bulundu · LEAD_TIME Termin uzun · COMPETITOR Rakip aldı · SPEC_NOT_AVAILABLE Ürün / ölçü yok · PAYMENT_TERMS Ödeme şartları · MOQ_QUANTITY Miktar uymadı (asgari sipariş) · PROJECT_CANCELLED Proje iptal · FREIGHT_LOGISTICS Navlun / lojistik · COMPLIANCE Belge / uygunluk (sertifika, CBAM) · TRADE_MEASURE Gümrük önlemi (anti-damping, kota) · NO_RESPONSE Müşteri cevap vermedi · OTHER Diğer · PRICE_WITHDRAWN_OUR_SIDE Fiyatı biz geri çektik · CAPACITY_DECLINED Kapasite yok, biz vazgeçtik · NO_REASON_YET (reports only) Neden girilmedi |
| CompetitorOrigin | CN Çin · IN Hindistan · EG Mısır · TR_DOMESTIC Yerli rakip · EU Avrupa · OTHER Diğer |
| NotQuotedReason | SPEC_NOT_PRODUCED Bu ürünü üretmiyoruz · QTY_TOO_SMALL Miktar çok az · PRICE_NOT_COMPETITIVE Fiyatımız tutmaz · CAPACITY Kapasite yok · CUSTOMER_RISK Müşteri riskli · OTHER Diğer |
| InquirySource | FAIR Fuar · WEBSITE Web sitesi · AGENT Acente / temsilci · B2B_PLATFORM B2B platform · REFERRAL Tavsiye · REPEAT Eski müşteri · COLD_OUTREACH Bizim ulaştığımız · OTHER Diğer |
| OrderStatus | AWAITING_CONFIRMATION Kesinleşme bekliyor · CONFIRMED Sipariş kesinleşti · CANCELLED Sipariş iptal |
| CancelReason | NO_ADVANCE Peşinat gelmedi · NO_LC Akreditif açılmadı · CUSTOMER_CANCELLED Müşteri vazgeçti · PRICE_DISPUTE Fiyat anlaşmazlığı · OTHER Diğer |
| ActivityType | STATUS_CHANGE Durum değişti · FOLLOW_UP Takip · REVISION Revizyon · REASSIGN Satışçı değişti · SYSTEM Sistem (actor null → "Sistem") |
| Segment | DISTRIBUTOR Bayi / distribütör · FENCE_INSTALLER Çit montajcısı · CONTRACTOR_PROJECT Müteahhit / proje · AGRICULTURE Tarım · MANUFACTURER Üretici · RETAIL Perakende · OTHER Diğer |
| Contact role | PURCHASING Satın alma · FINANCE Muhasebe / finans · LOGISTICS Lojistik · OWNER Firma sahibi · OTHER Diğer |
| Approval status | PENDING Onay bekliyor · APPROVED Onaylandı · REJECTED Reddedildi |
| RadarStatus | LATE Gecikti · SEASONAL_LATE Sezonu geçiyor · DORMANT Uykuda · ON_TRACK Zamanında · IRREGULAR Düzensiz |
| Role | REP Satışçı · MANAGER Yönetici |

### 2.5 Empty, loading and error states (all screens)
- **Loading:** grey skeleton rows in the shape of the content (no spinner alone); after 10 s add "Hâlâ yükleniyor…". Buttons show "Kaydediliyor…" and are disabled while a write runs (prevents double submit).
- **Empty:** one sentence saying what is missing plus the next action, e.g. "Bugün aranacak teklif yok." Never a blank area.
- **Network error / timeout / 5xx / 429 on a read:** `ErrorState` "Bağlantı kurulamadı." + button "Tekrar dene". Data already on screen stays.
- **Error on a write:** the form stays filled (never lose typed data); a red `Banner` at the top of the form with the message from 2.6; field errors under their fields.
- **401 `SESSION_EXPIRED` / `SESSION_REVOKED` / `ACCOUNT_DISABLED`:** go to `/login` with the banner "Oturumunuz sona erdi. Lütfen tekrar giriş yapın." Before leaving, the open form is saved to `sessionStorage` (key per route) and restored after login on the same route.
- **401 `TOKEN_EXPIRED`:** single-flight refresh, then repeat the request (rules in `auth-and-roles.md`, "Mobile app"; same for web).
- **403 `PASSWORD_CHANGE_REQUIRED`:** go to `/change-password`.
- **404 `NOT_FOUND` on a detail:** "Bu kayıt bulunamadı ya da size ait değil." + button "Listeye dön".

### 2.6 Error code → Turkish message
The app switches on `code`, never on `message`. Unknown codes show "Bir sorun oluştu. Tekrar deneyin." and log the code to the console.

| Code | HTTP | Message shown |
|---|---|---|
| VALIDATION_ERROR | 400 | Banner "Bazı alanlar eksik veya hatalı." Each key in `details.fields` marks that field with "Bu alanı kontrol edin." (the backend text is English, see gap G11) |
| WEAK_PASSWORD / LENGTH | 400 | "Şifre en az 10 karakter olmalı (Türkçe harfler iki karakter sayılır, en fazla 72)." |
| WEAK_PASSWORD / CONTAINS_IDENTITY | 400 | "Şifre adınız veya e-posta adresiniz olamaz." |
| WEAK_PASSWORD / TOO_COMMON | 400 | "Bu şifre çok yaygın. Daha uzun bir cümle deneyin, örneğin: galvaniz tel rulo 2026" |
| WEAK_PASSWORD / SAME_AS_CURRENT | 400 | "Yeni şifre eskisiyle aynı olamaz." |
| INVALID_CURRENT_PASSWORD | 400 | "Mevcut şifre yanlış." |
| INVALID_REASSIGN_TARGET | 400 | "Bu kişiye atanamaz. Aktif başka bir kullanıcı seçin." |
| NO_APPROVAL_NEEDED | 400 | "Bu teklif için onay gerekmiyor; fiyatlar taban fiyatın üstünde." |
| UNAUTHENTICATED | 401 | go to `/login` |
| TOKEN_EXPIRED | 401 | silent refresh |
| INVALID_CREDENTIALS | 401 | "E-posta veya şifre yanlış." |
| ACCOUNT_DISABLED | 401 | "Hesabınız kapatılmış. Satış müdürünüzle görüşün." |
| SESSION_EXPIRED, SESSION_REVOKED | 401 | "Oturumunuz sona erdi. Lütfen tekrar giriş yapın." |
| TEMPORARY_PASSWORD_EXPIRED | 401 | "Geçici şifrenizin süresi doldu. Müdürünüzden yeni şifre isteyin." |
| FORBIDDEN | 403 | "Bu işlem için yetkiniz yok." |
| PASSWORD_CHANGE_REQUIRED | 403 | go to `/change-password` |
| NOT_FOUND | 404 | "Bu kayıt bulunamadı ya da size ait değil." |
| CONFLICT | 409 | "Bu kayıt siz bakarken değişti. Sayfayı yenileyip tekrar deneyin." + button "Yenile" (form input is kept in memory and offered again after reload) |
| INVALID_STATUS_TRANSITION, INVALID_STATE | 409 | "Teklifin durumu değişmiş, bu işlem artık yapılamıyor. Sayfayı yenileyin." |
| QUOTE_NOT_EDITABLE | 409 | "Gönderilmiş teklif değiştirilemez. Değişiklik için “Revize et”i kullanın." |
| QUOTE_NOT_OPEN | 409 | "Bu teklif açık değil, fiyat onayı istenemez." |
| DUPLICATE_CUSTOMER (with `existingCustomerId`) | 409 | "Bu müşteri zaten kayıtlı." + button "Kayıtlı müşteriyi aç" |
| DUPLICATE_CUSTOMER (with `ownerName`) | 409 | "Bu müşteri {ownerName} adına kayıtlı. Size geçmesi için satış müdürüyle görüşün." |
| DUPLICATE_CUSTOMER (no details) | 409 | "Bu ülkede bu isimde bir müşteri zaten var." |
| CUSTOMER_HAS_OPEN_TRY_QUOTES | 409 | "Bu müşterinin TL açık teklifleri var ({quoteNumbers}). Ülkeyi değiştirmeden önce onları kapatın." |
| QUOTE_CUSTOMER_OWNER_MISMATCH | 409 | "Müşteri başka satışçıda. Önce müşteriyi devredin; açık teklifleri onunla gider." |
| PRICE_APPROVAL_REQUIRED | 409 | "{lineNos}. kalemin fiyatı taban fiyatın altında. Göndermek için müdür onayı gerekir." + button "Fiyat onayı iste" |
| APPROVAL_PENDING | 409 | "Bu teklif için bekleyen bir onay isteği zaten var." |
| ORDER_CANCELLED | 409 | "Sipariş iptal edilmiş, değiştirilemez." |
| EMAIL_TAKEN, LAST_MANAGER, CANNOT_CHANGE_SELF, DUPLICATE_PRICE, LEAD_NOT_OPEN | 409 | Phase 2 screens (texts defined there) |
| TOO_MANY_ATTEMPTS | 429 | "Çok fazla deneme yapıldı. {N} dakika sonra tekrar deneyin." (`N = ceil(details.retryAfterSeconds / 60)`) |
| METHOD_NOT_ALLOWED, INTERNAL_ERROR, other | 405/500 | "Bir sorun oluştu. Tekrar deneyin." |

---

## 3. Screens

### S1. Giriş (login) — `/login`
- **Purpose:** get in. **Who:** everyone.
- **Layout:** centred card (max 400 px) on `--c-bg`; app wordmark on top. Phone: card fills the width with 16 px gutter.
- **Fields:** "E-posta" (`type=email`, `autocomplete=username`, no autocapitalize), "Şifre" (`type=password`, `autocomplete=current-password`, button "Göster"/"Gizle"). Primary button "Giriş yap". Text below: "Şifrenizi mi unuttunuz? Satış müdürünüzden sıfırlamasını isteyin."
- **API:** `POST /api/auth/login` `{email, password, deviceName}`; `deviceName` = "Web – {browser}". Response: `accessToken`, `refreshToken`, `user.{id, fullName, role, mustChangePassword}`.
- **After login:** `mustChangePassword` → `/change-password`; otherwise the route the user wanted, or `/today`.
- **Startup:** if a refresh token is stored, call `POST /api/auth/refresh` and skip the login screen; keep the token on network errors and show "Bağlantı kurulamadı." + "Tekrar dene".
- **Errors:** inline above the button, codes from 2.6. The email field keeps its value; the password field is cleared on `INVALID_CREDENTIALS`.

### S2. Şifre değiştir — `/change-password` (forced) and from Hesabım
- **Purpose:** replace the temporary password. **Who:** everyone; forced while `mustChangePassword`.
- **Layout:** like S1, no navigation when forced. Title "Yeni şifre belirleyin". Text: "İlk girişte veya şifreniz sıfırlandığında yeni bir şifre belirlemeniz gerekir. En az 10 karakter. Kolay hatırlanan bir cümle iyi bir şifredir."
- **Fields:** "Mevcut (geçici) şifre", "Yeni şifre", "Yeni şifre (tekrar)". Client checks only: new ≥ 10 characters ("En az 10 karakter yazın.") and both equal ("İki şifre aynı değil."). Primary "Şifreyi kaydet".
- **API:** `POST /api/me/password` `{currentPassword, newPassword, refreshToken}` → 204. Then `GET /api/me` and go to `/today`; toast "Şifreniz değiştirildi."
- When forced, a ghost button "Çıkış yap" is the only other action.

### S3. Bugün — `/today`
- **Purpose:** "Bugün kimi aramalıyım, neye bakmalıyım?" **Who:** everyone (own quotes only).
- **Layout:** title "Bugün" + date ("Perşembe, 12 Kasım"). Then sections, each a `Card` with a heading and a count; sections with no items are hidden. Desktop: one column, max 800 px, so it reads like a to-do list. Phone: same, full width.
- **Manager only, above the sections — "Bu ay" number strip (decision Q28):** 4 big `Stat` tiles from `GET /api/reports/weekly-digest` (current week): "Kazanılan ton" (with target when the digest has it), "Açık teklif tonu", "Onay bekleyen fiyat" and "Kaçan ton". Phone: 2×2 grid; desktop: one row. Each tile opens its report (S11/S13, S16, S19, S12). The tiles show only what the API returns; money is never summed across currencies. If the digest fails to load, the strip is hidden and the rest of the screen still works.
- **Sections, in this order:**
  1. **"Aranacaklar"** (red count) — `GET /api/quotes/my-follow-ups` → `due[]`. Row: customer name + country; meta `quoteNo · {status}`; right: `quoteTotal currency` and `totalTons`; second meta line: red "{daysOverdue} gün gecikti" (or "Bugün" when 0) and "Geçerlilik: {daysLeft} gün kaldı"; badge "Navlun süresi doldu" (amber) if `freightExpired`. Row button "Takip gir" opens S7; tapping the row opens S6.
  2. **"Süresi bitmek üzere"** (amber) — open SENT/NEGOTIATING quotes from `GET /api/quotes/my-open?size=200` with `daysLeft` 0–3 that are not already in "Aranacaklar" (see gap G7). Meta "Geçerlilik {validUntil} – {daysLeft} gün kaldı". Button "Takip gir".
  3. **"Süresi doldu (son 7 gün)"** — `recentlyExpired[]`. Buttons "Revize et" (S8 in revise mode) and "Kaybedildi olarak kapat" (S7 close-lost mode).
  4. **"Kesinleşmeyi bekleyen siparişler"** (proforma, peşinat veya akreditif eksik) — `GET /api/quotes/awaiting-confirmation` → `items[]`. Row: customer, `wonTotal currency`, `wonTotalTons`, "{daysSinceWon} gün önce kazanıldı"; red badge "Gecikti" if `overdue`. Tap → S6 order section.
  5. **Manager only — "Onay bekleyen fiyatlar"**: one line "{N} teklif fiyat onayı bekliyor" + button "Onaylara git" (`GET /api/price-approvals?status=PENDING`, count only).
- **Empty (all sections empty):** illustration-free card "Bugün aranacak teklif yok. Yeni bir teklif mi var?" + primary "Yeni teklif". For a manager with no own quotes: "Size ait takip yok. Ekibin durumu için Raporlar'a bakın." + button "Raporlar".
- **Primary action:** floating "+ Yeni teklif" (phone: bottom-right above the tab bar; desktop: in the title row).
- **Acceptance criteria:**
  - [ ] Due follow-ups appear most overdue first, exactly as the API orders them; the app does not re-sort.
  - [ ] A quote due today and expiring in 2 days appears once, under "Aranacaklar".
  - [ ] After logging a follow-up from this screen, the row leaves or moves without a page reload.
  - [ ] A rep never sees a manager-only section.
  - [ ] A manager sees the 4-number "Bu ay" strip first; each number opens its report; a digest error hides only the strip.

### S4. Teklifler (list) — `/quotes`
- **Purpose:** "Açık tekliflerim neler?" (rep) / "Ekipte hangi teklifler var?" (manager).
- **Layout:** title "Teklifler" + primary "Yeni teklif". Below: search box "Müşteri veya teklif no ara", then status chips, then the list. Desktop: table with columns; phone: `ListRow` cards. Manager desktop: filter row (Satışçı, Ülke, Gönderim tarihi) above the chips; phone: button "Filtre" opens a `Sheet`.
- **REP:** `GET /api/quotes/my-open?status=&page=0&size=200`. Chips: "Tümü", "Taslak", "Gönderildi", "Pazarlıkta". Closed quotes are not available to reps here (gap G2); a line under the list says "Kazanılan ve kaçan teklifler için Raporlar'a bakın." linking to S12/S11.
- **MANAGER:** `GET /api/quotes/team?ownerId=&status=&countryCode=&sentFrom=&sentTo=&page=&size=50`. Chips: "Tümü", "Taslak", "Gönderildi", "Pazarlıkta", "Kazanıldı", "Kaybedildi", "Süresi doldu", "Teklif verilmedi". Filters: "Satışçı" (`RepPicker`, option "Benim tekliflerim" = own id first), "Ülke", "Gönderim tarihi" (from–to). Paging: "Daha fazla göster" loads the next page.
- **Search:** filters the loaded rows in the browser by customer name and quote number (case- and Turkish-accent-insensitive) until the backend has `q` (gap G3).
- **Columns / row fields (from `QuoteSummary`):** "Teklif no" (`quoteNo`/`revisionNo`), "Müşteri" (`customer.name`, country), "Satışçı" (manager only, `owner.fullName`, "(ayrıldı)" if not active), "Durum" (`StatusBadge`), "Tonaj" (`totalTons`, `tonsIncomplete`), "Tutar" (`quoteTotal` + `currency`), "Teslim" (`incoterm namedPlace` + "Navlun dahil" badge), "Geçerlilik" (`validUntil`, `daysLeft`), "Sonraki takip" (`nextFollowUpDate`, red if `daysOverdue > 0`).
- **Sort:** as the API returns (`validUntil` ascending, drafts last for the team list).
- **Empty:** rep "Açık teklifiniz yok." + "Yeni teklif"; with filters "Bu filtreyle teklif bulunamadı." + "Filtreleri temizle".
- **Acceptance criteria:**
  - [ ] Rows never show a total that adds two currencies; the list has no grand total.
  - [ ] A rep calling the page never triggers `/api/quotes/team`.
  - [ ] Filters are kept in the URL query (`/quotes?status=SENT&ownerId=…`) so the back button and a shared link restore them.
  - [ ] At 360 px every row shows customer, status, tons and total without horizontal scrolling.

### S5. Yeni teklif / Taslağı düzenle — `/quotes/new`, `/quotes/:id/edit`
- **Purpose:** record a quote that was sent by email or WhatsApp, in under 2 minutes on a phone. **Who:** everyone (owner is always the caller).
- **Layout:** one long form in cards (not a wizard), so nothing is hidden. Desktop: form left (max 760 px), "Son fiyatlar" panel right (320 px, sticky). Phone: one column; "Son fiyatlar" is a collapsible card under the lines. A sticky bottom bar holds the two buttons.
- **Card 1 "Müşteri":** search field "Müşteri ara (en az 2 harf)" → `GET /api/customers?q=` (debounce 300 ms, up to 20 results: name, country, segment). After a search with no exact pick, the link "+ Yeni müşteri ekle" opens S10 in a `Sheet` with the typed name prefilled; on success the new customer is selected.
  - When a customer is picked: `GET /api/quotes/prefill?customerId=` fills currency, Incoterm, place, advance %, balance method and payment note. Blue banner: "Son teklif {basedOnQuoteNo} bilgileriyle dolduruldu. Kontrol edin." (no banner when `basedOnQuoteNo` is null). Only empty fields are filled; nothing the user typed is overwritten.
- **Card 2 "Talep":** "Talep tarihi" (`inquiryReceivedAt`, default today, max today, min today−14; hint "Müşterinin talebi ne zaman geldi?"), "Talep nereden geldi?" (`source`, optional select), "Detay" (`sourceDetail`, e.g. fuar adı; shown only when a source is picked), "Önceki teklif no" (`relatedQuoteNo`, optional, placeholder "Q-2026-00031").
- **Card 3 "Kalemler"** (at least 1, at most 100; "+ Kalem ekle", "Kalemi sil" per line; a new line copies category, coating and unit from the line above). Per line:
  - "Ürün" (`productCategory`, required, select)
  - "Kaplama" (`coating`), "Tel çapı (mm)" (`diameterMm`), "Çinko (g/m²)" (`zincGsm`; shown for galvanised and PVC coating, because PVC is normally applied over galvanised wire), "Göz aralığı" (`aperture`, mesh/fence only, placeholder "50x50 mm"), "Panel / rulo ölçüsü" (`panelOrRollSize`, mesh/fence only, placeholder "2,0x3,0 m")
  - "Açıklama" (`specification`; hint "Yukarıdaki alanlar boşsa zorunlu. Örn. çekme dayanımı, bobin ağırlığı, PVC rengi"; placeholder "350–500 N/mm², 25 kg bobin, RAL 6005")
  - "Birim" (`unit`, chips ton / kg / rulo / adet / m²), "Miktar" (`quantity`), "Birim fiyat ({currency}/{unit})" (`unitPrice`)
  - "Bir {unit} kaç kg?" (`unitWeightKg`; only for rulo, adet, m²; hint "Boş bırakırsanız tonaj hesaplanamaz.")
  - "Ergitme ve döküm ülkesi" (`meltCountry`, under "Diğer bilgiler" toggle; hint shown for EU customers "AB müşterilerinde istenebilir")
  - Read-only after save (from the response line): "Tahmini ton" (`estimatedTons` or "ağırlık bilinmiyor"), "Tutar" (`lineTotal`), and the price check: "Ton fiyatı {pricePerTon}", "Liste {listPricePerTon}", "İskonto %{discountPct}", red badge "Taban fiyatın altında" if `belowFloor`, grey "Fiyat kontrolü yapılmadı (navlun dahil)" if `listCheckSkipped = FREIGHT_INCLUDED`.
  - The app shows no totals before the draft is saved; after any save the totals come from the response (`quoteTotal`, `totalTons`, `containerEstimate`). **The UI never calculates them.**
- **Card 4 "Teslim ve ödeme":** "Para birimi" (`currency` chips USD / EUR / TL; TL only for TR customers, otherwise hidden with hint "Yurt dışı müşteride TL kullanılamaz"), "Teslim şekli" (`incoterm`, select), "Teslim yeri" (`namedPlace`, required; default from `GET /api/quotes/defaults` → `defaultPlaces[incoterm]` when empty, e.g. EXW "Plant gate"), "Navlun geçerlilik tarihi" (`freightValidUntil`; only for freight-included terms), "Peşinat (%)" (`advancePercent`, 0–100), "Bakiye ödeme şekli" (`balanceMethod`; hidden and cleared when peşinat = 100), "Ödeme notu" (`paymentNote`, placeholder "Konşimentodan 90 gün vadeli L/C"), "Termin (hafta)" two inputs "en az" / "en çok" (`leadTimeWeeksMin`, `leadTimeWeeksMax`), "Not" (`note`).
- **Card 5 "Gönderim":** "Müşteriye gönderdiğiniz tarih" (`sentAt`, default today, min today−7, max today), "Geçerlilik (gün)" (`validityDays`, default `defaultValidityDays` from defaults, 1–30) — the app shows "Son geçerlilik tarihi" only after the backend returns `validUntil`; "İlk takip tarihi" (`nextFollowUpDate`, optional, hint "Boş bırakırsanız {followUpBusinessDays} iş günü sonrası atanır.").
- **Buttons:** primary **"Kaydet ve gönderildi işaretle"**: `POST /api/quotes` (or `PUT /api/quotes/{id}` with `version`) with the Card 1–4 fields, then `POST /api/quotes/{id}/send` `{sentAt, validityDays, nextFollowUpDate}`, then go to S6 with toast "Teklif kaydedildi. Takip tarihi: {nextFollowUpDate}." Secondary **"Taslak olarak kaydet"** (create/update only, stays on the form, toast "Taslak kaydedildi."). Ghost "Vazgeç".
- **Below-floor flow:** if send returns 409 `PRICE_APPROVAL_REQUIRED`, the draft is already saved; open the "Fiyat onayı iste" `Sheet`: shows the lines in `details.lineNos` with their price per ton and floor; fields "Neden bu fiyat?" (`reason`, required, placeholder "Müşteri Çin menşeli 585 USD/t teklif almış") and "Rakip bilgisi" (`competitorInfo`, optional). `POST /api/quotes/{id}/price-approval` → toast "Onay isteği müdüre gönderildi." and go to S6 (status DRAFT, amber banner "Fiyat onayı bekleniyor").
- **Leaving with unsaved input:** browser confirm "Kaydedilmemiş bilgiler var. Sayfadan çıkılsın mı?"; the form is also kept in `sessionStorage` until saved.
- **Last prices panel "Son fiyatlar"** (when a customer and a line category are known): `GET /api/quotes/price-history?customerId=&category=` → three short lists "Son teklifler" (`quoted[]`), "Kazanılanlar" (`won[]`), "Müşterinin hedef fiyatları" (`target[]`): `date · quoteNo · pricePerTon currency/t · incoterm`; then "Ülke ortalaması (son {medianWindowDays} gün)": `countryMedians[]` as "{medianPricePerTon} {currency}/t · {incotermGroup} · {n} teklif". Empty: "Bu müşteriye bu üründe daha önce fiyat verilmemiş."
- **Validation errors:** `VALIDATION_ERROR` field keys like `lines[0].unitPrice` map to the matching line field.
- **Acceptance criteria:**
  - [ ] A rep can pick a customer, add one TON line, accept the prefilled terms and press "Kaydet ve gönderildi işaretle" in under 2 minutes at 360 px.
  - [ ] Picking a customer with an earlier quote fills currency, Incoterm, place and payment terms and shows the "Son teklif … ile dolduruldu" banner; typed values are not overwritten.
  - [ ] Peşinat 100 hides and clears "Bakiye ödeme şekli".
  - [ ] Choosing CIF shows "Navlun geçerlilik tarihi"; choosing FOB hides and clears it.
  - [ ] A ROLL line without weight saves and shows "ağırlık bilinmiyor" and "≥" on the total.
  - [ ] A 409 `PRICE_APPROVAL_REQUIRED` keeps the draft, opens the approval sheet and never loses typed data.
  - [ ] A network failure during save keeps the whole form filled and shows "Bağlantı kurulamadı." with "Tekrar dene".
  - [ ] No total, ton or price per ton is calculated in the browser.

### S6. Teklif detayı — `/quotes/:id`
- **Purpose:** "Bu teklifte durum ne, sırada ne var?" **Who:** owner; manager (read + allowed actions).
- **API:** `GET /api/quotes/{id}` (`QuoteDetail`).
- **Layout desktop:** header row (customer name large, country, `StatusBadge`, quote no, owner); under it three KPI tiles "Tutar" (`quoteTotal currency`, "KDV hariç" for TL), "Tonaj" (`totalTons`, "≥" rule), "Konteyner" (`containerEstimate`). Two columns below: left (2/3) "Kalemler", "Teslim ve ödeme", "Sipariş" (WON only); right (1/3) "Geçmiş" (activity timeline), "Revizyonlar", "Ülke ve gümrük bilgisi". **Phone:** single column in the same order, timeline last; the primary action is a sticky bottom button above the tab bar.
- **Header meta:** "Gönderildi {sentAt}", "Geçerlilik {validUntil} ({daysLeft} gün kaldı / süresi doldu)", "Sonraki takip {nextFollowUpDate}" (red if past), badges "Navlun dahil", "Navlun süresi doldu" (`freightExpired`), "Fiyat listesi değişti" (`priceListChanged`, amber).
- **Warnings:** `warnings[]` as amber banners: `TRADE_MEASURE` "Bu ülke ve ürün için gümrük önlemi var: {measure name}" (from `tradeMeasures[]`), `MELT_COUNTRY_MISSING` "AB müşterisi: kalemlerde ergitme ve döküm ülkesi girilmemiş."
- **Kalemler:** per line "{lineNo}. {Ürün} {Kaplama} {çap} mm {göz} {ölçü}" + `specification` (the coating word is left out when it repeats the product name, so "Galvaniz tel 2,50 mm", not "Galvaniz tel Galvanizli 2,50 mm"; zinc shows as "Çinko {zincGsm} g/m²"); "Miktar" `quantity unit`; "Birim fiyat" `unitPrice currency/unit`; "Ton" `estimatedTons`; "Tutar" `lineTotal`; "Ton fiyatı" `pricePerTon` with list/floor/discount and the badges of S5. WON adds "Kazanılan miktar" `wonQuantity`, "Kazanılan tutar" `wonValue`, "Anlaşılan fiyat" `finalUnitPrice`.
- **Teslim ve ödeme:** "{incoterm} {namedPlace}", "Navlun geçerlilik" `freightValidUntil`, "Ödeme" "%{advancePercent} peşin, kalanı {balanceMethod}" (or "%100 peşin"), `paymentNote`, "Termin" "{min}–{max} hafta" (or "{n} hafta"), "Talep tarihi" `inquiryReceivedAt`, "Kaynak" `source` / `sourceDetail`, "Not" `note`.
- **Sonuç** (closed quotes): WON "Kazanıldı {wonAt}: {wonTotal currency}, {wonTotalTons}", "Sipariş ref." `orderReference`; LOST "Kaybedildi {missedAt}: {lostReason}" + `lostNote`, "Rakip: {competitorOrigin}, {competitorPrice currency}/t"; NOT_QUOTED "Teklif verilmedi: {notQuotedReason}" + `notQuotedNote`.
- **Sipariş** (WON, from `order`): `StatusBadge` of `orderStatus`; fields "Proforma no" (`piNo`), "Proforma tarihi" (`piDate`), "Peşinatın geldiği tarih" (`advanceReceivedAt`, shown when `advanceRequired`), "Akreditifin geldiği tarih" (`lcReceivedAt`, shown when `lcRequired`); dates max today. Button "Sipariş bilgisini kaydet" → `PATCH /api/quotes/{id}/order` (only changed fields). Text under it: "Gerekli tarihler girilince sipariş kesinleşir." Secondary "Siparişi iptal et" → `Sheet` "İptal nedeni" (`reason`, required) + "Açıklama" (`note`, required for Diğer) → `POST /api/quotes/{id}/order/cancel`. CANCELLED shows "İptal edildi {cancelledAt}: {cancelReason}" read-only.
- **Geçmiş:** `activities[]` newest first: icon by type, "{userName or Sistem} · {createdAt}", text: FOLLOW_UP "{channel}: {outcome}" + note + target prices ("Hedef fiyat {lineNo}. kalem: {targetPrice}"); STATUS_CHANGE "{fromStatus} → {toStatus}"; REVISION, REASSIGN, SYSTEM with `note`.
- **Revizyonlar:** `revisions[]` as links "R1 · Eski revizyon"; `relatedTo` "Önceki teklif: {quoteNo}"; `relatedBy[]` "Sonraki teklifler: …".
- **Ülke ve gümrük bilgisi:** `countryRule.requiredDocuments[]` as a bullet list, `countryRule.notes`; `tradeMeasures[]` "{name} – {status}, {dutyRate}". Hidden when empty.
- **Actions** (shown only when allowed; owner = `owner.id` is the current user):

| Status | Owner | Manager (not owner) |
|---|---|---|
| DRAFT | primary "Gönderildi işaretle" (opens Card 5 of S5 as a `Sheet`, `POST /send`), "Düzenle" (S5), "Teklif vermedik" (`Sheet`: reason + note, `POST /not-quoted`), "Taslağı sil" (confirm "Taslak silinsin mi? Geri alınamaz.", `DELETE /api/quotes/{id}`) | "Teklif vermedik", "Kopyala" |
| SENT, NEGOTIATING | primary **"Takip gir"** (S7), "Revize et" (S8), "Kopyala" | "Kopyala" |
| EXPIRED | primary "Kaybedildi olarak kapat" (S7 close-lost), "Revize et", "Kopyala" | "Kopyala" |
| WON | "Sipariş" section, "Kopyala" | "Sipariş" section, "Kopyala" |
| LOST, NOT_QUOTED, SUPERSEDED | "Kopyala" | "Kopyala" |

  - "Kopyala" → `POST /api/quotes/{id}/duplicate` → open the new draft in S5 with toast "Teklif kopyalandı. Yeni taslak: {quoteNo}."
  - Below-floor DRAFT of a rep with no pending request: amber banner "Bazı fiyatlar taban fiyatın altında. Göndermek için müdür onayı gerekir." + "Fiyat onayı iste" (sheet from S5). With a pending request: "Fiyat onayı bekleniyor." (`GET /api/price-approvals` filtered by `quoteId` client-side.) Rejected: red banner with `decisionNote`.
- **Acceptance criteria:**
  - [ ] Every action in the table appears only for the listed status and role; nothing is shown disabled.
  - [ ] A WON quote with 30 % advance and L/C at sight shows both received-date fields; with 100 % advance only "Peşinatın geldiği tarih".
  - [ ] A SYSTEM activity shows "Sistem" as the actor.
  - [ ] A 404 shows "Bu kayıt bulunamadı ya da size ait değil."
  - [ ] TL totals show "KDV hariç".

### S7. Takip gir (log follow-up / close as lost) — `Sheet` over S3 or S6
- **Purpose:** record one customer contact in one step. **Who:** owner.
- **Layout:** `Sheet` titled "Takip gir – {customer}"; the quote total and tons as a one-line summary on top.
- **Fields:**
  - "Nasıl görüştünüz?" (`channel`, chips E-posta / Telefon / WhatsApp / Ziyaret / Diğer; required; remembers the user's last choice in `localStorage`)
  - "Sonuç ne?" (`outcome`, six big chips, required). Labels from 2.4. "Kabul etti (kazanıldı)" is blue, "Reddetti (kaybedildi)" red.
  - "Not" (`note`, optional, 1000)
  - For Cevap yok / Düşünüyor / Karşı teklif / Soru sordu: "Bir sonraki takip" (`nextFollowUpDate`, required) with quick chips "Yarın", "3 gün sonra", "1 hafta sonra" (calendar days; a chip after `validUntil` is replaced by "Geçerlilik sonu ({validUntil})"); date input min today, max `validUntil`.
  - Karşı teklif: per line "Müşterinin hedef fiyatı ({currency}/{unit})" (`targetPrices[]`, optional).
  - Kabul etti: per line "Kazanılan miktar" (`wonQuantities[]`, prefilled with the quoted quantity, hint "Tamamı alınmadıysa düşürün") and "Anlaşılan birim fiyat" (`finalUnitPrices[]`, optional, hint "Fiyat pazarlıkla düştüyse yazın"); "Sipariş referansı" (`orderReference`, optional). Only changed lines are sent.
  - Reddetti and close-lost: "Neden kaybettik?" (`lostReason`, required for Reddetti; close-lost defaults to "Müşteri cevap vermedi"), "Açıklama" (`lostNote`, required for Diğer), and only for Fiyat / Rakip: "Rakip menşei" (`competitorOrigin`) and "Rakip fiyatı ({currency}/ton)" (`competitorPrice`); only for Gümrük önlemi: "Hangi önlem?" (`tradeMeasureId`, from `GET /api/trade-measures?active=true`).
- **API:** `POST /api/quotes/{id}/follow-ups` (`FollowUpRequest`); close-lost: `POST /api/quotes/{id}/close-lost` (`CloseLostRequest`). Response: `QuoteDetail`; the caller screen updates from it.
- **Primary button:** "Kaydet". Toast: "Takip kaydedildi. Sonraki takip: {date}." / "Tebrikler, teklif kazanıldı." / "Teklif kaybedildi olarak kapatıldı."
- **Acceptance criteria:**
  - [ ] Choosing "Kabul etti" hides the next follow-up date and shows the won quantities prefilled; "Reddetti" requires a reason.
  - [ ] Competitor fields appear only for "Fiyat yüksek bulundu" and "Rakip aldı" and are cleared when the reason changes.
  - [ ] A 409 `INVALID_STATUS_TRANSITION` closes nothing and shows the 2.6 text with "Yenile".
  - [ ] The whole sheet works with one thumb at 360 px (chips ≥ 44 px, primary button sticky at the bottom).

### S8. Revize et — `/quotes/:id/revise`
- **Purpose:** send the customer a new price or terms on the same quote number. **Who:** owner (see Assumption 11).
- **Layout:** the S5 form, preloaded from `GET /api/quotes/{id}` (lines, terms, relatedQuoteNo), with Card 1 read-only (customer is fixed) and Card 2 hidden except "Önceki teklif no". Title "Revize et – {quoteNo} / R{revisionNo+1}". Card 5 "Gönderim" defaults sentAt today and validity from defaults.
- **API:** `POST /api/quotes/{id}/revise` (`ReviseRequest`: full quote fields + lines + send fields) → `QuoteDetail` of the new revision; go to it with toast "Revizyon R{n} gönderildi olarak kaydedildi." 409 `PRICE_APPROVAL_REQUIRED` → approval sheet on the **current** quote (the revision is not created; text: "Onay gelince revizyonu tekrar gönderin.").
- **Acceptance criteria:**
  - [ ] The form opens with every line and term of the current revision; nothing the user did not change is altered.
  - [ ] An EXPIRED quote older than 30 days after validity shows the 409 text from 2.6 and offers "Kopyala" instead.

### S9. Müşteriler (list) — `/customers`
- **Purpose:** find a customer fast. **Who:** everyone (rep: own customers only).
- **Layout:** title "Müşteriler" + primary "Yeni müşteri". A large search box with autofocus: "Müşteri adı yazın (en az 2 harf)". Results as rows (desktop: table). 
- **API:** `GET /api/customers?q=` (debounce 300 ms, min 2 characters, up to 20 results). Owner name for the manager: `ownerId` → `GET /api/users/options?includeInactive=true`.
- **Row fields:** "Firma" (`name`), "Ülke" (`countryCode` → name), "Segment" (`segment`), "Grup" (`groupName`), "Satışçı" (manager only).
- **States:** before typing: "Aradığınız müşterinin adından en az 2 harf yazın." (gap G4: no browse list); no result: "“{q}” ile eşleşen müşteri yok." + "Yeni müşteri ekle" (prefills the name); 20 results: "İlk 20 sonuç gösteriliyor. Aramayı daraltın."
- **Acceptance criteria:**
  - [ ] "demir as" finds "Demir A.Ş." (the backend normalises; the app sends the text as typed).
  - [ ] The search term stays in the URL (`/customers?q=…`).

### S10. Müşteri detayı / Yeni müşteri / Düzenle — `/customers/:id`, `/customers/new`, `/customers/:id/edit`
- **Detail purpose:** "Bu müşteri kim, kiminle konuşuyoruz, ne teklif verdik?"
- **Detail layout:** header (name, country, segment, group, satışçı for manager), primary "Yeni teklif" (opens S5 with the customer picked), secondary "Düzenle". Cards: "Kişiler", "Teklifler", "Son fiyatlar". Desktop: two columns (Kişiler + Son fiyatlar right). Phone: stacked.
- **API:** `GET /api/customers/{id}`; `GET /api/customers/{id}/contacts`.
- **Kişiler:** per contact: name, role, "Ana kişi" badge (`primary`), phone (tap to call, `tel:`), WhatsApp link (`https://wa.me/{digits}`) when `whatsApp`, e-mail (`mailto:`), language. Actions "Kişi ekle", "Düzenle", "Sil" (confirm). Contact form fields: "Ad soyad" (`name`, required), "Görevi" (`role`), "E-posta", "Telefon", "WhatsApp kullanıyor" (checkbox), "Dil" (`language`, e.g. "EN", "DE"), "Ana kişi" (checkbox). API: `POST /api/customers/{id}/contacts`, `PUT /api/customers/{id}/contacts/{contactId}` (with `version`), `DELETE …`. Legacy fields (`contactName`, `contactEmail`, `contactPhone`) are shown as one extra row marked "(eski kayıt)" only when there is no contact.
- **Teklifler:** the customer's quotes, newest first: quote no, status, total, tons, sent date. **Needs gap G1** (`customerId` filter). Until G1 exists, the card shows only "Bu müşteriye yeni teklif" and the "Son fiyatlar" card.
- **Son fiyatlar:** price-history panel of S5, with a category selector (default the category of the last quote, else Galvaniz tel).
- **New / edit form fields:** "Firma adı" (`name`, required, 200), "Ülke" (`countryCode`, required, searchable select of Turkish country names), "Segment" (`segment`; on edit it cannot be emptied once set, hint "Segment boşaltılamaz, değiştirilebilir."), "Grup / holding" (`groupName`), "Müşteri nereden geldi?" (`source`, create only), "Detay" (`sourceDetail`). On create only, an optional card "İlk ilgili kişi" (Ad soyad, E-posta, Telefon) creates a primary contact with `POST /contacts` right after the customer is created.
- **API:** create `POST /api/customers`; edit `PATCH /api/customers/{id}` with `version` (only changed fields).
- **Errors:** `DUPLICATE_CUSTOMER` variants and `CUSTOMER_HAS_OPEN_TRY_QUOTES` from 2.6.
- **Acceptance criteria:**
  - [ ] Creating "Acme GmbH" in DE when "ACME" exists for the same rep shows "Bu müşteri zaten kayıtlı." with a button to open it.
  - [ ] When another rep owns it, the message names that rep and shows no link.
  - [ ] Created from S5, the new customer is selected in the quote form and the typed quote data is still there.
  - [ ] A phone number is a tappable call link on a phone.

### S11–S18. Raporlar (hub) — `/reports`
- **Purpose:** "Ne kazandık, ne kaçırdık, kim ne yapıyor?" **Who:** everyone; a rep sees own figures only (the backend scopes), never other reps or team totals.
- **Layout:** title "Raporlar". A list of big cards (desktop: 2-column grid; phone: one column). Each card: report name, the question it answers in plain words, and an arrow. No numbers on the hub (one screen, one job; avoids 8 API calls).
- **Order (by value to the owner)** and per-role visibility:

| # | Card title | Question on the card | Route | API | CSV |
|---|---|---|---|---|---|
| 1 | Haftalık özet | "Geçen hafta ne oldu?" | `/reports/weekly` | `GET /api/reports/weekly-digest?weekStart=` | — |
| 2 | Kaçan satışlar | "Ne kaçırdık, neden?" | `/reports/missed` | `GET /api/reports/missed` | yes |
| 3 | Kazanılan satışlar | "Ne kazandık, kime, ne fiyata?" | `/reports/won` | `GET /api/reports/won` | yes |
| 4 | Hedef durumu | "Hedefe ne kadar yakınız?" | `/reports/targets` | `GET /api/reports/target-attainment` | — |
| 5 | Satışçı performansı | "Kim ne kadar teklif verdi, kazandı?" (rep: "Benim performansım") | `/reports/reps` | `GET /api/reports/rep-performance` | — |
| 6 | Açık teklifler | "Şu an masada ne var?" | `/reports/pipeline` | `GET /api/reports/open-pipeline` | — |
| 7 | Takip disiplini | "Teklifler zamanında aranıyor mu?" | `/reports/follow-up` | `GET /api/reports/follow-up` | — |
| 8 | Tekrar sipariş radarı | "Hangi müşterinin siparişi gecikti?" | `/reports/reorder` | `GET /api/reports/reorder-radar` | yes |

- **Shared report layout:** title + question; filter row: `PeriodPicker` (default "Bu ay"), `RepPicker` (manager only, "Tüm satışçılar"), report-specific filters behind "Diğer filtreler" on phone; KPI tiles row (2 per row on phone, 4 on desktop); one bar block; one list/table; `CsvButton` at the top right where the API supports it. Footnote: "Her rakam kendi tarihine göre sayılır: gönderilen gönderim tarihine, kazanılan kazanma tarihine göre." and "Tutarlar para birimine göre ayrı gösterilir."
- **Shared states:** loading skeleton tiles; empty "Bu dönemde kayıt yok. Başka bir dönem seçin."; error per 2.5. A rep passing another `repId` (403) cannot happen because the picker is hidden.
- **Acceptance criteria (all reports):**
  - [ ] No money figure ever adds two currencies; every money KPI shows one line per currency.
  - [ ] Every incomplete ton total shows "≥".
  - [ ] Every win rate under 5 decided quotes shows "—" with the hint.
  - [ ] The CSV button downloads the same filters as the screen, and Turkish characters open correctly in Excel.
  - [ ] Filters live in the URL query.

#### S11. Haftalık özet — `/reports/weekly`
- Week picker "Önceki hafta" / "Sonraki hafta" arrows around "{weekStart}–{weekEnd}" (default the last completed week).
- **Manager (`audience = MANAGER`):** three KPI groups "Gönderilen", "Kazanılan", "Kaçan" from `week.{sent, won, missed}`: count, tons, value per currency; under each the comparison "Önceki hafta: {previousWeek…}" and "Geçen yıl aynı hafta: {sameWeekLastYear…}" in small text (tons only, with ▲/▼ and the word "arttı"/"azaldı"). Then cards: "Açık teklifler" (`openPipeline`), "Bu hafta süresi dolacaklar" (`expiringThisWeek[]`: customer, rep, validUntil, tons, value), "Geciken takipler" (`overdueFollowUps[]`: rep, count, median days), "En büyük 5 açık teklif" (`topOpenDeals[]`), "Kesinleşmeyi bekleyen siparişler" (`wonNotConfirmed[]`), "Siparişi geciken müşteriler" (`lateReorders[]`), "Onay bekleyen fiyatlar" (`pendingPriceApprovals[]`, link to S19). Rows link to the quote or customer.
- **Rep:** only the four lists the API returns (non-null): overdue follow-ups, expiring this week, late reorders, won not confirmed.
- [ ] Sections that are `null` for the role are not rendered; empty lists show "Yok".

#### S12. Kaçan satışlar — `/reports/missed`
- Filters: period, rep (manager), "Durum" (Tümü / Kaybedildi / Süresi doldu), "Neden" (LostReason), "Para birimi", "Ülke", "Ürün".
- **KPI tiles** (`summary`): "Kaçan teklif" (`missed.count`, sub "{lost.count} kaybedildi · {expired.count} süresi doldu"), "Kaçan tonaj" (`missed.tons`), "Kaçan tutar" (`missed.value[]`, one line per currency), "Hâlâ kurtarılabilir" (`recoverable`, amber, sub "son 30 günde süresi doldu, revize edilebilir"). Small line under the tiles: "{withoutFollowUp} teklif hiç aranmadan kaçtı · {expiredNotClosed} teklifte neden girilmedi · {requoted} tekrar teklif verildi (sayılmadı)".
- **Bar block "Neden kaybettik?"** (`reasons[]`, as returned, largest first): label (2.4), bar width = count / max count, value "{count} teklif · {tons} t"; our-side reasons (`ourSide`) get the tag "bizden kaynaklı".
- **List** (`list.items`, paged 50, "Daha fazla göster"): "Tarih" (`missedAt`), "Müşteri" (+ country), "Satışçı" (manager), "Durum", "Neden" (+ "tekrar teklif verildi" tag if `requoted`), "Rakip" (`competitorOrigin`, `competitorPrice currency/t`), "Ton", "Tutar" (`value currency`). Row → S6. EXPIRED rows of the user's own quotes have the row button "Kaybedildi olarak kapat".
- CSV: `GET /api/reports/missed?…&format=csv` → `missed.csv`.
- [ ] The tiles, bars and list match the same filters; changing a filter reloads all three.

#### S13. Kazanılan satışlar — `/reports/won`
- Filters: period, rep, "Ülke", "Ürün", "Para birimi", "Teslim şekli", "Sadece kısmi kazanılanlar" (`partialOnly`).
- KPI tiles (`summary`): "Kazanılan teklif" (`won.count`), "Kazanılan tonaj" (`won.tons`), "Kazanılan tutar" (`won.value[]`), "Sipariş kesinleşen" (`confirmed.count`, `confirmed.tons`); small line "{partialWinCount} kısmi kazanç, eksik kalan {partialShortfall.tons} t · {cancelled.count} sipariş iptal".
- Bar block "Aylara göre kazanılan ton" (`buckets[]`: bucket label, tons; blue). Table "Ülkelere göre" (`countries[]`). Table "Ortalama ton fiyatı" (`pricePerTon[]`: ürün, para birimi, `pricePerTon`, n).
- List (`list.items`): "Tarih" `wonAt`, "Müşteri", "Satışçı", "Ton" `wonTons`, "Tutar" `wonValue currency`, "Teslim" `incoterm namedPlace`, "Ödeme", "Termin", "Sipariş ref." `orderReference`, "Kısmi" tag. CSV `format=csv` → `won.csv`.

#### S14. Hedef durumu — `/reports/targets`
- Granularity chips "Ay" / "Çeyrek" / "Yıl" (default Ay). Overall row first (manager), then one card per rep (rep: own card only).
- Per card: "Ton hedefi" progress bar `period.won.tons` vs `period.target.tons` with `tonsAttainment` as "%80" (bar blue up to 100 %, label "Hedefin %80'i"); value attainment per currency from `valueAttainment[]` ("USD: 1.200.000 / 1.500.000 · %80"); "Kesinleşen ton" `period.confirmed.tons`; "Yılbaşından beri" `ytd.tonsAttainment`; for the current month "Bu hızla ay sonu: {runRate.projectedTons} t (%{projectedAttainment})". No target → "Bu dönem için hedef girilmemiş."

#### S15. Satışçı performansı — `/reports/reps`
- Granularity "Hafta" / "Ay" / "Yıl" (default Ay). Manager: table, one row per rep (`reps[]`), columns "Satışçı", "Gönderilen" (count, tons), "Takip sayısı" (`followUpsLogged`), "Kazanılan" (count, tons, value per currency), "Kaçan" (count, tons), "Kazanma oranı" (`rates.winRate`), "Ortalama kazanma süresi" (`rates.medianDaysToWin` gün). Phone: one card per rep with the same fields. Bar block "Kazanılan ton" per rep (manager only). Rep: four KPI tiles for own `overall` (Gönderilen, Kazanılan ton, Kazanma oranı, Takip sayısı) and the per-bucket table of own `buckets[]`.

#### S16. Açık teklifler — `/reports/pipeline`
- Snapshot ("{asOf} itibarıyla"). Filters: rep, "Ülke", "Ürün", "Para birimi". KPI tiles: "Açık teklif" (`openCount`, sub "{SENT} gönderildi · {NEGOTIATING} pazarlıkta"), "Açık tonaj" (`openTons`, "≥" when `tonsIncomplete`), "Açık tutar" (`openValue[]`), "3 gün içinde süresi dolacak" (`expiringSoonCount`, amber), "Takibi geciken" (`followUpOverdueCount`, red), "Navlun süresi dolan" (`freightExpiredCount`). Bars "Teklif yaşı" (`ageBuckets`: 0–3, 4–7, 8–14, 15–30, 30+ gün) and "Ürüne göre ton" (`tonsByCategory[]`). Footer "{draftCount} taslak sayılmadı." Each tile links to S4 with the matching filter (gap G9: no list in this report).

#### S17. Takip disiplini — `/reports/follow-up`
- Manager table / rep card per `reps[]`: "Şu an geciken takip" (`overdueNow.count`, "ortalama {medianDaysOverdue} gün"), "Girilen takip" (`followUpsLogged.total`, split by channel as small text), "İlk takibe kadar geçen iş günü" (`medianBusinessDaysToFirstFollowUp.median`, n), "Hiç aranmadan süresi dolan" (`expiredWithoutContact.count` / `percent` — red when above 0), "Sonuçlanan teklif başına takip" (`followUpsPerDecidedQuote`). Granularity chips Gün / Hafta / Ay.

#### S18. Tekrar sipariş radarı — `/reports/reorder`
- Snapshot. Filters: rep, "Ülke", "Segment", "Ürün". Count chips from `counts` that also filter the list: "Gecikti" (red), "Sezonu geçiyor" (amber), "Uykuda" (grey), "Zamanında" (blue), "Düzensiz". Line: "Tekrar alan müşteri oranı: %{repeatRate.rate} ({repeatCustomers}/{customersWithWin})".
- List (`items[]`): "Müşteri" (+ country, segment), "Satışçı" (manager), "Durum", "Son sipariş" `lastWonAt`, "Beklenen sipariş" `expectedNextOrder` ("{daysLate} gün gecikti" red), "Son 12 ay" "{winsLast12Months} sipariş · {wonTonsLast12Months} t", "Açık teklif var" tag (`hasOpenQuote`). Row → S10. CSV → `reorder-radar.csv`.

### S19. Fiyat onayları — `/approvals` (manager only)
- **Purpose:** "Hangi fiyatları onaylamam gerekiyor?" **Who:** MANAGER (route guarded; a rep opening it is sent to `/today`).
- **Layout:** chips "Bekleyen" (default) / "Onaylanan" / "Reddedilen". One card per request (desktop: max 900 px column). Card: customer name, quote no (link to S6), "{requestedByName} · {createdAt}", the reason in a quote block ("Neden: …"), "Rakip bilgisi: …", and a line table: "Kalem", "Teklif edilen" (`pricePerTon`), "Liste" (`listPricePerTon`), "Taban" (`floorPricePerTon`), "İskonto" (`discountPct`, red). Currency and quote tons/total come from `GET /api/quotes/{quoteId}` per card (gap G5), shown as "Toplam {quoteTotal currency} · {totalTons}".
- **API:** `GET /api/price-approvals?status=PENDING|APPROVED|REJECTED`; `POST /api/price-approvals/{id}/approve` `{note}`; `POST /api/price-approvals/{id}/reject` `{note}`.
- **Actions:** primary "Onayla" (optional "Not" in a small sheet; one tap + "Onayla" confirms), danger-outline "Reddet" (sheet, "Neden reddediyorsunuz?" required). After a decision the card leaves the list with toast "Onaylandı. Satışçı teklifi gönderebilir." / "Reddedildi."
- Decided cards show "{decidedByName} · {decidedAt}: {decisionNote}".
- **Empty:** "Bekleyen fiyat onayı yok."
- **Acceptance criteria:**
  - [ ] The nav badge equals the number of PENDING requests and drops after a decision.
  - [ ] Reject cannot be sent without a note.
  - [ ] Each card shows the currency of the prices.

### S20. Hesabım — `/account`
- Name, e-mail, role (2.4). Buttons "Şifre değiştir" (S2, not forced), "Çıkış yap" (`POST /api/auth/logout` with the refresh token, then delete it even if the call fails). Manager: card "Yönetim" with the Phase 2 links (hidden until built).

---

## 4. Phase 2 (not detailed here)
- **Fiyat listesi:** base prices and extras (`/api/pricing/base`, `/api/pricing/extras`), manager edit, everyone read.
- **Gümrük önlemleri ve ülke kuralları:** `/api/trade-measures`, `/api/country-rules`.
- **Kullanıcılar:** list, add (temporary password once), edit, deactivate with reassign, reset password (`/api/users`).
- **Hedefler:** monthly targets per rep (`PUT /api/targets/{repId}/{yyyy-MM}`, `GET /api/targets`).
- **Ayarlar:** `GET /api/settings`, `PUT /api/settings/{key}`.
- **Talepler (leads):** list, create, convert to customer, discard, reassign (`/api/leads`, CSV).
- **Manager actions on quotes and customers:** reopen WON/LOST (`/reopen`), reassign a quote (`/reassign`), reassign a customer (`/api/customers/{id}/reassign`).
- **More reports:** R18 inquiry response, R19 lead source, R21 price discipline, R22 price map, R23 order confirmation (full report + CSV), R41 trade-measure exposure, manager summary (`/api/quotes/summary`).

---

## 5. Assumptions
1. The owner/boss uses a `MANAGER` account (there are only two roles); he gets the manager screens, starting on Bugün, which points him to Raporlar when he has no own quotes.
2. Reps use the web app in a phone browser until the Expo app exists; no offline mode in Phase 1.
3. "Expiring soon" on Bugün = validity ends in 0–3 days, the same window the backend uses for `expiringSoonCount` in R2.
4. Quick date chips in the follow-up sheet use calendar days; the backend still validates the date.
5. Report money in tiles and lists is rounded to whole units for reading; the quote detail shows 2 decimals.
6. `TRY` is displayed as "TL".
7. Country names come from a static Turkish ISO-3166 list in the frontend (display data, not a business rule).
8. The CSV button appears only where the API supports `format=csv` (won, missed, reorder radar; order-confirmation awaiting list is Phase 2).
9. The web app writes only to the new contact table; legacy contact fields on the customer are shown but not edited.
10. The last chosen follow-up channel is remembered per browser (`localStorage`) as a convenience.
11. Manager actions on another rep's quote are limited to what the backend allows for managers today (read, duplicate, not-quoted, order update); edit, send and follow-up are owner-only on the backend. The backend also lets a manager revise a rep's quote; the UI keeps "Revize et" owner-only in Phase 1 so the rep stays responsible for what the customer receives.

## 6. Gaps in the backend (for a later backend task)

> **Status 2026-11-12:** G1, G2, G3, G4, G6, G7, G10 and G12 were closed in commit `fabd697` (decision Q27). New API: `GET /api/quotes/mine?status=&customerId=&q=&page=&size=` (all own statuses, `QuotePage`); `customerId` and `q` on `/my-open` and `/team`; `GET /api/customers` without `q` lists customers in Turkish order (`page`, `size`, total in `X-Total-Count`), `ownerName` on every customer; `basedOnQuoteId` on prefill; `expiringSoon[]` on `/my-follow-ups`; `GET /api/me/badges` → `{dueFollowUps, pendingApprovals|null}`; `productSummary {category, specification, moreLines}` on quote summaries. The screens use these instead of the workarounds below. G5, G8, G9 and G11 stay open.
- **G1. No quotes per customer.** Neither `/my-open` nor `/team` accepts `customerId`, so the customer detail cannot list the customer's quotes. Proposal: `customerId` filter on both, and on G2.
- **G2. A rep cannot list own closed quotes.** `/my-open` covers DRAFT/SENT/NEGOTIATING only. Proposal: `GET /api/quotes/mine?status=&customerId=&q=` for all statuses.
- **G3. No text search on quote lists.** Proposal: `q` (quote number or customer name) on `/my-open`, `/team` and G2. Until then the app filters the loaded page.
- **G4. Customer list is search-only** (≥ 2 characters, 20 results, no paging, no "recent" or "all mine"), and `CustomerResponse` has `ownerId` but no owner name.
- **G5. `ApprovalResponse` has no currency, unit, product or quote total.** The approvals screen needs one extra `GET /api/quotes/{id}` per card. Proposal: add `currency`, `quoteTotal`, `totalTons` and per-line `productCategory`/`specification`.
- **G6. `PrefillResponse` has `basedOnQuoteNo` but no `basedOnQuoteId`,** so the form cannot link to or copy the lines of that quote.
- **G7. No "expiring soon" list for the rep.** The app filters `/my-open` by `daysLeft ≤ 3`, which repeats a backend threshold. Proposal: add `expiringSoon[]` to `/my-follow-ups`.
- **G8. CSV is missing on weekly digest, rep performance, follow-up, target attainment and open pipeline.** The boss may want them in Excel too.
- **G9. Open pipeline (R2) has no list;** the tiles link to the quotes list instead, whose filters do not cover "expiring soon" or "overdue".
- **G10. No count endpoint for badges** (due follow-ups, pending approvals); the app loads the full lists for a number.
- **G11. `VALIDATION_ERROR` field messages are English Bean Validation texts** and some business validations return a single generic message; the app cannot say exactly what is wrong in Turkish. Proposal: a machine-readable `reason` per field (e.g. `MAX_DECIMALS`, `OUT_OF_RANGE`, `REQUIRED_ON_SEND`).
- **G12. `QuoteSummary` has no product summary,** so list rows cannot say "Galvaniz tel 2,5 mm"; reps recognise quotes by product as much as by customer.

## 7. Acceptance criteria (Phase 1 as a whole)
- [ ] Every screen works at 360 px and 1440 px without horizontal page scrolling (wide tables scroll inside their card only).
- [ ] Body text is ≥ 16 px, every tap target ≥ 44 px, each screen has at most one primary button, colours pass WCAG AA.
- [ ] Navigation shows 4 items for a rep and 5 for a manager, as bottom tabs below 768 px and a sidebar from 768 px.
- [ ] All UI strings come from `src/i18n/tr.js`; no English text is visible to users.
- [ ] Money is always shown with its currency and never summed across currencies; incomplete tons always show "≥".
- [ ] The app never calculates totals, tons, prices per ton, win rates or statuses; it only formats API values.
- [ ] Every screen has its designed loading, empty and error state.
- [ ] A failed or rejected save never clears the form.
- [ ] Every error code in 2.6 shows its Turkish text.
- [ ] Manager-only screens and actions are not rendered for a rep.

## Domain review (2026-11-12)
**Changed (wording only, no business rules):**
- Product labels now use the names the market uses: "Punta kaynaklı hasır (panel)", "Kaynaklı rulo çit".
- Payment labels: "Görüldüğünde ödemeli akreditif (L/C)", "Vadeli akreditif (L/C)", "Açık hesap (sigortalı)".
- Lost reasons: "Miktar uymadı (asgari sipariş)", "Belge / uygunluk (sertifika, CBAM)". Source: "Acente / temsilci".
- "Sipariş onayı bekliyor" is now "Kesinleşme bekliyor" (also on Bugün and Haftalık özet). The old label could be read as "waiting for the manager's approval". The real wait is for the proforma, the advance or the L/C.
- "Ergime ülkesi" is now "Ergitme ve döküm ülkesi" (melt and pour).
- The zinc field also shows for PVC-coated wire, because PVC is put on over galvanised wire. The "Açıklama" hint now gives examples: tensile strength, coil weight, RAL colour.
- Line titles leave out the coating word when it repeats the product name.
- Prototype demo data: thinner wire was priced below thicker wire, so diameters were changed. The 1,2 mm CFR Jebel Ali quote was priced below the EXW list, so it was raised to 800 USD/t.

**Open points:**
1. The owner opens the app on Bugün and has to go to Raporlar to see numbers. He usually wants to see first: tons won this month vs target, open tons, pending approvals, and missed tons. A small KPI strip for managers on Bugün is worth considering.
2. The default place "Plant gate" is English text in a Turkish screen. Suggestion: "Merkez fabrika" (backend default, must be checked with the company).
3. Coating is single-select, so galvanised + PVC cannot be recorded exactly.
4. There are no fields for tensile strength (N/mm²), coil/spool weight or the EN standard; today they go in free text. Over time, CBAM emissions data and 3.1 certificate requests may need their own fields.
5. "Satışçı" is fine for internal use. Some teams prefer "Satış temsilcisi"; check with the company.
