# Web redesign: calm and flat (build spec)

Date: 2026-11-23. Branch: `feature/web-redesign`. Status: **approved direction (Q67–Q73), ready to build.**
Research: `docs/design/crm-ui-research.md`. Decisions: `docs/frontend-decisions.md` Q67–Q73, plus the build decisions Q74–Q86 added with this spec.

Problem: the web app has the right content, but it looks heavy. The dark sidebar, cards inside cards, several coloured badges per row, 16 px tables on desktop and about 250 px of filters above every list make reps and the boss see controls first and data second. About 5 quotes fit on a desktop screen. Bugün lists 864 rows and there is no global search.

Solution: keep every feature, rule, route, Turkish label, pagination and date field. Replace the **visual system** and three **screen patterns** (list, record, today). Model: Pipedrive. Borrowed patterns: Close's focus list (Bugün), HubSpot's three-part record page, Salesforce's stage bar, and Attio's flat look with a side panel. The look stays the company's own.

Who: sales reps (phone at fairs and customer visits, desktop in the office), the sales manager and the owner (`MANAGER`, desktop first).

---

## 0. What does not change

- Routes (`App.jsx`), roles, navigation items and their order (Bugün, Teklifler, Müşteriler, Raporlar, Onaylar for a manager), and the start screen `/today`.
- All business rules, API calls and error handling of `web-frontend.md` (S1–S20, sections 2.3–2.6) and `web-ux-improvements.md` (paging, `DateField`/`DateRangeField`, `lib/dateRules.js`, soft warnings, URL state). The UI still calculates nothing: no totals, tons, prices per ton, win rates or statuses.
- Every Turkish text that exists in `src/i18n/tr.js`, unless this spec replaces it. New texts are listed in section 10.
- Forms (S5 Yeni teklif, S8 Revize et, S10 customer form, all sheets) keep their fields, order, bounds and buttons. They only get the new tokens (section 1).
- Pagination (`Pagination`, `usePaging`, range line "51–100 / 3.719 kayıt"), sizes and URL keys (`page`, `size`, `sort`, `dir`, `q` and the filters).

---

## 1. Visual system

### 1.1 Design tokens (`src/styles/tokens.css`, replaces the current file)

Existing token names are kept where they exist, so old CSS keeps working during the migration. New names are marked **new**.

**Colours: brand and neutrals**
| Token | Value | Use |
|---|---|---|
| `--c-brand` | `#26418F` | primary button, active nav item text and icon, current step of the stage bar, selected page number |
| `--c-brand-hover` (**new**, replaces `--c-brand-dark`) | `#1F3678` | primary button hover |
| `--c-brand-tint` (**new**) | `#EEF2FA` | active nav item background, selected table row, completed stage step |
| `--c-accent` | `#2F80ED` | focus ring, inline text links inside sentences, neutral chart bars. **Not** used for names in tables |
| `--c-ink` | `#13213C` | all main text, names, numbers |
| `--c-muted` | `#50607A` | secondary text: country, quote no, meta, column headers (6.3:1 on white) |
| `--c-ink-3` (**new**) | `#6B7686` | placeholders, "—" (4.7:1 on white) |
| `--c-bg` | `#FFFFFF` (was `#F3F7FC`) | page background: the work area is white |
| `--c-canvas` (**new**) | `#F7F8FA` | sidebar, sticky table header, drawer and section bands, skeletons |
| `--c-surface` | `#FFFFFF` | drawers, popovers, sheets |
| `--c-line` | `#E6E8EC` (was `#D9E2EF`) | 1 px dividers between rows and sections |
| `--c-line-strong` (**new**) | `#D5D9E0` | secondary button border, table header bottom border, tab bar top border |
| `--c-input-border` (**new**) | `#8A93A1` | input, select and date field border (3.1:1, WCAG 1.4.11) |
| `--c-hover` (**new**) | `#F3F5F8` | row hover, ghost button hover, menu item hover |

**Colours: meaning** (the only colours with a meaning; each is always paired with a word or an icon)
| Token | Value | Meaning |
|---|---|---|
| `--c-success` (**new**) | `#1E7B45` | won (dot, text, ▲ good arrow) |
| `--c-success-soft` (**new**) | `#E8F5EE` | "Kaydedildi" line in the Sıradaki flow |
| `--c-danger` | `#D41920` | overdue, lost, missed (dot, text with ▲, ▼ bad arrow) |
| `--c-danger-ink` (**new**) | `#B3141A` | red text on `--c-danger-soft` |
| `--c-danger-soft` | `#FDECEC` | error banner, red warning line background |
| `--c-warn` | `#FFC83D` | amber dot and the warning icon fill only, never text |
| `--c-warn-ink` (**new**) | `#7A5300` | amber text ("Geçerlilik bugün bitiyor") |
| `--c-warn-soft` | `#FFF6DB` | warning line background |
| `--c-grey-dot` (**new**) | `#7A8599` | open and closed-neutral status dots (3.7:1) |
| `--c-grey-soft` | `#EEF0F3` | chart track, count pill background |

Removed meanings: blue no longer means "won" (Q25 is replaced by Q75). `--c-accent-soft` is no longer used for badges; keep the token until no CSS references it.

**Chart colours** (**new**)
| Token | Value | Series |
|---|---|---|
| `--chart-won` | `#2E9E5B` | won tons |
| `--chart-missed` | `#D41920` | missed tons |
| `--chart-open` | `#A3ACB9` | still open tons |
| `--chart-neutral` | `#2F80ED` | neutral bars (tons per country, per product, per rep) |
| `--chart-track` | `#EEF0F3` | empty part of a bar |
| `--chart-marker` | `#13213C` | target line on a progress bar |

**Type** (`--font`: `"Segoe UI", system-ui, -apple-system, Roboto, "Helvetica Neue", Arial, sans-serif`; no web font, decision Q74). Weights 400, 500 and 600 only (no 700/800). Every number (money, tons, dates, counts, quote numbers) uses `font-variant-numeric: tabular-nums` (class `.num`, and set on `table` globally).

| Token | Phone (< 768 px) | Desktop (≥ 768 px) | Use |
|---|---|---|---|
| `--fs-title` | 22 px / 28, 600 | 22 px / 28, 600 | page title ("Teklifler") |
| `--fs-record` (**new**) | 22 px / 28, 600 | 24 px / 32, 600 | record title (customer name on a record page) |
| `--fs-h2` | 17 px / 24, 600 | 15 px / 22, 600 | section heading ("Kalemler", "Gecikmiş") |
| `--fs-body` | 16 px / 24 | 14 px / 20 | rows, tables, drawer text, menus |
| `--fs-form` (**new**) | 16 px / 24 | 15 px / 22 | input text, labels, sheet body |
| `--fs-meta` (was `--fs-small`) | 14 px / 20 | 13 px / 18 | meta lines, column headers, hints, range line |
| `--fs-number` | 26 px / 32, 600 | 28 px / 34, 600 | big numbers (reports, record header) |
| `--fs-number-sm` (**new**) | 18 px / 24, 600 | 20 px / 26, 600 | secondary big numbers, per-currency lines |
| `--fs-tab` (**new**) | 12 px / 16, 600 | — | bottom tab labels only |

Keep `--fs-small` as an alias of `--fs-meta` until it is unused.

**Sizes, spacing, radius, borders, shadows**
| Token | Value |
|---|---|
| `--sp-1` … `--sp-7` | 4, 8, 12, 16, 24, 32, 48 px |
| `--gutter` (**new**) | 16 px phone, 32 px desktop (page side padding) |
| `--h-control` (**new**) | 36 px desktop; 44 px phone and `(pointer: coarse)` (buttons, inputs in toolbars, tabs) |
| `--h-control-sm` (**new**) | 32 px desktop; 44 px phone and `(pointer: coarse)` (row actions, page numbers) |
| `--h-input` (**new**) | 40 px desktop forms; 48 px phone |
| `--h-row` (**new**) | 44 px desktop table row (one line); phone card rows ≥ 64 px |
| `--tap` | 44 px (unchanged; phones and coarse pointers) |
| `--r-sm` (**new**) | 4 px (count pills use 999 px) |
| `--radius-control` | 6 px (was 10): buttons, inputs, tabs, popover items |
| `--radius` | 10 px (was 12): popovers, sheets, menus. Tables, rows and pages have **no** radius and no frame |
| Border | 1 px everywhere (inputs too, was 1.5 px); focus: `outline: 2px solid var(--c-accent); outline-offset: 2px` |
| `--shadow-pop` (**new**) | `0 4px 16px rgba(19,33,60,.12), 0 1px 3px rgba(19,33,60,.08)` — popovers, menus, search results, date picker |
| `--shadow-drawer` (**new**) | `-12px 0 32px rgba(19,33,60,.14)` — side panel and desktop sheets |

No shadow on content. Big numbers, tables, sections and record columns are not boxed. Remove the `.card` frame from list pages, Bugün, record pages and reports. A section is a heading plus content, separated from the next section by 24 px and, where needed, a 1 px `--c-line` divider. The only frames left are inputs, buttons, popovers, sheets, the drawer and the quote-line boxes inside the quote form (one level).

**Density by device (Q76):** below 768 px the phone sizes apply. From 768 px the desktop sizes apply, and `@media (pointer: coarse)` raises every control and row action to 44 px, so tablets stay touchable.

### 1.2 Status style (component `StatusDot`, replaces `StatusBadge` everywhere)

One style everywhere: an 8 px dot (or ring) followed by the Turkish label in `--c-ink`, 14 px desktop / 16 px phone, weight 500. No pill, no background, no border. The dot is `aria-hidden`; the text carries the meaning.

| Kind | Status → label | Dot |
|---|---|---|
| Quote | DRAFT Taslak | grey ring (2 px `--c-grey-dot`, hollow) |
| | SENT Gönderildi | grey filled `--c-grey-dot` |
| | NEGOTIATING Pazarlıkta | grey filled `--c-grey-dot` |
| | WON Kazanıldı | green filled `--c-success` |
| | LOST Kaybedildi | red filled `--c-danger` |
| | EXPIRED Süresi doldu | red ring (hollow) `--c-danger` |
| | NOT_QUOTED Teklif verilmedi | grey ring |
| | SUPERSEDED Eski revizyon | grey ring |
| Order | AWAITING_CONFIRMATION Kesinleşme bekliyor | amber filled `--c-warn` |
| | CONFIRMED Sipariş kesinleşti | green filled |
| | CANCELLED Sipariş iptal | grey ring |
| Approval | PENDING Onay bekliyor | amber filled |
| | APPROVED Onaylandı | green filled |
| | REJECTED Reddedildi | red filled |
| Radar | LATE Gecikti | red filled |
| | SEASONAL_LATE Sezonu geçiyor | amber filled |
| | DORMANT Uykuda | grey filled |
| | ON_TRACK Zamanında | green filled |
| | IRREGULAR Düzensiz | grey ring |

Open statuses are grey on purpose (Q75). In a list of open quotes the only coloured signal is then the overdue follow-up.

**One coloured signal per row.** Besides the status dot, a row may carry at most one coloured text signal. Priority: overdue (red "▲ 9 gün gecikti") > expiring (amber "Geçerlilik 2 gün kaldı") > freight expired (amber "Navlun süresi doldu"). Everything else (freight included, price list changed, product) goes to the drawer or the record page as plain text.

Signal styles:
- Overdue / bad: `--c-danger` text, prefix "▲" (`aria-hidden`), weight 500.
- Needs attention: `--c-warn-ink` text, prefix a 14 px clock icon (`aria-hidden`).
- Good: `--c-success` text, prefix "✓".

Count pills (nav badges and group counts): 20 px high, radius 999, 12 px/600, `min-width: 20px`. Red pill (`--c-danger`, white) only for the Bugün nav badge and the Gecikmiş count. Amber pill (`--c-warn`, ink text) for the Onaylar badge. All other counts are grey pills (`--c-grey-soft`, `--c-muted` text).

### 1.3 Buttons

| Variant | Look | Where |
|---|---|---|
| `primary` | `--c-brand` fill, white text, 600; hover `--c-brand-hover` | **one per screen**, verb label ("Yeni teklif", "Takip gir", "Kaydet") |
| `secondary` | white, 1 px `--c-line-strong` border, `--c-ink` text, 500; hover `--c-hover` | other visible actions ("Revize et", "Düzenle", "Filtre") |
| `ghost` | no border or fill, `--c-brand` text, 500; hover `--c-hover` | "Filtreleri temizle", "Tümünü gör", "Tam sayfa aç" in tight places, "Bitir" |
| `danger` | white, 1 px `--c-danger` border, `--c-danger` text | "Reddet", "Siparişi iptal et" |
| `danger-solid` | `--c-danger` fill, white | only the confirm button inside a destructive confirm dialog ("Taslağı sil") |
| `menu` (**new**) | `secondary` + "▾" after the label | "Kapat ▾", "Diğer ▾": opens a menu of words (no icon-only items) |

Sizes: `md` = `--h-control` (36 / 44), padding 0 14 px. `sm` = `--h-control-sm` (32 / 44), padding 0 10 px, for row actions and pagination. On a phone, sheet and form footers keep the full-width primary button. Icons inside buttons are 16 px and always paired with a word. The only exception is the close button of a drawer or sheet, which shows "✕" with the visible word "Kapat" on desktop and `aria-label="Kapat"` on a phone.

Disabled buttons are not shown (no disabled clutter), except a button that is busy during a write ("Kaydediliyor…").

### 1.4 Logo

- The original build used the company's PNG logo. **This public copy ships without it:** a text wordmark (the app name, `t.appName`, class `.wordmark`) takes the logo's place.
  - Desktop sidebar (≥ 1024 px): 18 px, inside a 56 px header area, 16 px left padding. The wordmark links to `/today`.
  - Tablet sidebar (768–1023 px, 72 px wide): no wordmark in the sidebar. It moves to the top bar's left edge (16 px).
  - Phone top bar: 16 px, left.
  - Login and change-password: 24 px, centred above the form. This replaces the old placeholder text and the gradient background, so the login page is white.
- The browser title stays "Tel Satış Takip".

---

## 2. App shell

### 2.1 Desktop (≥ 1024 px)
```
┌──────────────┬────────────────────────────────────────────────────────────────┐
│ [wordmark]   │ [🔍 Müşteri veya teklif ara          Ctrl K]                    │ 56 px top bar, white, bottom 1 px line
│              ├────────────────────────────────────────────────────────────────┤
│ ▣ Bugün   12 │  page (white, padding 24 px 32 px)                              │
│ ▤ Teklifler  │                                                                │
│ ◎ Müşteriler │                                                                │
│ ▥ Raporlar   │                                                                │
│ ✓ Onaylar 359│                                                                │
│              │                                                                │
│ (D) Deneme ▸ │  ← user, bottom of sidebar, opens /account                      │
└──────────────┴────────────────────────────────────────────────────────────────┘
```
- **Sidebar:** 224 px wide, `--c-canvas` background, 1 px `--c-line` right border, sticky full height. Nav item: 36 px high, radius 6, padding 0 12 px, 18 px icon + 14 px/500 label in `--c-muted`. Hover: `--c-hover`. Active: `--c-brand-tint` background, `--c-brand` text and icon, weight 600 (`aria-current="page"`). Badge: count pill at the right end (Bugün red = `dueFollowUps`, Onaylar amber = `pendingApprovals`, from `/me/badges` as today).
- **User at the bottom:** 28 px avatar circle (`--c-brand-tint` background, `--c-brand` initial) + first name, 14 px. Links to `/account` ("Hesabım"). The top-right user link of today's top bar is removed on desktop.
- **Top bar:** 56 px, white, sticky, 1 px `--c-line` bottom border. It holds only the global search field (section 2.4): 400 px wide, left-aligned with the page content. No page title in the top bar, because the page has its own title.

### 2.2 Tablet (768–1023 px)
Sidebar 72 px: icon (20 px) above a 12 px/600 label, item 56 px high, badge as a small pill at the icon's top-right. The logo is in the top bar's left edge. The search field is 280 px. The user avatar is at the sidebar bottom (label "Hesabım").

### 2.3 Phone (< 768 px)
- **Top bar:** 52 px, white, 1 px bottom line. Left: logo (24 px). Right: a "Ara" button (search icon + word "Ara", 44 px) that opens the full-screen search, then the avatar (32 px, 44 px target) linking to `/account`.
- **Bottom tabs:** 64 px + safe area, white, 1 px `--c-line-strong` top border. Icon 22 px above a 12 px/600 label. Inactive `--c-muted`; active `--c-brand` with a 3 px bar on top. Badges as today. Hidden on the form routes (`.shell.no-tabs`, Q62).
- **Floating "+ Yeni teklif" button:** removed. The page header's primary button does the job, and on Bugün and Teklifler a phone gets a full-width primary "Yeni teklif" under the title, never fixed over content.

### 2.4 Global search (Q71)
- **Open:** click or tab into the field; **Ctrl+K** (Cmd+K on Mac) or **/** (when focus is not in an input) focuses it from anywhere. On a phone the "Ara" button opens a full-screen sheet with the field focused.
- **Field:** placeholder "Müşteri veya teklif ara"; a "Ctrl K" hint chip at the right end on desktop (`aria-hidden`). `role="combobox"`, `aria-expanded`, `aria-controls` the results list.
- **When it searches:** 2 or more characters, 250 ms debounce. The text is sent as typed; the backend normalises it.
- **API** (two calls in parallel, `size=5`):
  - Customers: `GET /api/customers?q={q}&size=5` (total in `X-Total-Count`). Both roles; the backend scopes a rep to own customers.
  - Quotes: rep `GET /api/quotes/mine?q={q}&size=5` (all own statuses, newest sent first). Manager `GET /api/quotes/team?q={q}&size=5`. `totalItems` gives the count.
- **Results popover** (desktop: 560 px wide under the field, max height 70 vh, `--shadow-pop`, radius 10; phone: full-screen sheet). Two groups, each with a heading and up to 5 rows:
  - "Müşteriler": row = name (ink, 500) · muted "Almanya · Bayi / distribütör" (country, segment); a manager also sees "· {ownerName}".
  - "Teklifler": row = quote no (`formatQuoteNo`) · customer name · `StatusDot` · amount + currency at the right.
  - Under each group, a link row: "Tüm müşterilerde ara: “{q}” ({n})" → `/customers?q={q}`; "Tüm tekliflerde ara: “{q}” ({n})" → `/quotes?view=all&q={q}`. Shown only when n > 5.
- **Keyboard:** ↓/↑ move through all rows of both groups and the link rows (`aria-activedescendant`). Enter opens the record (`/customers/:id`, `/quotes/:id`). Ctrl+Enter or a middle click opens it in a new tab (rows are real links). Esc closes and returns focus to where it was before Ctrl+K. Tab leaves the field and closes the popover.
- **Before typing** (focus with an empty field): "Son açılanlar" lists the last 5 records opened from anywhere. They are stored in `localStorage` key `app.recent.{userId}` as `{type, id, label, sub}` and written when a record page or drawer opens. Hidden when empty.
- **States:**
  - 1 character: "En az 2 harf yazın."
  - Loading: "Aranıyor…" row per group (the old results stay visible).
  - Empty: "“{q}” için sonuç yok." The customer group adds the link "Yeni müşteri ekle" → `/customers/new?name={q}`.
  - Error in one group: "Arama yapılamadı." + ghost "Tekrar dene"; the other group still shows.

---

## 3. List pattern

Applies to **Teklifler** (`/quotes`), **Müşteriler** (`/customers`), **Onaylar** (`/approvals`), the rep page (`/reps/:repId`), the customer's "Teklifler" section, and the record tables of the reports **Kaçan satışlar**, **Kazanılan satışlar**, **Kesinleşmeyi bekleyen siparişler** (`/reports/orders`) and **Tekrar sipariş radarı**.

Why a table on desktop: these are lists people compare and search in (many rows, same fields). Why cards on a phone: five columns do not fit in 390 px, and a phone user opens one record at a time.

### 3.1 Layout (desktop)
```
Teklifler  1.478                                                  [Yeni teklif]     ← header row, 40 px
Açık   Takibi gelen   Süresi bitiyor   Kazanılan   Kaçan   Tümü   [🔍 Ara…   ] [Filtre (2)]   ← toolbar, 36 px
Ülke: Almanya ✕   Satış temsilcisi: Ayşe Güler ✕   Filtreleri temizle        1–50 / 1.478 kayıt   ← only with filters / always range
┌──────────────────────────────────────────────────────────────────────────────────────────┐
│ Müşteri ▲         Teklif no    Durum         Ton      Tutar         Sonraki takip  Geçerlilik │ sticky header 36 px, --c-canvas
│ Silver Building · Slovakya  Q-2026-87381  ● Gönderildi  62,9 t  83.245 EUR  ▲ 9 gün gecikti  14.11.2026 │ 44 px rows
└──────────────────────────────────────────────────────────────────────────────────────────┘
                                  ‹ Önceki  1 2 3 … 30  Sonraki ›   Sayfada: 50 ▾
```
- **Header row:** page title (`--fs-title`), the total count right after it in `--c-muted` (same number as the range line), and the primary button at the right.
- **Toolbar (one line from 1280 px):** view tabs on the left. On the right: search field (240 px, placeholder per list, magnifier icon) and the "Filtre" button (secondary md, filter icon + "Filtre", plus " (n)" when n filters outside the view are set). From 768 to 1279 px the view tabs take the first line and the search and Filtre the second.
- **View tabs:** text tabs, 36 px high, 14 px/500 `--c-muted`. Active: `--c-ink`, 600, a 2 px `--c-brand` underline (`role="tablist"`, each tab a link that changes the URL). Not pills, no fill. A tab may show a grey count pill only when the API gives the count without an extra call (radar `counts`).
- **Chip line** (only when the Filtre popover has set something): removable chips "Ülke: Almanya ✕" (28 px desktop / 44 px phone, radius 6, `--c-canvas` fill, `--c-ink` text, 1 px `--c-line-strong`) and the ghost link "Filtreleri temizle". The range line "1–50 / 1.478 kayıt" (`--fs-meta`, muted) always sits at the right end of this line. Without chips, the line holds only the range.
- **Table:** directly on the page, no frame or radius. Full content width (no 1200 px cap for lists; the page max width is 1600 px).
  - **Header:** sticky under the top bar (`top: 56px`), 36 px, `--c-canvas` background, 13 px/600 `--c-muted`, 1 px `--c-line-strong` bottom border. A sortable header is a button with ▲/▼ and `aria-sort` (the existing `SortTh`). Numeric headers are right-aligned like their column.
  - **Rows:** `--h-row` 44 px, one line, 14 px, padding 0 12 px, 1 px `--c-line` bottom border. Every cell is `white-space: nowrap; overflow: hidden; text-overflow: ellipsis`. The full text is in the `title` attribute.
  - **Names** (customer, rep) are `--c-ink` 500, not blue links. Quote numbers are `--c-muted`, tabular.
  - **Numbers:** tons and money right-aligned, tabular, the currency always written ("83.245 EUR"). Never a total row across currencies.
  - **Secondary info** (country, segment) goes on the same line after " · " in `--c-muted`, inside the same cell.
  - **Hover:** `--c-hover` background on the whole row; cursor pointer.
  - **Selected** (its drawer is open): `--c-brand-tint` background and a 2 px `--c-brand` inset on the left (`box-shadow: inset 2px 0 0 var(--c-brand)`), `aria-selected="true"`.
  - **Click a row** → opens the drawer (3.4). The first cell holds a real `<a href="/quotes/{id}">`, so Ctrl/Cmd/middle click opens the full page in a new tab and keyboard users can Tab to rows. Enter on the focused link opens the drawer (plain click behaviour); the `href` stays for new-tab use.
  - **Row actions:** last column, 1 to 2 `sm` buttons, visible on row hover and on `:focus-within`, invisible (`visibility: hidden`, keeps the width) otherwise. On `(pointer: coarse)` they are always visible.
- **Column priority:** P1 is always shown from 768 px, P2 from 1024 px, P3 from 1280 px. A hidden column's data is still in the drawer.
- **Pagination:** the existing `Pagination` below the table (range + numbers + size). On desktop the page buttons are `sm` (32 px).
- **States:**
  - Loading the first time: 8 skeleton rows of 44 px (`--c-canvas` bars).
  - Loading a page, sort or filter: the old rows stay with a 2 px progress bar under the sticky header (the existing `ListBox busy`).
  - Empty: one line in the table area with the per-list text and its single action (section 3.6).
  - Error: `ErrorState` "Bağlantı kurulamadı." + "Tekrar dene".

### 3.2 Layout (phone, < 768 px)
- Title row: title + count (muted) and, under it, a full-width primary button where the list has one ("Yeni teklif", "Yeni müşteri").
- **View selector** instead of tabs: a full-width secondary button showing the active view ("Görünüm: Açık ▾"), 44 px. It opens a bottom sheet "Görünüm" with one 48 px radio row per view (Q77).
- Next line: search field (full width, 44 px) and, right of it, "Filtre (n)" (secondary, 44 px). It opens the existing `FilterPanel` sheet with "Sonuçları göster (N)". Chips appear under it as today. "Sırala" (`SortPhone`) stays inside the Filtre sheet as its first field.
- Range line "1–50 / 1.478 kayıt" above the cards.
- **Card row** (no frame; 1 px `--c-line` divider, padding 12 px 0, min 64 px, the whole card is a link to the full record page; no drawer on a phone):
  - Line 1: name (16 px/600, ellipsis) left; main number (amount or tons, 16 px/600) right.
  - Line 2 (14 px, `--c-muted`): the list's secondary fields joined with " · ", status as `StatusDot`.
  - Line 3 (only when there is a signal): the row's single coloured signal (1.2).
  - Row actions: none on Teklifler and Müşteriler cards (Q86); the action lives on the record page. Onaylar cards show nothing extra either: the tap opens the review sheet.
- Pagination: "‹ Önceki · Sayfa 2 / 30 · Sonraki ›" (unchanged).

### 3.3 Filter popover (desktop)
- "Filtre" opens a 320 px popover under the button (`--shadow-pop`, radius 10, padding 16 px), titled "Filtreler". The fields are stacked: `Select` 36 px and `DateRangeField` where the list has one.
- A change applies at once (URL update, page back to 1). There is no "Uygula" button. The footer holds only the ghost "Filtreleri temizle" (when n > 0).
- Closes on Esc, outside click or the "Kapat" text button at the top right; focus returns to "Filtre".
- The fields per list are in 3.5.

### 3.4 Side panel (drawer)
- **Opens** when a row is clicked on desktop (≥ 768 px). It is fixed to the right edge, from under the top bar to the bottom: 480 px wide (≥ 1440 px: 560 px), white, `--shadow-drawer`, `role="dialog"`, `aria-modal="false"`, `aria-labelledby` its title.
- **No backdrop:** the list stays usable. Clicking another row swaps the drawer content. The table area gets `padding-right` equal to the drawer width only at ≥ 1440 px; below that the drawer covers the right part of the table (Q78).
- **URL:** `?open={id}` is added (with `replace`, so it does not fill history page by page; the back button still closes it because the list URL without `open` was the previous state when the drawer was opened from a fresh list). A shared or reloaded link reopens the drawer.
- **Header** (sticky, 56 px, 1 px bottom line): title (16 px/600, the record's name), sub-line (muted), and at the right "Tam sayfa aç" (ghost sm, link to the full page) and "Kapat ✕" (ghost sm).
- **Body:** scrolls on its own; sections separated by 1 px lines and 16 px padding. Content per record type is below.
- **Footer** (sticky, 64 px, 1 px top line, `--c-canvas`): the record's valid actions (one primary at most, same rules as the record page header, section 5.1).
- **Keyboard:** opening moves focus to the drawer title. Esc closes and returns focus to the row's link. ↑/↓ while focus is on the drawer header moves to the previous/next row of the current page and updates the drawer (like Attio). Tab stays in normal page order (not trapped, because it is not modal).
- **Loading:** skeleton of the header numbers and 6 lines. **Error:** "Bu kayıt yüklenemedi." + "Tekrar dene". **404:** "Bu kayıt bulunamadı ya da size ait değil."

Drawer content per type:
| Type | API | Body sections |
|---|---|---|
| Quote | `GET /api/quotes/{id}` | Numbers line (Tutar · Tonaj · Konteyner, `--fs-number-sm`); compact stage bar (5.1); warnings line; "Bilgiler" (Teslim, Geçerlilik, Sonraki takip, Ödeme, Termin); "Kalemler" first 5 lines as "{n}. {line title} · {quantity unit} · {lineTotal currency}" + "Tümü (8) – tam sayfada"; "Son hareketler" (last 3 activities). |
| Customer | `GET /api/customers/{id}`, `GET /api/customers/{id}/contacts`, quotes `GET /api/quotes/mine` (rep) or `/team` (manager) `?customerId={id}&size=5` | Numbers line (Açık teklif · Son 12 ay ton · Son teklif · Son sipariş); "Kişiler" (primary contact first, phone/WhatsApp/e-mail links); "Son teklifler" (5 rows: quote no · `StatusDot` · amount). Footer: primary "Yeni teklif", secondary "Düzenle". |
| Approval | the row's `ApprovalResponse` + `GET /api/quotes/{quoteId}` (for currency and totals, gap G5) | "Neden", "Rakip bilgisi", line table (Kalem, Teklif edilen, Liste, Taban, İskonto), "Toplam {quoteTotal currency} · {totalTons}". Footer: primary "Onayla", danger "Reddet" (the existing sheets). After a decision the row leaves the list, the drawer shows the next row, and the toast is as today. |
| Report row (missed, won, order, radar) | none extra: it opens the **quote or customer drawer** of that row | — |

### 3.5 Views (saved-view tabs) and filters per list

Views are fixed presets in code (Q77): `view` in the URL selects a preset that sets the API parameters. Filters from the popover add to the view. Switching the view keeps `q` and the popover filters, resets `page`, and applies the view's default sort unless the URL has `sort`.

**Teklifler** (`/quotes`; placeholder "Müşteri veya teklif no ara")
| View (`view=`) | Label | Rep API | Manager API | Default sort |
|---|---|---|---|---|
| `open` (default) | Açık | `/quotes/my-open` | `/quotes/team?status=DRAFT,SENT,NEGOTIATING` | rep `validUntil asc` (server default); manager `sentAt desc` (Q63) |
| `due` | Takibi gelen | `/quotes/my-open?followUp=due` | `/quotes/team?followUp=due` | `nextFollowUpDate asc` |
| `expiring` | Süresi bitiyor | `/quotes/my-open?expiring=soon` | `/quotes/team?expiring=soon` | `validUntil asc` |
| `won` | Kazanılan | `/quotes/mine?status=WON` | `/quotes/team?status=WON` | `sentAt desc` |
| `missed` | Kaçan | `/quotes/mine?status=LOST,EXPIRED` | `/quotes/team?status=LOST,EXPIRED` | `sentAt desc` |
| `all` | Tümü | `/quotes/mine` | `/quotes/team` | `sentAt desc` |
| `overdue`, `today`, `week`, `old` (no tab; reached from Bugün) | heading "Gecikmiş takipler", "Bugün takip edilecekler", "Bu hafta takip edilecekler", "Eski gecikmiş takipler" | `/quotes/my-open?followUp=overdue|today|week|overdueOld` | `/quotes/team?…` | `nextFollowUpDate asc` |

The last four need BE-14. When one of them is active, the tab row shows a removable chip "Bugün'den: Gecikmiş takipler ✕" instead of an active tab; removing it goes to `view=open`.

Old URLs keep working: `?followUp=due` maps to `view=due`, `?expiring=soon` to `view=expiring`, `?status=X` to `view=all` + the Durum filter.

Filters (popover / sheet): "Durum" (only in the views Açık and Tümü: Açık → Taslak / Gönderildi / Pazarlıkta; Tümü → all 7 statuses of S4), "Satış temsilcisi" (manager; "Benim tekliflerim" first), "Ülke", "Gönderim tarihi" (`DateRangeField`, manager, bounds as today).

Columns:
| # | Header | Content | Align | Priority | Sort key |
|---|---|---|---|---|---|
| 1 | Müşteri | `customer.name` · muted country | left, flex | P1 | `customer` |
| 2 | Teklif no | `formatQuoteNo`, muted | left, 140 px | P1 | `sentAt` |
| 3 | Satış temsilcisi | manager only; "(ayrıldı)" when inactive | left, 140 px | P2 | — |
| 4 | Ürün | `productText(productSummary)`, muted | left, 180 px | P3 | — |
| 5 | Durum | `StatusDot` | left, 130 px | P1 | `status` |
| 6 | Ton | `totalTons` ("≥" rule) | right, 90 px | P1 | `tons` |
| 7 | Tutar | `quoteTotal currency` | right, 130 px | P1 | — (never by money) |
| 8 | Sonraki takip | date; overdue → red "▲ 9 gün gecikti" in place of the date (the date goes to `title`) | left, 150 px | P1 | `nextFollowUpDate` |
| 9 | Geçerlilik | date + muted " · 3 gün kaldı" / " · süresi doldu"; amber only when it is the row's single signal (1.2) | left, 170 px | P2 | `validUntil` |
| 10 | (actions) | owner + SENT/NEGOTIATING: "Takip gir" (sm secondary) → follow-up sheet | right, 100 px | P1 | — |

The "Teslim" column moves to the drawer. Phone card: line 1 customer · amount; line 2 "Q-2026-87381 · ● Pazarlıkta · 62,9 t"; line 3 the signal.

**Müşteriler** (`/customers`; placeholder "Müşteri adı ara")
| View | Label | API (`/api/customers`) | Default sort |
|---|---|---|---|
| `all` (default) | Tümü | — | `name asc` |
| `open` | Açık teklifi olan | `openQuotes=true` | `lastQuoteAt desc` |
| `top` | En çok alan | — | `wonTons12m desc` |
| `quiet` | 6 aydır teklif yok | `lastQuote=OVER_180` | `lastQuoteAt asc` |
| `never` | Hiç teklif yok | `lastQuote=NEVER` | `name asc` |

Filters: "Ülke", "Segment" (options from `/customers/filter-options`), "Satış temsilcisi" (manager), "Son teklif" (only in Tümü and Açık teklifi olan), "Açık teklif" (only in Tümü).

Columns: Firma (P1, name · muted segment, sort `name`); Ülke (P1, sort `country`); Satış temsilcisi (manager, P2); Açık teklif (P1, right, sort `openQuoteCount`); Son teklif (P2, date, sort `lastQuoteAt`); Son sipariş (P2, date, sort `lastWonAt`); Son 12 ay (P1, right tons, "≥" rule, sort `wonTons12m`); actions: "Yeni teklif" (sm secondary) → `/quotes/new?customerId={id}`.

Phone card: line 1 name · "412,5 t"; line 2 "Almanya · Bayi / distribütör · 3 açık teklif"; a manager also sees the rep name on line 2.

**Onaylar** (`/approvals`, manager; no search, no Filtre: the API has none)
| View | Label | API |
|---|---|---|
| `pending` (default) | Bekleyen | `/price-approvals?status=PENDING&size=20` |
| `approved` | Onaylanan | `status=APPROVED` |
| `rejected` | Reddedilen | `status=REJECTED` |

Columns: Müşteri (P1); Teklif no (P1, muted); Satış temsilcisi (P1, `requestedByName`); İstenme (P1, `createdAt` "13.11.2026 07:00"); Neden (P2, `reason`, muted, ellipsis); Karar (only in Onaylanan/Reddedilen: "{decidedByName} · {decidedAt}", P2); action "İncele" (sm secondary) → drawer. The page title is "Fiyat onayları"; the count after it is `totalItems`. Prices are no longer loaded per row; the drawer loads the quote. Phone: card (customer · requested date; "Q-… · {rep}"; "Neden: …" muted, one line); a tap opens the drawer content as a full-screen sheet.

**Report record tables** (same table component; the drawer opens the row's quote, or for the radar its customer)
| Report | Views | Columns (P1 unless noted) | Row action |
|---|---|---|---|
| Kaçan satışlar | Tümü / Kaybedildi / Süresi doldu (`status`) | Tarih (`missedAt`), Müşteri · ülke, Satış temsilcisi (manager), Durum, Neden (+ muted "tekrar teklif"), Rakip (P2), Ton, Tutar | own EXPIRED: "Kapat" (close-lost sheet) |
| Kazanılan satışlar | Tümü / Kısmi kazanılan (`partialOnly`) | Tarih (`wonAt`), Müşteri · ülke, Satış temsilcisi, Ton, Tutar, Teslim (P2), Ödeme (P3), Termin (P3), Sipariş ref. (P3) | — |
| Kesinleşmeyi bekleyen siparişler | — | Kazanıldı, Müşteri, Satış temsilcisi, Eksik (first missing item + "+1"), Gün (red "▲" when `overdue`), Ton, Tutar, Proforma no (P2) | "Sipariş bilgisi gir" → `/quotes/{id}#siparis` |
| Tekrar sipariş radarı | Gecikti / Sezonu geçiyor / Uykuda / Zamanında / Düzensiz / Tümü, each with its count from `counts` | Müşteri · ülke, Satış temsilcisi, Durum, Son sipariş, Beklenen sipariş (red "▲ 34 gün gecikti"), Son 12 ay ("3 sipariş · 412,5 t"), Açık teklif ("Var" or "—") | "Yeni teklif" |

The report filters (period chips, Neden, Ülke, Ürün, Para birimi, Teslim şekli, Satış temsilcisi) follow 3.3. The period stays visible as segmented text tabs in the report toolbar ("Bu hafta · Bu ay · Geçen ay · Bu yıl · Tarih seç"); all other filters move into Filtre.

### 3.6 Empty texts (unchanged where they exist)
- Teklifler: rep without quotes "Açık teklifiniz yok." + primary "Yeni teklif"; with a view or filters "Bu görünümde teklif yok." + ghost "Filtreleri temizle" (only when filters are set).
- Müşteriler: "Bu filtrelerle müşteri yok." + "Filtreleri temizle"; with search "“{q}” ile eşleşen müşteri yok." + "Yeni müşteri ekle".
- Onaylar: "Bekleyen fiyat onayı yok." / "Onaylanan istek yok." / "Reddedilen istek yok."
- Reports: "Bu dönemde kayıt yok. Başka bir dönem seçin."

---

## 4. Bugün: focus list (Q69)

**Purpose:** "Bugün kimi aramalıyım, neye bakmalıyım?" **Who:** everyone. A rep sees own work; a manager sees "Ekip", his own list, or one rep's list.

Why rows with one action, not a table: it is a to-do list. Each line is one thing to do, and the job is to work through it, not to compare columns.

### 4.1 Layout
```
Bugün                                                          [Yeni teklif]
Pazartesi, 23 Kasım
[manager] ( Ekip | Benim listem | Satış temsilcisi ▾ )                         ← 4.5
12 gecikmiş · 5 bugün · 18 bu hafta                                            ← summary line

▾ Gecikmiş  [12]                                                               ← expanded (first non-empty group)
  Khalil Distribution LLC · Suudi Arabistan  Q-2026-76411  ▲ 9 gün gecikti   239.566 EUR  223,8 t  [Takip gir] Ertele ▾  Kapat ▾
  … (max 10)
  Tümünü gör (12) →
  Eski gecikmiş: 812 teklif – gözden geçir →                                   ← 4.4
▸ Bugün  [5]                                                                   ← collapsed: heading + count only
▸ Bu hafta  [18]
▸ Kesinleşmeyi bekleyen siparişler  [4]
▸ Süresi doldu (son 7 gün)  [2]
```
- Content max width 960 px, left-aligned (no centred column).
- **Summary line** (`--fs-body`, muted): "{n} gecikmiş · {n} bugün · {n} bu hafta", each number a button that expands and scrolls to its group. Hidden when all three are 0. Replaces "Bugünün işi".
- **Group header:** a button (full width, 44 px, `aria-expanded`, `aria-controls`): chevron ▸/▾, title (`--fs-h2`), count pill (red for Gecikmiş, grey for the rest). 1 px `--c-line` top border. Empty groups are hidden (their number in the summary is 0).
- **Expanded by default:** the first non-empty group in the order above; the others are collapsed. The user's open/closed choice is kept per group in `sessionStorage` key `app.today.open` for the session.
- Each group shows at most **10** items (orders 5, as today), then a ghost "Tümünü gör ({N}) →" when N is larger.

### 4.2 Item line
Desktop: one line, 48 px, 1 px divider, whole line clickable (opens the quote drawer, 3.4).

| Part | Content | Style |
|---|---|---|
| Name | `customer.name` · muted country | 14 px/500 ink, ellipsis, flex |
| Quote no | `formatQuoteNo` | muted, 130 px |
| Reason | the single reason (table below) | per reason, 190 px |
| Amount | `quoteTotal currency` (orders: `wonTotal currency`) | right, 600, 130 px |
| Tons | `totalTons` (orders: `wonTotalTons`), "≥" rule | right, muted, 80 px |
| Actions | "Takip gir" (sm secondary, always visible) · "Ertele ▾" and "Kapat ▾" (sm ghost menus, shown on hover/focus; always on coarse pointers) | right |

Phone card (min 72 px, divider, tap → full quote page):
- Line 1: name (16 px/600) left, amount (16 px/600) right.
- Line 2: reason (signal style) · quote no (muted) left; tons (muted) right.
- Line 3: "Takip gir" (secondary 44 px) and "Diğer" (ghost 44 px). "Diğer" opens an action sheet with "Ertele", "Kazanıldı", "Kaybedildi" and "Teklifi aç".

**Reasons** (one per item; the backend picks it, BE-12):
| `reason.code` | Turkish text | Style |
|---|---|---|
| `OVERDUE` | "▲ {days} gün gecikti" | red |
| `FOLLOW_UP_TODAY` | "Takip bugün" | ink |
| `FOLLOW_UP_ON` | "Takip {weekday}" (e.g. "Takip Perşembe", from `reason.date`) | muted |
| `EXPIRES_TODAY` | "Geçerlilik bugün bitiyor" | amber |
| `EXPIRES_ON` | "Geçerlilik {weekday} bitiyor" | amber |
| `EXPIRED` (Süresi doldu group) | "Süresi {days} gün önce doldu" | muted |
| order rows | first `missing` code: "Proforma yok" / "Peşinat bekleniyor" / "Akreditif bekleniyor", + " +{n}" when more; prefix "▲ " and red when `overdue`; else amber | red / amber |

Weekday names come from `t.dates.weekdays` (never the browser locale).

**Actions per group** (owner only; on another rep's list they are hidden, 4.5):
| Group | Visible | In "Ertele ▾" / "Kapat ▾" |
|---|---|---|
| Gecikmiş, Bugün, Bu hafta | "Takip gir" → `FollowUpSheet` (mode `followUp`) | Ertele: "Yarın ({Salı, 24.11})", "Gelecek pazartesi ({01.12})", "Tarih seç…". Kapat: "Kazanıldı", "Kaybedildi" |
| Kesinleşmeyi bekleyen siparişler | "Sipariş bilgisi gir" → `/quotes/{id}#siparis` | — |
| Süresi doldu (son 7 gün) | "Revize et" → `/quotes/{id}/revise` | Kapat: "Kaybedildi olarak kapat" (close-lost sheet) |

**Ertele** (new, BE-13; it does not log a contact):
- Each menu item calls `PATCH /api/quotes/{id}/next-follow-up` `{nextFollowUpDate, version}`. The `version` comes from the list item (BE-12 sends it).
- "Tarih seç…" opens a small popover with a `DateField` "Yeni takip tarihi" (bounds from `boundsFor('followUpReschedule', {validUntil})` = rule D8: min today, max `validUntil`) and the primary button "Ertele".
- A quick item whose date is after `validUntil` is replaced by "Geçerlilik sonu ({dd.mm.yyyy})". When `validUntil` is today, the Ertele menu is not shown, because no later date is valid (D8).
- On success: the item leaves or moves group after a refetch. Toast: "Takip {dd.mm.yyyy} tarihine ertelendi." Soft warnings (`FOLLOW_UP_WEEKEND`) go to the `WarningsNote`, as today.
- Errors: `VALIDATION_ERROR` shows the backend text under the date field (popover) or as a toast (quick item). `CONFLICT` shows the 2.6 text with "Yenile". `INVALID_STATE` shows "Teklifin durumu değişmiş, bu işlem artık yapılamıyor. Sayfayı yenileyin."

**Kapat:**
- "Kazanıldı" opens `FollowUpSheet` with the new prop `initialOutcome="ACCEPTED"`.
- "Kaybedildi" opens it with `initialOutcome="REJECTED"`.
- For EXPIRED quotes, "Kaybedildi olarak kapat" opens the close-lost mode (unchanged).
- The channel is still required (S7). No new API.

### 4.3 "Sıradaki" flow (Q81)
- When "Takip gir" (or Kapat → Kazanıldı/Kaybedildi) is opened from a Bugün group, the sheet works through a **queue**: the items of that group as shown on screen, from the clicked one to the end (a snapshot taken when the sheet opens, max 10).
- After a successful save, the sheet does not close. It shows:
  - a top line in `--c-success-soft`: "✓ {customer} kaydedildi.";
  - the title "Takip gir – {next customer} ({k} / {n})";
  - the form reset for the next quote (the channel stays remembered as today).
- Footer: primary "Kaydet", secondary "Atla" (go to the following item without saving), ghost "Bitir" (close).
- After the last item: the sheet body shows "Bu gruptaki işler bitti." and the primary "Listeye dön" (closes). The group refetches in the background after every save, so the counts are right when the sheet closes.
- Escape or "Bitir" closes at any time. A dirty form asks "Girdiğiniz bilgiler silinsin mi?" (unchanged `Sheet` rule).
- Opened from anywhere else (record page, Teklifler), the sheet saves and closes as today.

### 4.4 Old overdue backlog (> 30 days)
- Follow-ups overdue by more than `oldOverdueDays` (30, sent by the backend, BE-12) are **not** in Gecikmiş.
- When `counts.overdueOld > 0`, the last line of the Gecikmiş group (or its own line when Gecikmiş is empty) is a ghost link: "Eski gecikmiş: {n} teklif – gözden geçir →". It goes to `/quotes?view=old`, the paged list with `followUp=overdueOld` (BE-14), sorted `nextFollowUpDate asc`.
- There is no bulk close (Q69).

### 4.5 Manager view
- **Selector** under the date (desktop: segmented control of three text buttons, 36 px; phone: full-width select 44 px):
  - "Ekip" (default for a manager);
  - "Benim listem";
  - "Satış temsilcisi ▾" (a select of active reps from `/users/options`).
  - URL: `?who=team` | `?who=me` | `?who=rep&repId={id}`. The last choice is remembered in `localStorage` (`app.today.who`).
- **Ekip** (one job: "Ekipte bu hafta ne oldu, kim geride?"). The heading is "Bu hafta ({formatDayRange(weekStart, weekEnd)})".
  1. **Big numbers** (`BigNumber`, 4 across on desktop, 2×2 on a phone), from `GET /api/reports/weekly-digest?weekStart={today}`:
     | Label | Value | Comparison | Link |
     |---|---|---|---|
     | Kazanılan ton | `week.won.tons` (≥ when `incomplete > 0`) | "Geçen hafta: {previousWeek.won.tons}", arrow good = up | `/reports/won` |
     | Kaçan ton | `week.missed.tons` | "Geçen hafta: {previousWeek.missed.tons}", good = down | `/reports/missed` |
     | Açık teklif tonu | `openPipeline.tons` | — | `/reports/pipeline` |
     | Onay bekleyen fiyat | `pendingPriceApprovalsCount` + " teklif" | — | `/approvals` |
  2. **Progress bar "Bu ay hedef"** (`TargetProgress`): `GET /api/reports/target-attainment?from={first of month}&to={last of month}&granularity=MONTH` → `overall.period.won.tons` against `overall.period.target.tons`; label `tonsAttainment`; the line under it reads "Bu hızla ay sonu: {runRate.projectedTons} t (%{projectedAttainment})" when `runRate` is present. Without a target: "Bu ay için hedef girilmemiş." (no bar). Links to `/reports/targets`.
  3. **Horizontal bars "Geciken takip – kimde?"** (`BarList`), from the same digest: `overdueFollowUps[]` → label `repName`, value `count` + " teklif", sub "ortalama {medianDaysOverdue} gün". Sorted largest first, max 7. When `overdueFollowUpsCount > 7` the ghost link "Tüm satış temsilcileri ({n})" → `/reports/follow-up`. Clicking a bar switches Bugün to that rep (`who=rep&repId`).
  4. **Ekip işleri** (plain rows, no card): "Onay bekleyen fiyat: {pendingApprovals} teklif" → "Onaylara git"; "Kesinleşmeyi bekleyen sipariş (ekip): {teamAwaitingConfirmation}" → "Listeyi gör" (`allOrdersLink()`), from `/me/badges` (unchanged data).
  - States: each block has its own skeleton and its own error line "Bu bölüm yüklenemedi." + "Tekrar dene". A digest error hides blocks 1 and 3 only.
- **Benim listem:** exactly the rep page of 4.1–4.4 for the manager's own quotes (`/quotes/my-focus`, no `ownerId`).
- **One rep:** heading "{fullName} – Bugün". Same groups from `/quotes/my-focus?ownerId={repId}`. **Read-only:** no "Takip gir", Ertele or Kapat (the backend allows follow-ups by the owner only, Assumption 11 of `web-frontend.md`). Lines open the drawer. Orders come from `/quotes/awaiting-confirmation?ownerId={repId}&size=5`.

### 4.6 API per part
| Part | Endpoint | Fields |
|---|---|---|
| Gecikmiş, Bugün, Bu hafta, summary line, old backlog line | **BE-12** `GET /api/quotes/my-focus?limit=10[&ownerId=]` | `overdue[]`, `today[]`, `thisWeek[]` (each `QuoteSummary` + `version` + `reason {code, days, date}`), `counts {overdue, today, thisWeek, overdueOld, recentlyExpired}`, `oldOverdueDays`, `weekEnd` |
| Süresi doldu (son 7 gün) | BE-12 `recentlyExpired[]` (same list as `/my-follow-ups`) | `QuoteSummary`, `reason {code: EXPIRED, days}` |
| Kesinleşmeyi bekleyen siparişler | `GET /api/quotes/awaiting-confirmation?ownerId={me or repId}&size=5` (unchanged, F01) | `items[]` (`missing`, `overdue`, `daysSinceWon`, `wonTotal`, `currency`, `wonTotalTons`, `autoClosingSoon`, `autoCloseOn`), `totalItems` |
| "Tümünü gör" per group | `/quotes?view=overdue|today|week` (BE-14); orders `allOrdersLink()`; expired: none ("İlk 10 kayıt gösteriliyor") | — |
| Ertele | **BE-13** `PATCH /api/quotes/{id}/next-follow-up` | → `QuoteDetail` + `warnings[]` |
| Takip gir / Kapat | `POST /api/quotes/{id}/follow-ups`, `POST /api/quotes/{id}/close-lost` (unchanged) | — |
| Manager Ekip | `/reports/weekly-digest`, `/reports/target-attainment`, `/me/badges` | see 4.5 |
| Nav badge | `/me/badges` `dueFollowUps` (unchanged) | — |

### 4.7 States
- Loading: summary line skeleton + 3 skeleton lines in the first group.
- Error: per source. A focus error shows "Bu bölüm yüklenemedi." + "Tekrar dene" in place of the three groups; the order group stays, and the reverse also holds.
- All empty (rep): "Bugün için bekleyen iş yok. Yeni bir talep mi geldi?" + secondary "Yeni teklif" (the header already has the primary).
- Benim listem empty (manager): "Size ait takip yok. Ekibin durumu için “Ekip”e bakın." + ghost "Ekip".
- One rep empty: "{fullName} için bekleyen iş yok."

---

## 5. Record pages

### 5.1 Quote page (`/quotes/:id`)

**Desktop (≥ 1280 px)**
```
← Teklifler
Fischer Agro S.A. · Yunanistan                              [Takip gir] [Revize et] [Kapat ▾] [Diğer ▾]
Q-2026-92877 / R2 · Satış temsilcisi: Ayşe Güler · Gönderildi 13.11.2026
Tutar                 Tonaj            Konteyner
238.241,94 USD        ≥ 198,5 t        ≈ 7,9
[✓ Taslak]›[✓ Gönderildi]›[ Pazarlık ]›[ Kazanıldı / Kaybedildi ]     Sonraki takip: ▲ 17.11.2026 (6 gün gecikti)
⚠ 2 uyarı: AB müşterisi: kalemlerde ergitme ve döküm ülkesi girilmemiş · Navlun süresi doldu   [Göster]
────────────────────────────────────────────────────────────────────────────────────────────
Bilgiler (280 px)    │ Kalemler (table)                         │ Müşteri (320 px)
 Teslim  CFR Varna    │ #  Ürün               Miktar  Birim fiyat … │  Fischer Agro S.A. →
 Geçerlilik …         │ Toplam (from API)                          │ Kişiler
 Sonraki takip …      │ Sipariş (WON) / Sonuç (closed)             │ Müşterinin diğer teklifleri
 Ödeme …              │ Geçmiş (timeline)                          │ Revizyonlar
 Termin … Talep …     │                                            │ Ülke ve gümrük bilgisi
```
- **Back link:** "← Teklifler" (ghost). It returns to the list URL the user came from (router state `from`), else `/quotes`.
- **Title line:** customer name (`--fs-record`) · muted country. The customer name links to `/customers/{id}` (ink colour, underline on hover).
- **Meta line** (`--fs-meta`, muted): quote no · "Satış temsilcisi: {owner}" (inactive "(ayrıldı)") · "Gönderildi {sentAt}" (DRAFT: "Oluşturuldu {createdAt date}").
- **Numbers line:** three label/value pairs, no tiles. Label `--fs-meta` muted; value `--fs-number`. Tutar = `quoteTotal currency` (2 decimals, "KDV hariç" under it for TL); Tonaj = `totalTons` ("≥" + "bazı kalemlerde ağırlık yok" as the sub-line); Konteyner = `containerEstimate` ("≈", "≥" rule). WON adds a fourth pair "Kazanılan" = `wonTotal currency` + `wonTotalTons`.
- **Stage bar** (component `StageBar`, props `status`, `compact`):
  - Four chevron steps, 32 px high, 13 px/600: "Taslak", "Gönderildi", "Pazarlık", and a final step.
  - Done steps: `--c-brand-tint` background, `--c-brand` text, "✓ " prefix. Current step: `--c-brand` fill, white text. Future steps: white with a `--c-line-strong` border and muted text.
  - Final step: future → "Kazanıldı / Kaybedildi" (muted); WON → green fill `--c-success`, "✓ Kazanıldı"; LOST → red fill, "Kaybedildi"; EXPIRED → red fill, "Süresi doldu"; NOT_QUOTED → grey fill `--c-grey-dot`, "Teklif verilmedi" (steps 2–3 shown as skipped: muted, no ✓); SUPERSEDED → grey fill, "Eski revizyon", with a link "Güncel revizyona git" from `revisions[]` (the highest `revisionNo`).
  - Mapping: DRAFT = step 1 current; SENT = 1 done, 2 current; NEGOTIATING = 1–2 done, 3 current; WON/LOST/EXPIRED = 1–3 done (a quote that went from SENT to WON without NEGOTIATING still shows step 3 done, because the bar shows stages, not history) and the final step filled.
  - The bar is not clickable. `role="list"`, the current step `aria-current="step"`.
  - **Next-step text** right of the bar (or under it below 1280 px), `--fs-body`:
    - SENT/NEGOTIATING: "Sonraki takip: {date}" (overdue: red "▲ {date} ({n} gün gecikti)").
    - DRAFT: "Müşteriye gönderdiyseniz “Gönderildi işaretle”."
    - EXPIRED: "Süresi {validUntil} tarihinde doldu."
    - WON: order status as `StatusDot` ("● Kesinleşme bekliyor").
    - LOST: "Neden: {lostReason}".
- **Header actions** (right of the title; desktop at most 3 visible buttons + "Diğer ▾"; owner = `owner.id` is the current user). Same permissions as the S6 table. Only the placement changes:
  | Status | Owner: primary | Owner: secondary | Owner: in "Diğer ▾" | Manager, not owner |
  |---|---|---|---|---|
  | DRAFT | Gönderildi işaretle | Düzenle | Teklif vermedik, Kopyala, Taslağı sil | secondary "Teklif vermedik"; Diğer: Kopyala |
  | SENT, NEGOTIATING | Takip gir | Revize et, "Kapat ▾" (Kazanıldı / Kaybedildi) | Takibi ertele, Kopyala | secondary "Kopyala" |
  | EXPIRED | Kaybedildi olarak kapat | Revize et | Kopyala | secondary "Kopyala" |
  | WON | — (the primary "Sipariş bilgisini kaydet" lives in the Sipariş section) | Kopyala | — | same |
  | LOST, NOT_QUOTED, SUPERSEDED | — | Kopyala | — | same |
  - "Takibi ertele" opens the Ertele popover of 4.2 (BE-13). "Kapat ▾ → Kazanıldı/Kaybedildi" opens `FollowUpSheet` with `initialOutcome`.
- **Warnings line** (one line, 40 px, `--c-warn-soft` background, radius 6, warning icon, `--fs-body` ink):
  - It collects: `warnings[]` (TRADE_MEASURE and MELT_COUNTRY_MISSING texts as today; other codes via `extractWarnings`), `freightExpired` ("Navlun süresi doldu"), `priceListChanged` ("Fiyat listesi değişti"), the approval state ("Fiyat onayı bekleniyor." / below floor without request: "Bazı fiyatlar taban fiyatın altında." + inline button "Fiyat onayı iste").
  - Text: one item → that text. More → "{n} uyarı: {first} · {second}…" + ghost "Göster", which expands the full list in place (`aria-expanded`).
  - A **rejected** approval uses `--c-danger-soft` and `--c-danger-ink`: "Fiyat onayı reddedildi: {decisionNote}". It is listed first.
  - Hidden when there is nothing.
- **Left column "Bilgiler"** (280 px, label above value, 14 px; label `--fs-meta` muted): Teslim "{incoterm} {namedPlace}" (+ "Navlun dahil" as plain muted text); Navlun geçerlilik; Geçerlilik "{validUntil} · {n} gün kaldı"; Sonraki takip; Ödeme; Termin; Talep tarihi; Kaynak; Önceki teklif (link); Sipariş ref.; Not. Empty values are left out.
- **Middle column:**
  1. **"Kalemler"**, a compact table (no boxes):
     - Columns: "#", "Ürün" (line title per S6 + muted `specification` on a second line; the only two-line cell allowed, because it is a record page), "Miktar" (right), "Birim fiyat" (right, "{unitPrice} {currency}/{unit}"), "Ton" (right, "ağırlık bilinmiyor" in muted), "Tutar" (right), "Ton fiyatı" (right).
     - Flag text after the ton price: red "Taban altında" when `belowFloor`; muted "Kontrol yok (navlun dahil)" when `listCheckSkipped = FREIGHT_INCLUDED`.
     - Clicking a line expands a detail row: Çinko, Göz aralığı, Ölçü, Ergitme ve döküm ülkesi, "Liste {listPricePerTon} · Taban {floorPricePerTon} · İskonto %{discountPct}". WON adds Kazanılan miktar, Kazanılan tutar, Anlaşılan fiyat.
     - Footer row: "Toplam" with `totalTons` and `quoteTotal` from the API (no sum in the UI).
  2. **"Sipariş"** (WON; `id="siparis"`): unchanged fields and actions (S6, Q64), flat (no card).
  3. **"Sonuç"** (LOST, NOT_QUOTED): unchanged texts.
  4. **"Geçmiş"**: one timeline of `activities[]`, newest first. 8 px dot per item (FOLLOW_UP brand, STATUS_CHANGE grey, SYSTEM grey ring, RESCHEDULE grey); line 1 the text (S6 rules; new RESCHEDULE: "Takip ertelendi: {from} → {to}"); line 2 muted "{userName or Sistem} · {createdAt}". After 10 items: "Daha eski {n} hareket" (expands). The note "Saatler Türkiye saatiyle (TRT)" goes under the list.
- **Right column** (320 px, collapsible sections; header button with chevron, all open by default on desktop):
  - "Müşteri": name (link), country · segment, "Satış temsilcisi: …" (manager).
  - "Kişiler": `GET /api/customers/{customerId}/contacts`. Primary contact first; name, role, phone (`tel:`), WhatsApp, e-mail as text links. "Tümü ({n})" → customer page. Empty: "Kayıtlı kişi yok." + ghost "Kişi ekle" (→ customer page).
  - "Müşterinin diğer teklifleri": rep `/quotes/mine?customerId=&size=6`, manager `/quotes/team?customerId=&size=6`. Leave out the current id; show up to 5 rows "Q-… · ● Durum · amount". Link "Tümünü gör ({totalItems})" → `/customers/{id}` Teklifler. Empty: "Bu müşteriye başka teklif yok."
  - "Revizyonlar": `revisions[]`, `relatedTo`, `relatedBy[]` (S6 texts). Hidden when empty.
  - "Ülke ve gümrük bilgisi": S6 texts; hidden when empty.
- **1024–1279 px:** two columns. Main (flex) holds Bilgiler as a 2-column definition grid at the top, then Kalemler, Sipariş/Sonuç and Geçmiş. The right column (300 px) holds the related sections.
- **768–1023 px:** one column in the order header → Bilgiler grid → Kalemler → Sipariş → Geçmiş → related.

**Phone (< 768 px)**
- Header: back "← Teklifler", name (22 px), country, meta line (wraps), numbers as a 2×2 grid (`--fs-number-sm`).
- **Compact stage bar:** one line "Adım 2 / 4 · Gönderildi" + a 4-segment thin bar (6 px; done segments `--c-brand`, the current one `--c-brand` at 60 % opacity, future ones `--c-grey-soft`; the final segment green/red/grey as above) + the next-step text.
- Warnings line as on desktop (it wraps to 2 lines max, then "Göster").
- **Tabs** (sticky under the top bar, 44 px, three equal text tabs with underline): "Özet" (Bilgiler, Sipariş, Sonuç, Müşteri, Kişiler, Diğer teklifler, Ülke bilgisi), "Kalemler ({n})" (one block per line: title, spec, a 2-column grid Miktar / Birim fiyat / Ton / Tutar, the "Ton fiyatı" line, flags, then the toplam line), "Geçmiş" (timeline, revisions). URL hash `#ozet` (default), `#kalemler`, `#gecmis`; `#siparis` selects Özet and scrolls to the order section.
- **Sticky action bar** above the tab bar (64 px): the primary of the status table (full width) + "Diğer" (secondary) opening an action sheet with the remaining actions as 48 px rows. No primary (WON, closed): only "Diğer" with "Kopyala".

**States:** loading = skeleton header + stage bar + 6 lines; 404 "Bu kayıt bulunamadı ya da size ait değil." + "Listeye dön"; the other errors per 2.5.

### 5.2 Customer page (`/customers/:id`), same three-part pattern
- **Header:** back "← Müşteriler"; name (`--fs-record`) · muted country.
  - Meta: "{segment} · Grup: {groupName} · Satış temsilcisi: {ownerName}" (manager).
  - Numbers line (no tiles): "Açık teklif" `openQuoteCount`; "Son 12 ay" `wonTons12m` ("≥" when `wonTons12mIncomplete`); "Son teklif" `lastQuoteAt`; "Son sipariş" `lastWonAt` ("—" when null).
  - Actions: primary "Yeni teklif" (→ `/quotes/new?customerId=`), secondary "Düzenle".
- **Left "Bilgiler":** Ülke, Segment, Grup / holding, Müşteri nereden geldi (`source` / `sourceDetail`), Satış temsilcisi, and the legacy contact fields marked "(eski kayıt)" when there are no contacts.
- **Middle:**
  - **"Teklifler"**: the list pattern in a compact form, with views "Açık" / "Tümü" (Açık: rep `/quotes/my-open?customerId=`, manager `/quotes/team?customerId=&status=DRAFT,SENT,NEGOTIATING`; Tümü: `/mine` or `/team` `?customerId=`). Columns: Teklif no, Durum, Ürün (P3), Ton, Tutar, Gönderim (`sentAt`), Sonraki takip. Paged 20, newest first (Q63). Rows open the quote drawer. The customer name is not repeated.
  - **"Son fiyatlar"** under it (the existing `PriceHistory` with its category select).
- **Right "Kişiler"** (`GET /customers/{id}/contacts`): each contact is a block (name 500, role muted, "Ana kişi" as muted text "· Ana kişi", then phone / WhatsApp / e-mail as text links with icons, 32 px rows on desktop), with ghost actions "Düzenle" and "Sil" shown on hover. The section header has a ghost "Kişi ekle". The contact sheet is unchanged.
- **Phone:** header (numbers 2×2), tabs "Özet" (Bilgiler + Kişiler), "Teklifler ({openQuoteCount} açık)", "Fiyatlar". Sticky action bar: primary "Yeni teklif" + "Diğer" (Düzenle, Kişi ekle). Phone numbers stay tappable `tel:` links of 44 px.

### 5.3 Other screens (visual only)
- **Forms (S5, S8, S10, login, change password):** cards become flat sections (heading + 1 px top divider + 24 px gap). Inputs use `--h-input`, `--fs-form` and 1 px `--c-input-border`. Quote line boxes keep a 1 px `--c-line` frame (the only nested frame) on white, radius 6. The sticky save bar is white with a top divider. On desktop it is not a rounded card any more: it spans the form column. The "Son fiyatlar" panel is a flat right column with a left divider.
- **Sheets:** radius 10 on desktop, `--shadow-drawer`, 1 px dividers; outcome chips keep their colours, with "Kabul etti (kazanıldı)" now green (`--c-success`) instead of blue.
- **Reports hub:** a plain list (2 columns from 1024 px). Each row is 64 px: title (15 px/600) and the question (muted), with a chevron. Dividers instead of cards; no number squares.
- **Hesabım:** flat sections.
- **Toast:** ink background, radius 6, bottom centre (above the tab bar on a phone), unchanged timing.

---

## 6. Charts (Q72)

In-house SVG/CSS components in `src/components/charts/`. Tons only (counts where the question is about work: overdue follow-ups, quote age; Q83). Money is never charted. Values are printed on or at the end of every bar; there are no legends, no axes with gridlines, and no hover-only information. Each chart has `role="img"` + `aria-label` with a one-sentence summary and a visually hidden `<table>` with the same numbers.

### 6.1 Components and props
| Component | Props | Render |
|---|---|---|
| `BarList` | `items: [{key, label, sub?, value: number-like string, display: string, href?, onClick?}]`, `tone: 'neutral'|'won'|'missed'` (default neutral), `limit = 7`, `sort: 'desc'|'none'` (default desc), `moreLabel?`, `onMore?`, `ariaLabel` | One row per item: label (left, 40 %, max 200 px, ellipsis, `sub` muted under it), a track (`--chart-track`, 16 px high desktop / 12 px phone, radius 3) with a fill whose width = value / max(value) of the shown items, and `display` printed right after the fill end (ink, 13–14 px/600, tabular). Rows are 32 px desktop / 44 px phone. After `limit` rows comes a ghost row "{moreLabel}" (e.g. "Diğer 8 neden – göster") that expands the rest; no summed "Diğer" bar unless the API sends one. Phone: label on its own line above the bar. |
| `MonthColumns` | `months: [{month: 'YYYY-MM-01', won: {tons, incomplete}, missed: {tons, incomplete}}]`, `ariaLabel` | Desktop: a pair of vertical columns per month (won `--chart-won`, missed `--chart-missed`, each 16 px wide, 4 px gap, 24 px between months), max height 160 px, heights proportional to the largest value in the chart. The value is printed above each column (12 px, "812 t"; "≥" when incomplete). The month name ("Kas") goes under each pair, with the year under January and the first month. Direct labels: the **last** month's columns carry the words "Kazanılan" and "Kaçan" above their values. Phone (< 768 px): one block per month (newest first): month name, then two thin bars "Kazanılan 812,4 t" (green) and "Kaçan 230,1 t" (red), labelled in words on every row. |
| `TargetProgress` | `label`, `actual: {tons, incomplete}`, `target: {tons} | null`, `attainment` (ratio string from the API), `projected?: {tons, attainment}`, `href?` | Title line: label left, "%{attainment}" right (600). The bar is 12 px high, track `--chart-track`, fill `--chart-won`, width = min(attainment, 1); a 2 px `--chart-marker` line marks 100 %. Line under it: "{actual} / {target} t" and, with `projected`, "Bu hızla ay sonu: {projected.tons} t (%{projected.attainment})". Above 100 %: full bar and the text "Hedef aşıldı" (green ✓). Without a target: the text "Hedef girilmemiş." and no bar. |
| `BigNumber` | `label`, `value` (formatted string), `prefix?` ("≥"), `sub?`, `lines?` (per-currency lines), `compare?: {label, value, a, b, good: 'up'|'down'}`, `href?` | Label (`--fs-meta`, muted), value (`--fs-number`, `white-space: nowrap`, the container-query size of Q57), optional per-currency lines (`--fs-number-sm`). Comparison line (`--fs-meta`): arrow + "{label}: {value}". Up when `Number(a) > Number(b)`, down when less, "=" when equal. Green ▲/▼ when the move is in the `good` direction, red when not, grey "=" when equal; the words "arttı" / "azaldı" / "aynı" follow the arrow. No percentage change is calculated. Several `BigNumber`s sit in a row separated by 1 px vertical dividers (desktop) or a 2-column grid (phone); no tiles. |
| `OutcomeBar` | `quoted: {tons, incomplete, count}`, `segments: [{key: 'won'|'missed'|'open'|'other', label, tons, incomplete}]`, `ariaLabel` | One horizontal bar, 28 px high, radius 4, with segments in the order Kazanıldı (green), Kaçtı (red), Açık (grey), Diğer (light grey `--c-grey-soft` with a border). Width = segment tons / quoted tons. The label "Kazanıldı 812 t" is printed inside a segment when it is ≥ 14 % wide (white text on green/red, ink on grey); otherwise under the bar, aligned to the segment. The title line reads "Teklif edilen {quoted.tons} t ({count} teklif) nereye gitti?". |

Shared rules:
- Width and height arithmetic (value / max) is display scaling, not a business calculation, and stays in `widthPct` (`reports/common.jsx`, moved to `charts/scale.js`).
- Values come formatted from `formatTons` / `formatNumber`; "≥" is shown when the API says incomplete.
- Bars are sorted in the browser only when the list is complete (not paged), as Q56 allows.
- Loading: a grey skeleton of the chart's height. Empty: "Bu dönemde veri yok." No chart is drawn with all zeros.

### 6.2 Where each chart goes
| Screen | Chart | Data | Labels / sort / colour |
|---|---|---|---|
| Bugün (manager, Ekip) | `BigNumber` ×4, `TargetProgress`, `BarList` | 4.5 | 4.5 |
| Haftalık özet | `BigNumber` ×3: Gönderilen ton, Kazanılan ton, Kaçan ton (`week.{sent,won,missed}.tons`, compare `previousWeek`, sub "Geçen yıl aynı hafta: {sameWeekLastYear…tons}"); counts and money per currency as `lines` | weekly digest | good = up for sent and won, down for missed |
| | `BarList` "Geciken takip – kimde?" (manager) | `overdueFollowUps[]` (count + " teklif") | desc, neutral |
| Kaçan satışlar | `BigNumber`: Kaçan teklif (`missed.count`, sub "{lost} kaybedildi · {expired} süresi doldu"), Kaçan ton, Kaçan tutar (lines per currency, no chart), Hâlâ kurtarılabilir (`recoverable`) | `summary` | — |
| | `BarList` "Neden kaybettik?" | `reasons[]`: label (enum label + muted "bizden kaynaklı" when `ourSide`), value `tons.tons`, display "{tons} t · {count} teklif" | sorted by tons desc, tone missed, limit 7, more "Diğer {n} neden – göster" |
| | `MonthColumns` "Aylara göre kazanılan ve kaçan ton" | BE-15 (fallback below) | shown only when the period spans ≥ 2 months |
| Kazanılan satışlar | `BigNumber`: Kazanılan teklif, Kazanılan ton, Kazanılan tutar (lines), Sipariş kesinleşen ton | `summary` | — |
| | `MonthColumns` (same as above) | BE-15 | ≥ 2 months |
| | `BarList` "Ülkelere göre kazanılan ton" | `countries[]`: label country name, value `figures.tons.tons` | desc, tone won, limit 7, more "Diğer {n} ülke – göster" |
| Hedef durumu | `TargetProgress` for `overall` (manager), then one per rep (`reps[]`) | target attainment | reps sorted by `tonsAttainment` desc (complete list); reps without a target last |
| Satışçı performansı | `OutcomeBar` "Teklif edilen ton nereye gitti?" | BE-16 (scope: rep's own or `repId` filter) | — |
| | `BarList` "Kazanılan ton – satış temsilcisine göre" (manager) | `reps[].overall.won.tons` | desc, tone won |
| Açık teklifler | `BigNumber`: Açık teklif (sub "{SENT} gönderildi · {NEGOTIATING} pazarlıkta"), Açık ton, Takibi geciken (red signal text), 3 gün içinde süresi dolacak (amber signal text) | snapshot | each links to `/quotes?view=…` (due, expiring) |
| | `BarList` "Ürüne göre açık ton" | `tonsByCategory[]` | desc, neutral |
| | `BarList` "Teklif yaşı" | `ageBuckets` (0–3, 4–7, 8–14, 15–30, 30+ gün; counts + " teklif") | `sort="none"` (natural order, Q83), neutral |
| Takip disiplini | `BarList` "Şu an geciken takip – kimde?" (manager) | `reps[].overdueNow.count` | desc, neutral |
| Kesinleşmeyi bekleyen siparişler | `BigNumber`: Kazanılan (`overall.won.count`), Kesinleşen (`overall.confirmed.count`), "Kesinleşme oranı" (`confirmedShare` as percent) | order confirmation | no bar chart |
| Tekrar sipariş radarı, Fiyat onayları | none | — | — |

**`MonthColumns` before BE-15:** call `/reports/won` and `/reports/missed` with the page's filters + `granularity=MONTH&size=1` and pair `buckets[]` by `bucketStart`. Won tons: `figures.tons`; missed tons: `missed.tons`. A month that only one series has shows "0 t" for the other. Remove this when BE-15 exists.

---

## 7. Backend gaps (for the `developer` agent)

All are read-only except BE-13. Numbering continues from BE-11.

| ID | Endpoint | Change | Used by |
|---|---|---|---|
| **BE-12** | `GET /api/quotes/my-focus?limit=10[&ownerId=]` (new, read-only) | Returns `{overdue[], today[], thisWeek[], recentlyExpired[], counts {overdue, today, thisWeek, overdueOld, recentlyExpired}, oldOverdueDays, weekEnd}`. Items are `QuoteSummary` + `version` + `reason {code, days, date}`. Open quotes (SENT, NEGOTIATING) only. **overdue:** `nextFollowUpDate` 1 to `oldOverdueDays` days before today, most overdue first. **today:** follow-up today, or validity ends today. **thisWeek:** follow-up from tomorrow to `weekEnd` (Sunday of the current Istanbul week), or validity ends within the expiring-soon window (0–3 days, as `expiringSoon`). Each quote appears in exactly one list; the backend picks the one `reason` (proposed precedence: OVERDUE > EXPIRES_TODAY > FOLLOW_UP_TODAY > EXPIRES_ON > FOLLOW_UP_ON). `overdueOld` counts follow-ups more than `oldOverdueDays` (30, constant or setting `followUp.oldOverdueDays`) days late; they are in no list. `recentlyExpired` is the existing list. `limit` (1–100) caps each list; counts are full sizes. `ownerId`: manager only (another rep's list); a rep sending it gets 403 `FORBIDDEN`. `/my-follow-ups` stays unchanged (mobile). | Bugün 4.1–4.6 |
| **BE-13** | `PATCH /api/quotes/{id}/next-follow-up` `{nextFollowUpDate, version}` (new, write) | Moves the next follow-up date **without** logging a contact. Owner only; SENT or NEGOTIATING only (else 409 `INVALID_STATE`). Date rule D8 (today ≤ date ≤ `validUntil`), soft warning D9 `FOLLOW_UP_WEEKEND`. Records an activity with the new `ActivityType.RESCHEDULE`: note "{from} → {to}", fields `fromDate`, `toDate` (or the note only). It does not count as `followUpsLogged` in R5 and does not count as contact for "Hiç aranmadan süresi dolan". Returns `QuoteDetail` (with `warnings`). Errors: 400 `VALIDATION_ERROR` (`details.fields.nextFollowUpDate` with the D8 text), 403, 404, 409 `CONFLICT` / `INVALID_STATE`. | Bugün Ertele, quote page "Takibi ertele" |
| **BE-14** | `GET /api/quotes/my-open`, `/mine`, `/team` | `followUp` accepts, besides `due`: `overdue` (1 to `oldOverdueDays` days late), `today`, `week` (tomorrow … `weekEnd`, follow-up only), `overdueOld` (> `oldOverdueDays` days late). Same definitions as BE-12. | Teklifler views `overdue`, `today`, `week`, `old`; Bugün "Tümünü gör", "Eski gecikmiş" |
| **BE-15** | `GET /api/reports/monthly-tons?from&to[&repId&country&category]` (new, read-only) | `{period, months: [{month, won {tons, incomplete}, missed {tons, incomplete}}]}`, every month of the range present (zero tons when empty), the same scope and date rules as R3 (won by `wonAt`) and R4 (missed by `missedAt`, re-quoted excluded). Rep: own data only; `repId` manager only. | `MonthColumns` on Kaçan / Kazanılan |
| **BE-16** | `GET /api/reports/quoted-outcome?from&to[&repId]` (new, read-only) | Cohort by `sentAt` in the range: `{period, quoted {count, tons, incomplete}, won {tons, incomplete}, missed {tons, incomplete}, open {tons, incomplete}, other {tons, incomplete}}`. The backend guarantees won + missed + open + other = quoted. Where partial-win shortfall, superseded revisions and not-quoted go is a business rule for the business analyst (see Open questions). | `OutcomeBar` on Satışçı performansı |
| BE-17 (optional) | `GET /api/price-approvals` | Add `currency`, `quoteTotal`, `totalTons` to `ApprovalResponse` (old gap G5), so the drawer needs no extra quote call and the table could show "Toplam". | Onaylar |

Not gaps (already in the API): target per rep (`/reports/target-attainment` → `reps[].period.target.tons`, `tonsAttainment`); weekly comparisons (`previousWeek`, `sameWeekLastYear`); overdue per rep (`weekly-digest.overdueFollowUps[]`, `follow-up.reps[].overdueNow`); month buckets per single report (`buckets[]` with `granularity=MONTH`); search (`q` on customers and quote lists).

---

## 8. Components to build or change (`src/components/`)

| Component | New / change | Notes |
|---|---|---|
| `tokens.css`, `app.css` | change | tokens of 1.1; remove card frames from pages; `.tbl` becomes the dense table of 3.1 |
| `AppShell` | change | light sidebar, logo, user at the bottom, top bar with `GlobalSearch`, no FAB |
| `GlobalSearch` | new | 2.4 |
| `StatusDot` | new (replaces `StatusBadge`) | 1.2; same props `{kind, status}` |
| `Signal` | new | `{tone: 'bad'|'attention'|'good', children}`: icon + coloured text |
| `Button` | change | sizes and variants of 1.3, `menu` variant |
| `MenuButton` | new | button + popover menu of words (`role="menu"`, arrow keys, Esc) |
| `ListToolbar` | new | view tabs (desktop) / view sheet (phone), search, Filtre popover/sheet, chips, range line |
| `DataTable` | new | `{columns: [{key, header, render, align, priority, sortKey, width}], rows, rowKey, rowHref, onRowOpen, selectedId, rowActions, sortState, busy, phoneCard}`; sticky header, column priority, hover actions, phone card render |
| `Drawer` | new | 3.4; `{open, title, sub, fullHref, onClose, footer, children, onPrev, onNext}` |
| `QuotePreview`, `CustomerPreview`, `ApprovalPreview` | new | drawer bodies (3.4 table) |
| `StageBar` | new | 5.1 |
| `WarningsLine` | new (replaces the stacked amber banners on the quote page) | 5.1 |
| `FocusGroup`, `FocusItem` | new | 4.1–4.2 |
| `RescheduleMenu` | new | Ertele menu + date popover (BE-13) |
| `FollowUpSheet` | change | `initialOutcome` prop; queue mode `{queue: [ids], startIndex}` with "Atla" / "Bitir" (4.3) |
| `charts/BarList`, `charts/MonthColumns`, `charts/TargetProgress`, `charts/BigNumber`, `charts/OutcomeBar`, `charts/scale.js` | new | section 6; `Kpi` and `Bar` are removed when no page uses them |
| `Pagination` | change | `sm` buttons on desktop; no other change |

---

## 9. Build order (small batches)

Every batch: `npm run build` and `npm test` pass; no English text is visible; manager-only parts are not rendered for a rep; screenshots at **390 × 844** and **1440 × 900** for a rep and a manager are checked by the main session against the checks of the batch.

### V1. Visual foundation (frontend only)
Tokens, base type, buttons, `StatusDot`, `Signal`, the logo, the light sidebar, the top bar (without search), bottom tabs, login page, flat sections instead of cards on all pages (no layout change yet), FAB removed.
- [x] `tokens.css` holds every token of 1.1; no raw hex colour remains in `app.css` outside `tokens.css` (except `rgba` in shadows).
- [x] The brand mark shows in the sidebar (≥ 1024 px), the top bar (< 1024 px) and on the login page. (Public copy: a text wordmark instead of the company logo.)
- [x] 1440 px: the sidebar is light (`#F7F8FA`); the only blue in it is the active item. No dark-blue area remains anywhere.
- [x] Every quote, order, approval and radar status on every screen uses `StatusDot` with the colours of 1.2. "Kazanıldı" is green everywhere, including the "Kabul etti (kazanıldı)" chip.
- [x] Desktop table and body text is 14 px; phone body text is 16 px; buttons are 36 px on desktop and 44 px at 390 px and with a touch pointer.
- [x] No page shows a card inside a card; the quote form's line boxes are the only nested frame.
- [ ] Each screen has at most one primary button (check Bugün, Teklifler, Müşteriler, quote page, customer page, Onaylar at both widths).
- [ ] All text on white passes WCAG AA (spot-check muted, amber and red texts with a contrast tool).

### V2. List pattern: Teklifler, Müşteriler, Onaylar, rep page (frontend + BE-14 for the four Bugün views; the six tabs work without it)
`ListToolbar`, `DataTable`, views of 3.5, Filtre popover/sheet, phone cards.
- [ ] At 1440 × 900 the Teklifler table shows at least 14 rows without scrolling; each row is one line, 44 px.
- [ ] The toolbar is one line at 1440 px; from the top of the page to the first row is ≤ 200 px.
- [x] Views Açık / Takibi gelen / Süresi bitiyor / Kazanılan / Kaçan / Tümü call the endpoints of 3.5 for a rep and a manager; `view`, `q`, filters, `sort`, `dir`, `page` and `size` are in the URL, and reload/back restore them; old links `?followUp=due`, `?expiring=soon` and `?status=WON` still work.
- [x] Amounts and tons are right-aligned with their headers; no currency is ever summed; the sticky header stays visible while scrolling.
- [x] Customer names are ink, not blue; a row turns `#F3F5F8` on hover; "Takip gir" appears on hover and on keyboard focus only (always on a touch screen).
- [x] Each row has at most one coloured signal besides the status dot.
- [x] Müşteriler views and filters (3.5) and Onaylar views work; Onaylar no longer calls `/quotes/{id}` per row.
- [x] At 390 px: the view selector opens a sheet; cards show name, amount, one meta line and at most one signal line, with no horizontal scroll; "Filtre (n)" opens the sheet with "Sonuçları göster (N)".
- [x] Empty, loading (keeps old rows + bar) and error states as in 3.1 and 3.6.

### V3. Side panel (drawer)
Status 2026-11-27: built for Teklifler, Müşteriler, Onaylar, the rep page, the customer page and the report record tables (Kaçan, Kazanılan, Siparişler, Radar).
- [x] At ≥ 768 px, clicking a quote, customer or approval row opens the drawer; the list stays scrollable and clickable; another row swaps the content; `?open={id}` is in the URL and a reload reopens it.
- [x] Ctrl/middle click on a row opens the full page in a new tab.
- [x] Esc closes and returns focus to the row; ↑/↓ on the drawer header moves between rows.
- [x] "Tam sayfa aç" opens `/quotes/:id` or `/customers/:id`.
- [x] The approval drawer approves and rejects with the existing sheets; the row leaves the list and the next row opens.
- [x] Report rows (missed, won, orders) open the quote drawer; radar rows open the customer drawer.
- [x] At 390 px no drawer exists: a tap opens the full page (approvals: a full-screen sheet).
- [x] Visual: at 1440 px the drawer is 560 px with a left shadow and no grey backdrop.

### V4. Record pages
- [x] The quote page header shows the name, meta, numbers line, stage bar and next-step text for each status: DRAFT, SENT, NEGOTIATING, WON, LOST, EXPIRED, NOT_QUOTED, SUPERSEDED (check one quote of each).
- [ ] Header actions follow the 5.1 table exactly for the owner and for a manager who is not the owner; nothing is shown disabled.
- [x] All warnings (warnings[], freight expired, price list changed, approval state) are one line with "Göster"; a rejected approval is red and first.
- [x] At 1440 px the page has three columns (Bilgiler / Kalemler + Sipariş + Geçmiş / Müşteri + Kişiler + Diğer teklifler); a line row expands to its details; the Toplam row shows API values.
- [x] At 390 px: the compact stage bar "Adım 2 / 4 · Gönderildi", tabs Özet / Kalemler / Geçmiş with `#kalemler` and `#gecmis` in the URL, `#siparis` opens Özet at the order section, and the sticky action bar holds the primary + "Diğer".
- [x] The customer page follows 5.2 at both widths; its "Teklifler" section has Açık / Tümü, is paged 20 and opens the quote drawer.
- [x] Every S6 acceptance criterion of `web-frontend.md` still passes.

### V5. Global search
- [x] Ctrl+K and "/" focus the field from any page; on a phone "Ara" opens the full-screen search.
- [x] Typing "fis" shows up to 5 customers and 5 quotes in two groups within 1 s on the dev data; a rep's results come from `/customers` and `/quotes/mine`, a manager's from `/customers` and `/quotes/team`.
- [x] ↓/↑ reach every row and the "Tüm … ara" links; Enter opens the record; Esc returns focus.
- [x] An empty field shows "Son açılanlar" after a few records were opened.
- [x] One failing group shows "Arama yapılamadı." while the other still shows results.

### V6. Backend for Bugün (developer agent): BE-12, BE-13, BE-14
- [x] BE-12: every open quote of the user with a follow-up date up to `weekEnd`, or validity ending within the expiring-soon window, appears in exactly one of `overdue`, `today` and `thisWeek` with one `reason`. Follow-ups more than 30 days late are only counted in `counts.overdueOld`.
- [x] BE-12 with `ownerId` works for a manager and returns 403 for a rep.
- [x] BE-13: moves the date within D8, records a RESCHEDULE activity, does not change `followUpsLogged` in `/reports/follow-up`, and returns `FOLLOW_UP_WEEKEND` for a Saturday.
- [x] BE-14: `followUp=overdue|today|week|overdueOld` returns the same quotes as the BE-12 groups (all of them, paged).
- [x] Integration tests cover the group boundaries (0, 1, 30 and 31 days late; Sunday as `weekEnd`).

### V7. Bugün focus list (frontend; needs V6)
- [x] A rep sees the summary line and the groups Gecikmiş, Bugün, Bu hafta, Kesinleşmeyi bekleyen siparişler, Süresi doldu (son 7 gün), in that order; only the first non-empty group is open; open/closed choices survive navigation within the session.
- [ ] Each item is one line on desktop (48 px) with one reason; at 390 px a card is ≤ 120 px with "Takip gir" and "Diğer".
- [x] With 812 follow-ups older than 30 days, Gecikmiş shows none of them and the line "Eski gecikmiş: 812 teklif – gözden geçir →" opens `/quotes?view=old`.
- [x] "Takip gir" from Gecikmiş opens the sheet in queue mode; after "Kaydet" the next item loads with "✓ {customer} kaydedildi." and "(2 / 10)"; "Atla" and "Bitir" work; the end shows "Bu gruptaki işler bitti."
- [x] Ertele "Yarın" moves the item out of Gecikmiş with the toast "Takip 24.11.2026 tarihine ertelendi."; a quick date after `validUntil` is replaced by "Geçerlilik sonu (…)"; no Ertele when `validUntil` is today.
- [x] Kapat → Kazanıldı opens the follow-up sheet with "Kabul etti (kazanıldı)" selected.
- [x] Manager: "Ekip" shows 4 big numbers with comparison arrows, the month target bar and the "Geciken takip – kimde?" bars; clicking a bar shows that rep's list without any action buttons; "Benim listem" shows his own list with actions; `who` and `repId` are in the URL.
- [x] Each data source fails on its own ("Bu bölüm yüklenemedi." + "Tekrar dene").
- [ ] Visual: at 1440 px the first 10 Gecikmiş items and the collapsed headings of the other groups fit within one screen height plus one scroll; at 390 px all group headings are reachable within 3 screen heights with Gecikmiş open.

### V8. Charts on existing data (frontend only)
`BigNumber`, `BarList`, `TargetProgress`; the `MonthColumns` fallback; reports restyled with the list pattern for their record tables.
- [ ] Every chart in 6.2 except `OutcomeBar` is on its screen with the listed data, sort and colour; no pie, donut, gauge, area or dual-axis chart exists; no legend exists.
- [x] No chart shows money; every incomplete ton value shows "≥".
- [x] "Neden kaybettik?" shows 7 reasons sorted by tons and the row "Diğer {n} neden – göster".
- [x] `MonthColumns` appears for "Bu yıl" and is hidden for "Bu ay"; at 390 px it renders as month blocks with "Kazanılan" / "Kaçan" written on every row.
- [x] Every chart has an `aria-label` and a hidden table; a screen reader reads the numbers.
- [ ] At 390 px no chart scrolls sideways.

### V9. Backend + charts for cohorts and months: BE-15, BE-16 (+ optional BE-17)
- [x] (backend done, integration-tested) BE-15 returns every month of the range; the Kaçan and Kazanılan pages switch to it and drop the two-call fallback.
- [x] (backend done, integration-tested on a fixture) BE-16 segments add up to `quoted` on the dev data; the `OutcomeBar` on Satışçı performansı shows Kazanıldı / Kaçtı / Açık (/ Diğer) with labels inside or under the segments.
- [x] (backend done: `currency`, `quoteTotal`, `totalTons`, `tonsIncomplete`) (BE-17) The approval drawer no longer calls `/quotes/{id}`.

### Implementation notes (backend, V6 and V9)
Branch `feature/web-redesign`. Migration `V20__reschedule_activity.sql` (activity `from_date`/`to_date`, setting `followUp.oldOverdueDays` = 30, range 1 to 365).

- **BE-12** `GET /api/quotes/my-focus?limit=10[&ownerId=]`. Response `{overdue[], today[], thisWeek[], recentlyExpired[], counts {overdue, today, thisWeek, overdueOld, recentlyExpired}, oldOverdueDays, weekEnd}`. An item is the flat `QuoteSummary` plus `version`, `reason {code, days, date}` and `consecutivePostpones`. Groups (live quotes, `F` = next follow-up, `V` = validUntil): `overdue` F is 1 to 30 days ago, most overdue first; `today` (F null or F >= today) and (F = today or V = today); `thisWeek` F > today (or null), V != today, and F up to `weekEnd` or V 1 to 3 days away; `overdueOld` F more than 30 days ago: counted only. Reason precedence OVERDUE > EXPIRES_TODAY > FOLLOW_UP_TODAY > EXPIRES_ON > FOLLOW_UP_ON; `days` = days late (OVERDUE), days until `date` (`*_ON`), days since expiry (EXPIRED), else 0. `weekEnd` is the Sunday of the Istanbul week (today on a Sunday). `limit` 1 to 100, default 10; counts are full sizes. `ownerId`: manager any rep, a rep only own id (else 403 `FORBIDDEN`).
- **BE-13** `PATCH /api/quotes/{id}/next-follow-up` `{nextFollowUpDate, version?, note?}` returns `QuoteDetail` (with `warnings`, new `consecutivePostpones`). Errors: 400 `VALIDATION_ERROR` field `nextFollowUpDate` (outside today..validUntil, or equal to the current date) or field `note` ("Takip art arda ertelendi; lütfen kısa bir neden yazın." from the 2nd postponement in a row); 403 non-owner manager; 404 other rep's quote; 409 `INVALID_STATE` (not SENT/NEGOTIATING), 409 `CONFLICT` (stale `version`; `version` is optional). History entry `type: RESCHEDULE` with `fromDate`, `toDate`, `note` (the reason); it is not a `FOLLOW_UP`, so R5 and "never contacted" ignore it. `consecutivePostpones` = RESCHEDULE entries since the last logged follow-up; the UI asks for the note when it is >= 1.
- **BE-14** `followUp=due|overdue|today|week|overdueOld` on `/quotes/my-open`, `/mine`, `/team` (other values: 400). The filters are the exact BE-12 group predicates, so `week` includes quotes whose validity ends in 1 to 3 days (the spec text "follow-up only" would break "same quotes as BE-12").
- **BE-15** `GET /api/reports/monthly-tons?from&to[&repId&country&category]` returns `{period, months[{month: "2026-10-01", won {tons, incomplete}, missed {tons, incomplete}}]}`; every month of the range, default range = current month, max 5 years.
- **BE-16** `GET /api/reports/quoted-outcome?from&to[&repId]` returns `{period, quoted {count, tons, incomplete}, won {tons, incomplete}, missed {tons, incomplete, partialShortfall {tons, incomplete}}, open {tons, incomplete}, other {tons, incomplete}}`. Q88: `missed.tons` includes `partialShortfall`. Cohort = quotes with `sentAt` in the range with status SENT, NEGOTIATING, WON, LOST, EXPIRED; superseded revisions and quotes that were re-quoted are left out (a chain counts once, at its latest quote; this answers the second part of Open question 2). `other` is 0 today (reserved for new statuses). won + missed + open + other = quoted exactly (won part is capped at the quoted tons).
- **BE-17** `GET /api/price-approvals` items now carry `currency`, `quoteTotal`, `totalTons`, `tonsIncomplete`.
- Assumption: a postponement to the same date as now is rejected (it is not a postponement). When `validUntil` is today no later date exists, so every Ertele fails on D8; the UI hides the menu, as specified.

---

## 10. New Turkish texts (`src/i18n/tr.js`)

| Key (suggested) | Text |
|---|---|
| `search.placeholder` | Müşteri veya teklif ara |
| `search.open` | Ara |
| `search.min` | En az 2 harf yazın. |
| `search.loading` | Aranıyor… |
| `search.none` | “{q}” için sonuç yok. |
| `search.error` | Arama yapılamadı. |
| `search.customers` / `search.quotes` | Müşteriler / Teklifler |
| `search.allCustomers` | Tüm müşterilerde ara: “{q}” ({n}) |
| `search.allQuotes` | Tüm tekliflerde ara: “{q}” ({n}) |
| `search.recent` | Son açılanlar |
| `lists.filter` | Filtre |
| `lists.filters` | Filtreler |
| `lists.view` | Görünüm |
| `lists.viewButton` | Görünüm: {name} |
| `lists.emptyView` | Bu görünümde teklif yok. |
| `lists.fromToday` | Bugün'den: {name} |
| `views.quotes` | Açık · Takibi gelen · Süresi bitiyor · Kazanılan · Kaçan · Tümü |
| `views.quotesHidden` | Gecikmiş takipler · Bugün takip edilecekler · Bu hafta takip edilecekler · Eski gecikmiş takipler |
| `views.customers` | Tümü · Açık teklifi olan · En çok alan · 6 aydır teklif yok · Hiç teklif yok |
| `views.approvals` | Bekleyen · Onaylanan · Reddedilen |
| `views.missed` | Tümü · Kaybedildi · Süresi doldu |
| `views.won` | Tümü · Kısmi kazanılan |
| `drawer.full` | Tam sayfa aç |
| `drawer.close` | Kapat |
| `drawer.error` | Bu kayıt yüklenemedi. |
| `drawer.lines` | Tümü ({n}) – tam sayfada |
| `drawer.recent` | Son hareketler |
| `common.more` | Diğer |
| `common.review` | İncele |
| `today.summary` | {a} gecikmiş · {b} bugün · {c} bu hafta |
| `today.groups` | Gecikmiş · Bugün · Bu hafta · Kesinleşmeyi bekleyen siparişler · Süresi doldu (son 7 gün) |
| `today.old` | Eski gecikmiş: {n} teklif – gözden geçir |
| `today.reason.overdue` | {n} gün gecikti |
| `today.reason.followToday` | Takip bugün |
| `today.reason.followOn` | Takip {weekday} |
| `today.reason.expiresToday` | Geçerlilik bugün bitiyor |
| `today.reason.expiresOn` | Geçerlilik {weekday} bitiyor |
| `today.reason.expired` | Süresi {n} gün önce doldu |
| `today.postpone` | Ertele |
| `today.postponeTomorrow` | Yarın ({weekday}, {date}) |
| `today.postponeMonday` | Gelecek pazartesi ({date}) |
| `today.postponePick` | Tarih seç… |
| `today.postponeField` | Yeni takip tarihi |
| `today.postponeEnd` | Geçerlilik sonu ({date}) |
| `today.postponed` | Takip {date} tarihine ertelendi. |
| `today.close` | Kapat |
| `today.won` / `today.lost` | Kazanıldı / Kaybedildi |
| `today.openQuote` | Teklifi aç |
| `today.who` | Ekip · Benim listem · Satış temsilcisi |
| `today.repTitle` | {name} – Bugün |
| `today.repEmpty` | {name} için bekleyen iş yok. |
| `today.mineEmpty` | Size ait takip yok. Ekibin durumu için “Ekip”e bakın. |
| `today.target` | Bu ay hedef |
| `today.noTarget` | Bu ay için hedef girilmemiş. |
| `today.projected` | Bu hızla ay sonu: {tons} t (%{pct}) |
| `today.overdueByRep` | Geciken takip – kimde? |
| `today.allReps` | Tüm satış temsilcileri ({n}) |
| `today.teamWork` | Ekip işleri |
| `queue.saved` | ✓ {customer} kaydedildi. |
| `queue.title` | Takip gir – {customer} ({k} / {n}) |
| `queue.skip` | Atla |
| `queue.finish` | Bitir |
| `queue.done` | Bu gruptaki işler bitti. |
| `queue.back` | Listeye dön |
| `quote.stage` | Taslak · Gönderildi · Pazarlık · Kazanıldı / Kaybedildi |
| `quote.stepOf` | Adım {k} / 4 · {name} |
| `quote.nextDraft` | Müşteriye gönderdiyseniz “Gönderildi işaretle”. |
| `quote.nextExpired` | Süresi {date} tarihinde doldu. |
| `quote.toCurrent` | Güncel revizyona git |
| `quote.warnings` | {n} uyarı: |
| `quote.show` | Göster |
| `quote.postpone` | Takibi ertele |
| `quote.tabs` | Özet · Kalemler ({n}) · Geçmiş |
| `quote.info` | Bilgiler |
| `quote.otherQuotes` | Müşterinin diğer teklifleri |
| `quote.noOtherQuotes` | Bu müşteriye başka teklif yok. |
| `quote.noContacts` | Kayıtlı kişi yok. |
| `quote.olderActivities` | Daha eski {n} hareket |
| `quote.noCheck` | Kontrol yok (navlun dahil) |
| `quote.belowFloor` | Taban altında |
| `activity.reschedule` | Takip ertelendi: {from} → {to} |
| `customer.tabs` | Özet · Teklifler ({n} açık) · Fiyatlar |
| `charts.noData` | Bu dönemde veri yok. |
| `charts.more` | Diğer {n} {noun} – göster |
| `charts.wonVsMissed` | Aylara göre kazanılan ve kaçan ton |
| `charts.won` / `charts.missed` / `charts.open` / `charts.other` | Kazanılan / Kaçan / Açık / Diğer |
| `charts.outcome` | Teklif edilen {tons} t ({n} teklif) nereye gitti? |
| `charts.byCountry` | Ülkelere göre kazanılan ton |
| `charts.byProduct` | Ürüne göre açık ton |
| `charts.age` | Teklif yaşı |
| `charts.byRepWon` | Kazanılan ton – satış temsilcisine göre |
| `charts.overdueNow` | Şu an geciken takip – kimde? |
| `charts.up` / `charts.down` / `charts.same` | arttı / azaldı / aynı |
| `charts.lastWeek` | Geçen hafta: {value} |
| `charts.targetExceeded` | Hedef aşıldı |
| `charts.noTarget` | Hedef girilmemiş. |
| `charts.confirmShare` | Kesinleşme oranı |

---

## 11. Assumptions
1. "Bu hafta" on Bugün = from tomorrow to Sunday of the current week (Istanbul), plus quotes whose validity ends within the existing 0–3 day expiring-soon window. Late in the week the group is small; that is acceptable because "Takibi gelen" and the Teklifler views show further ahead.
2. The 30-day threshold for "Eski gecikmiş" is the number approved in Q69. The backend owns it (constant or setting), so the UI never hard-codes 30.
3. Ertele is always allowed; from the 2nd postponement in a row without a logged contact a short reason is required (Q87). Each postponement is a history entry.
4. The manager "Ekip" view uses the current week's digest (Q31, Q57) and the current month's target; there is no "Bu ay" digest.
5. The quote page's "Diğer teklifler" uses the existing `customerId` filter with `size=6` and leaves out the current quote in the browser (display filtering, not a rule).
6. The original logo PNG was the company's own; it is not part of this public copy.
7. Contacts are not searched by the global search (Q71 names customers and quotes; there is no contact search endpoint).

## 12. Open questions
1. **Ertele limits** (resolved by Q87, implemented): should a follow-up date be movable without limit, and should a reason be asked after, for example, the second move?
2. **Cohort rule for BE-16** (resolved by Q88; revisions count once, see the implementation notes): in "Teklif edilen ton nereye gitti?", does the unwon part of a partial win count as "Kaçtı" or "Diğer"? Do superseded revisions count once, by their latest revision?
3. **Default manager view on Bugün:** "Ekip" for every manager, or "Benim listem" for a sales manager who also owns quotes? The spec defaults to "Ekip" and remembers the last choice.
