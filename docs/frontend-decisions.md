# Web frontend: questions and decisions

You were away while the web frontend was started, and you asked me to apply my recommended option whenever I had a multiple-choice question. This file records each question, the options I considered, the one I chose and why. Every choice can be changed later.

Date: 2026-11-12. Branch: `feature/web-frontend` (not merged into `develop`).

---

### Q1. What kind of web app should we build?
- **A. A separate React + Vite single-page app in `web/`, in JavaScript (chosen)**
- B. Expo web (react-native-web) inside `mobile/`, shared with the future mobile app
- C. Server-rendered pages from Spring Boot (Thymeleaf)

**Why A:** Report tables and wide screens are much easier with normal HTML and CSS than with react-native-web. React knowledge and the API layer still carry over to the Expo app later. All business rules are on the backend, so very little logic would be duplicated. JavaScript matches the project rule (no TypeScript).

### Q2. Which agents do we need?
- **A. Two new agents: `ux-designer` (screen specs and prototypes, no code) and `frontend-developer` (React web) (chosen)**
- B. Use the existing `developer` agent for the web too

**Why A:** The `developer` agent is set up for Java and React Native. A separate designer keeps simplicity as its main job. The existing flow stays the same: the designer writes the spec, the `domain-expert` checks wording, and the `frontend-developer` builds it.

### Q3. UI component library?
- **A. Plain CSS with design tokens and a small in-house component set (chosen)**
- B. Mantine
- C. Material UI

**Why A:** The app needs only a handful of components (button, field, card, list, modal, toast). One small CSS file stays simpler, lighter and easier to keep "very simple" than a big framework with hundreds of options. Revisit if forms get complex.

### Q4. UI language?
- **A. Turkish UI text, all strings in one file (`src/i18n/tr.js`); code and docs stay English (chosen)**
- B. English UI
- C. Turkish and English with a language switch now

**Why A:** The users are Turkish reps and management. CLAUDE.md's "everything in English" rule is kept for code, field names and documents. Because the strings live in one file, English can be added later without touching the screens.

### Q5. Navigation?
- **A. At most 5 items: bottom tab bar on phones, left sidebar on desktop (chosen)**
- B. Top menu bar with drop-downs
- C. A hamburger menu only

**Why A:** It is the pattern people know from WhatsApp and banking apps. Every item is always visible, with no hidden menus.

### Q6. Scope of the first build?
- **A. Phase 1, the daily core: login, "Bugün" (today's follow-ups and expiring quotes), quotes (list, detail, new, follow-up, won/lost), customers, the reports hub with the key reports, and the manager's price approvals (chosen)**
- B. Everything at once, including the price list admin, trade measures, users, targets and settings
- C. Only login and reports

**Why A:** It covers the loop that produces the money in the reports, and gives the boss his reports. The admin screens are Phase 2 and are written into the same spec so they are not forgotten.

### Q7. Should the build start without your approval of the design?
- **A. Yes, on a feature branch that is not merged; you review the spec, the prototype and the code later (chosen)**
- B. No, stop after the design and wait

**Why A:** You asked me to keep going with my recommendations while you are away. Nothing reaches `develop` until you approve, so it is easy to change or throw away.

### Q8. Where does the data come from during development?
- **A. The real backend via a Vite dev proxy (`/api` → `localhost:8080`) (chosen)**
- B. The JSON mock data from the unmerged `feature/mobile-mock-data` branch
- C. Both, with a switch

**Why A:** The proxy avoids any CORS setup, and the screens are tested against the real rules and error codes. A mock mode can be added later if a demo without a backend is needed. To see the screens without running anything, use the static HTML prototype instead.

### Q9. Where is the login session kept in the browser?
- **A. Access token in memory, refresh token in `localStorage` (chosen)**
- B. Refresh token in an httpOnly cookie (needs a backend change)
- C. Log in again on every visit

**Why A:** It works with today's backend unchanged and keeps reps logged in for weeks, as the auth spec requires. The app loads no third-party scripts, which keeps the XSS risk low. **Later hardening:** move the refresh token to an httpOnly cookie.

### Q10. Charts?
- **A. Simple in-house CSS/SVG bars (chosen)**
- B. A chart library (Recharts, Chart.js)

**Why A:** The reports need horizontal bars and won-versus-missed columns, not interactive analytics. The boss reads the numbers; the bars only support them. It is one dependency less.

### Q11. Testing?
- **A. Vitest + React Testing Library for components and the API layer, plus `npm run build` as a gate (chosen)**
- B. Also Playwright end-to-end tests now

**Why A:** It is fast and has no browser setup. End-to-end tests fit better once Phase 1 is stable.

---

## Decisions made during design and build
(The design and build steps add their own decisions here.)

### Q12. (Design) Which navigation items does each role get, and where do the account and admin screens go?
- A. A fifth tab "Hesabım" for everyone
- **B. Rep: Bugün, Teklifler, Müşteriler, Raporlar (4). Manager: the same plus Onaylar (5). The account opens from the name in the top bar; Phase 2 admin screens go under Hesabım → Yönetim (chosen)**
- C. A hamburger menu for everything after the first four

**Why B:** The 5 slots go to daily work. The account screen is used rarely, and admin screens are for managers only, so they do not need a permanent tab. Reps never see a disabled or empty Onaylar tab.

### Q13. (Design) Where does each role land after login?
- **A. Bugün for everyone; a manager also sees a "N teklif fiyat onayı bekliyor" strip there, and a manager without own quotes gets a button to Raporlar (chosen)**
- B. Managers land on Raporlar
- C. Remember the last screen per user

**Why A:** One rule is easier to explain and to test. Sales managers also own quotes. The owner reaches the reports with one tap.

### Q14. (Design) New quote: one long form or a step-by-step wizard?
- **A. One form in cards (Müşteri, Talep, Kalemler, Teslim ve ödeme, Gönderim) with a sticky save bar (chosen)**
- B. A wizard with 4–5 steps

**Why A:** After the customer is picked, the prefill fills most fields, so the rep mostly checks and scrolls. A wizard hides what is already filled and adds taps. The "Son fiyatlar" panel sits next to the form on desktop and under the lines on a phone.

### Q15. (Design) How is a quote saved and marked as sent?
- **A. One primary button "Kaydet ve gönderildi işaretle" that creates (or updates) the draft and then calls send; "Taslak olarak kaydet" is the secondary button (chosen)**
- B. Save a draft first, then open the draft and press "Gönderildi işaretle"

**Why A:** Reps record quotes that were already sent by email or WhatsApp, so "sent" is the normal case. If the send fails (for example a price below the floor), the draft is already saved and nothing is lost.

### Q16. (Design) How does a rep find their own won and lost quotes, which `/api/quotes/my-open` does not return?
- **A. The rep's quote list shows open quotes only, with a link to the Won and Missed reports; the missing endpoint is recorded as gap G2 (chosen)**
- B. Build a combined list from the won and missed report lists in the browser

**Why A:** B would put list logic in the browser and still miss NOT_QUOTED quotes. A small backend endpoint is the clean fix.

### Q17. (Design) Quote search while the backend has no text search?
- **A. Filter the loaded page in the browser by customer name and quote number; add `q` to the backend later (gap G3) (chosen)**
- B. Leave the search box out until the backend supports it

**Why A:** A rep has well under 200 open quotes, so the loaded page covers them. The box stays in the same place when the backend search arrives.

### Q18. (Design) What does the reports hub look like?
- **A. A list of 8 big cards, each with the report name and the plain question it answers; no numbers on the hub (chosen)**
- B. A dashboard with one headline number per report

**Why A:** "One screen, one job": B needs 8 API calls and turns into the 20-widget dashboard the owner cannot read. The weekly digest is the first card and already is the "overview".

### Q19. (Design) In what order are the reports listed?
- **A. Haftalık özet, Kaçan satışlar, Kazanılan satışlar, Hedef durumu, Satışçı performansı, Açık teklifler, Takip disiplini, Tekrar sipariş radarı (chosen)**
- B. The R-number order of the backend

**Why A:** This is the order of value to the owner: what happened, what we lost and why, what we won, are we on target, who is doing what. The discipline and reorder reports are the managers' working tools.

### Q20. (Design) How are money and tons rounded on screen?
- **A. Reports, lists and tiles: whole money units and tons with 1 decimal; quote detail and forms: 2 decimals and tons with 3 decimals (chosen)**
- B. Always the full backend scale

**Why A:** "1.245.300 USD" reads faster than "1.245.300,00 USD" on a report, while the quote itself must show the exact price. Rounding is for display only; the app never calculates totals.

### Q21. (Design) How is the currency TRY shown?
- **A. As "TL", with "KDV hariç" on the quote and the form (chosen)**
- B. As "TRY"

**Why A:** Turkish users read and write TL. USD and EUR keep their codes.

### Q22. (Design) Is "log follow-up" a page or a dialog?
- **A. A dialog (full screen on a phone, centred on desktop) opened from Bugün, the quote detail and the missed report (chosen)**
- B. A separate page

**Why A:** The rep stays where they were (often the Bugün list) and sees the next item right after saving. The same dialog handles "close as lost" on expired quotes.

### Q23. (Design) Customer contacts: the old contact fields or the new contacts table?
- **A. The web app writes only the new contacts table; the old fields are shown read-only as "(eski kayıt)" when there is no contact (chosen)**
- B. Edit both

**Why A:** Two places for the same phone number confuse users. The new table supports several people, roles and WhatsApp.

### Q24. (Design) Which manager actions on a rep's quote are in Phase 1?
- **A. Read, copy, "Teklif vermedik" and the order confirmation fields; reopen, reassign and revising a rep's quote move to Phase 2 (chosen)**
- B. Everything the backend allows for a manager

**Why A:** It keeps the quote screen small and keeps the rep responsible for what the customer receives. Reopen and reassign are rare, manager-only corrections.

### Q25. (Design) Which colour stands for "won"?
- **A. Blue, as the brand rule says (blue = gain, red = loss, amber = attention), always with a text label (chosen)**
- B. Green, the usual convention

**Why A:** It follows the brand palette and the designer's rules. Every coloured badge also has a word ("Kazanıldı"), so colour is never the only signal.

### Q26. (Design) How does the customer list start, given that the API only searches (at least 2 letters, 20 results)?
- **A. A big search box with autofocus and the hint "Aradığınız müşterinin adından en az 2 harf yazın."; a browse list is recorded as gap G4 (chosen)**
- B. Load the customers of recent quotes as a starting list

**Why A:** It matches the API exactly and is how people find a contact on their phone. B would rebuild a list from quotes in the browser.

### Q27. The design found 12 backend gaps (spec section 6). Do we close any before the web build?
- **A. Yes, the small read-only ones that keep the screens simple and the rules on the backend: G1, G2, G3, G4, G6, G7, G10, G12. The `developer` agent does it on the same branch, with no change to existing business rules (chosen)**
- B. None; the web works around all of them
- C. All 12, including G5, G8, G9 and G11

**Why A:** Without G1–G4 the customer screen can't show a customer's quotes, reps can't find their old quotes, and there is no plain customer list. Each of those makes the app harder for exactly the users we are designing for. G7 keeps the "expiring soon" rule on the backend. G5, G8, G9 and G11 are larger or only cosmetic and stay for later; the web works around them as the spec describes.

### Q28. The domain review noted that the boss lands on "Bugün", which shows no headline numbers. What should a manager see first?
- **A. "Bugün" stays the landing screen for everyone, and for a MANAGER it starts with a strip of 4 big numbers from the weekly digest: won tons this month against target, open quote tons, approvals waiting, missed tons this month. Each one opens its report (chosen)**
- B. Managers land on the reports hub instead
- C. A separate "Özet" (summary) navigation item for managers

**Why A:** The boss sees the money and tonnage the moment he opens the app, without learning a new screen. The navigation stays at 5 items. The numbers come from the existing weekly-digest endpoint, so nothing is calculated in the browser.

### Q29. (Build) Which endpoints and chips does the rep's quote list use now that `/api/quotes/mine` exists?
- A. Only `/quotes/my-open` with the four open chips, as the spec says
- **B. Default chip "Açık" (`/my-open`), chips Taslak / Gönderildi / Pazarlıkta (`/my-open?status=`), Kazanıldı / Kaybedildi / Süresi doldu and "Tümü" (`/quotes/mine`); search uses the server-side `q` (chosen)**

**Why:** Gaps G2 and G3 were closed in commit `fabd697`, so a rep can now find won and lost quotes without the Raporlar workaround, and text search no longer needs a browser filter. The default view stays "open quotes", which is the rep's daily question. The manager list is unchanged (`/quotes/team`).

### Q30. (Build) Customer list: search only, or also browse?
- A. Search only, with the hint "en az 2 harf yazın"
- **B. Browse all customers (Turkish order, 50 per page, "Daha fazla göster", total from `X-Total-Count`) and search from 2 letters (chosen)**

**Why:** Gap G4 is closed. A browse list is how people find a customer on a phone. Search keeps the 300 ms debounce and the term stays in the URL (`/customers?q=`). "Yeni müşteri" carries the typed name to the form (`/customers/new?name=`).

### Q31. (Build) The manager strip on Bugün: "Bu ay" (Q28) or the weekly digest?
- A. Call it "Bu ay" and show month figures
- **B. Use the weekly digest of the current week and label the strip "Bu hafta" (chosen)**

**Why:** The only endpoint with these four numbers is `weekly-digest`, which is a Monday–Sunday week. A label that says "month" over week figures would mislead the owner. The target ("Hedef: …") is not in the digest, so the won-tons tile shows tons only. If the owner wants a month strip, it needs a backend endpoint (not built). Each tile still opens its report.

### Q32. (Build) Which 401 codes trigger a token refresh?
- A. Every 401
- **B. `TOKEN_EXPIRED` and `UNAUTHENTICATED` try one single-flight refresh and repeat the request once; `SESSION_EXPIRED`, `SESSION_REVOKED` and `ACCOUNT_DISABLED` end the session at once (chosen)**

**Why:** Spec 2.5 distinguishes them: a revoked or disabled session can never be refreshed, so trying is wasted work. A network error during refresh keeps the stored token and shows "Bağlantı kurulamadı." instead of logging the user out.

### Q33. (Build) Which forms survive a session expiry or reload?
- A. Every form
- **B. The quote form (new, edit, revise) is kept in `sessionStorage` per route until it is saved; small sheets (follow-up, approval, contact) are not (chosen)**

**Why:** The quote form is the long one where typed data really hurts to lose. The small sheets take seconds to refill. A generic mechanism can be added if reps ask.

### Q34. (Build) Defaults the UI fills in the quote form.
- **A. When a customer is picked and the prefill has no currency: USD, or TL for a Turkish customer. The default place per Incoterm comes from `/quotes/defaults` and is only put in when the place is empty or still holds the previous default (chosen)**
- B. Leave the currency empty and let the backend complain

**Why:** Reps almost always quote USD or EUR; an empty currency would cost a tap on every form. The reps can change it with one chip.

### Q35. (Build) Which Incoterms show "Navlun geçerlilik tarihi" while typing?
- **A. A small constant in the form: CFR, CIF, CPT, CIP, DAP, DPU, DDP (chosen)**
- B. Wait for the backend's `freightIncluded` after saving

**Why:** The spec wants the date field to appear when CIF is picked. The list only decides which field to show; the backend still decides `freightIncluded` and checks the price. If the company's list differs, it is one constant in `QuoteForm.jsx`.

### Q36. (Build) Leaving the quote form with unsaved input.
- **A. `beforeunload` (reload, close tab), a confirm on "Vazgeç", and the form kept in `sessionStorage` (chosen)**
- B. Also block in-app navigation through the router

**Why:** Blocking router navigation needs a data router (`createBrowserRouter`); the simple `BrowserRouter` is enough otherwise. The typed data is not lost anyway because of Q33. Revisit if reps leave the form by mistake.

### Q37. (Build) "Son fiyatlar" on a phone.
- **A. A normal card under the form (not collapsible); on desktop a sticky right column (chosen)**
- B. A collapsible card under the lines

**Why:** Simplest layout that works at 360 px. The card is empty-state friendly ("Önce müşteri seçin."). A collapse toggle can be added if the card gets in the way.

### Q38. (Build) Revise with a price below the floor.
- **A. The approval request carries `proposedPrices` for the new prices, matched to the current revision's lines by position (chosen)**
- B. Ask for approval only for the current prices

**Why:** The revision does not exist yet, so the approval must say which new unit price it is for. Matching by line position is correct as long as lines keep their order, which the revise form does; added lines have no old line and are left out.

### Q39. (Build) ESLint.
- **A. Add ESLint (recommended rules + `no-unused-vars`) as a dev dependency (chosen)**
- B. No linter

**Why:** The build does not catch undefined or unused names in JavaScript, and a frontend without TypeScript depends on a linter for that. It is not part of `npm test` or `npm run build`; run `npx eslint src`.

### Open points from the domain review (to confirm with the company, not blocking)
- "Satışçı" or "Satış temsilcisi": which word does the team use? The UI uses the one in the spec; it is one change in `tr.js`.
- The backend's default place of loading, "Plant gate", is English text shown on a Turkish screen.
- Coating is single-select, so galvanized + PVC can't be recorded exactly.
- Tensile strength, coil weight and CBAM data are free text only.

## Verification run (2026-11-12, by the orchestrator)
I ran the real backend against throwaway Postgres and Redis containers, seeded 4 customers and 3 quotes through the API, and took Chrome screenshots of every Phase 1 route at 360 px and 1440 px.
- No horizontal scroll on any route at either width, and no console errors.
- Fixed: the quote detail showed "Geçerlilik 22.11.2026 ()" because the detail response has no `daysLeft`; it now shows the date alone.
- Fixed: a stray "·" after the tons in the weekly summary's "Açık teklifler" card.
- Added: `APP_API_URL` overrides the Vite proxy target. On this machine another program already listens on port 8080.
- Not checked: WCAG contrast measurement, and the browser's date picker in Turkish locale (headless Chrome ran in English, so dates in inputs showed mm/dd/yyyy; a Turkish browser shows gg.aa.yyyy).

## Turkish wording, report tables and rep page (branch feature/web-turkish-reports)

### Q40. (Build) "Satışçı" or "Satış temsilcisi".
- **A. "Satış temsilcisi" everywhere, including table headers (chosen)**
- B. Short "Temsilci" in tight places

**Why:** The user asked for it. Headers wrap on a phone and the tables turn into cards there, so no short form was needed. Closes the open point under Q39.

### Q41. (Build) Open quotes on the rep page.
- **A. Own page: `/quotes/my-open`. Another rep (manager): `/quotes/team?ownerId=` and keep the open statuses (DRAFT, SENT, NEGOTIATING) from the first 50 (chosen)**
- B. Three team calls, one per open status

**Why:** The team endpoint takes one status only. The filter only hides rows; a rep with more than 50 non-open quotes could show fewer open ones. Add a multi-status param to the backend if this matters.

### Q42. (Build) Report sort and filter state.
- **A. `sort` and `dir` in the URL like the filters; no `sort` means the server default (date, newest first) and the UI shows that column as active (chosen)**
- B. Always send `sort=date&dir=desc`

**Why:** Clean URLs and shared links. A new sort changes the query key, so the list restarts at page 0. First click on date, tons or value sorts descending, on text columns ascending. Tables turn into cards on a phone and lose the header, so a "Sırala" drop-down plus a direction button appears there.

### Q43. (Build) Filter options of the won report.
- **A. Won report keeps its fixed lists (all countries, all currencies, Incoterms) and the users list for the rep drop-down, because `WonReport` has no `filterOptions` (chosen)**
- B. Ask the backend to add `filterOptions` to the won report

**Why:** Not a blocker. The missed report uses the response's `filterOptions` for reason, competitor, country and rep. Backend gap: no `filterOptions` on `/reports/won`.

### Q44. (Build) Several currencies in one card.
- **A. The `Kpi` tile prints the caption "Farklı para birimindeki teklifler ayrı gösterilir, toplanmaz." whenever it shows more than one currency line; the weekly summary groups and the open pipeline card do the same (chosen)**
- B. Caption on the missed card only

**Why:** Same confusion can happen on every card. The Today strip shows tons only, so it needs no caption.

### Q45. (Build) Validation texts from the server.
- **A. Field errors show the backend's Turkish text; the generic "Bu alanı kontrol edin." only when the text is missing. Error codes still map to texts in `tr.js`, unknown codes show the generic Turkish text (chosen)**
- B. Always the generic text

**Why:** The backend now sends Turkish `details.fields` texts, which say what is wrong. No English fallback remains.

### Q46. (Build) Links in other reports.
- **A. Rep names link to `/reps/:repId` in the weekly summary, rep performance, follow-up discipline and reorder radar. Customer and "Teklife git" links only in missed and won (chosen)**
- B. Also add customer links to the weekly deal lists

**Why:** The digest deal lists, pipeline and approvals responses carry no `customerId`; only the rep ids were available. Quote links already exist on those rows.

## Changes requested on 2026-11-14 (orchestrator notes)
- "Satış temsilcisi" replaces "Satışçı" everywhere in the UI.
- All user-visible API texts are Turkish: error and field messages, system activity notes, the default loading places ("Fabrika", "İzmir"), the dev mock data free texts, and the dev seed user names ("Deneme Yönetici", "Deneme Temsilci Bir/İki"). Codes and field names stay English.
- **The "Kaçan tutar" card was correct, only unclear.** Each currency line is the total of the missed quotes *in that currency*, so USD and EUR are both real, separate losses. The card now shows the amount per currency in large type, with "N teklif · tons" under each one and the note "Farklı para birimindeki teklifler ayrı gösterilir, toplanmaz."
- The missed and won tables sort and filter on the server, because the lists are paged and a browser-side sort would only reorder one page. Status, reason and competitor sort by their code, not by the Turkish label, so the order may look slightly off alphabetically. This can be refined later.
- Wide report tables scroll inside their card, never the whole page.

## UX audit 2026-11-14 (ux-designer; spec `docs/features/web-ux-improvements.md`, prototype `web/prototype/ux-v2.html`)

### Q47. How do long lists page? (proposal — awaiting user approval)
- **A. Numbered pages everywhere: "51–100 / 3.719 kayıt", page buttons, page size 25/50/100 on desktop, "‹ Önceki · Sayfa 2 / 75 · Sonraki ›" on a phone; `page` and `size` in the URL (chosen)**
- B. Keep "Daha fazla göster" and add a counter
- C. Numbered pages on desktop, "Daha fazla göster" on a phone

**Why A:** One pattern on both devices; the back button and shared links restore the exact page; every list endpoint already returns a total, so no backend change is needed. B loses the position on "back" and gets slow after a few hundred rows.

### Q48. How are dates typed and picked? (proposal — awaiting user approval)
- **A. In-house `DateField` / `DateRangeField`: typed gg.aa.yyyy with an automatic mask, plus a Monday-first Turkish calendar popover (bottom sheet on a phone); month and day names from `tr.js` (chosen)**
- B. react-day-picker + date-fns Turkish locale
- C. Native `<input type=date>` with `lang="tr"`

**Why A:** C does not work (Chrome formats native date inputs by the browser language). B adds two dependencies against Q3. Typing is fastest for a rep who knows the date; the calendar is the fallback. Replaces all 15 date inputs listed in the spec, section 4.

### Q49. How does the UI handle related dates? (proposal — awaiting user approval)
- **A. Mirror the rules of `docs/features/date-rules.md` in one file (`src/lib/dateRules.js`, one entry per rule ID) as min/max on the pickers, a plain-Turkish hint with the bounds, an inline message on out-of-range input, and never clear a dependent date silently; the backend stays the authority (chosen)**
- B. Only show the backend's error after saving

**Why A:** It prevents impossible combinations before the user presses save and explains them in words. Keeping the mirrored rules in one file avoids date logic scattered through the screens; the rules themselves are owned by the business-analyst's spec.

### Q50. Should "Kesinleşmeyi bekleyen siparişler" on Bugün become a table? (proposal — awaiting user approval)
- A. Yes, a table on desktop, cards on the phone
- **B. No: on Bugün it stays a short to-do list (5 rows, each saying what is missing and with one action "Sipariş bilgisi gir"), plus "Tümünü gör"; the full list becomes a sortable, paged table with CSV in a new report page from the existing R23 endpoint (chosen)**

**Why B:** Bugün answers "what do I do today", one action per row; a table invites comparing columns, which is a report's job. On a phone a table would collapse into cards anyway. The volume problem (a manager saw 4.299 team rows) is solved by own data + cap + link, not by layout.

### Q51. What does the redesigned Bugün show? (proposal — awaiting user approval)
- **A. Order: Aranacaklar, Süresi bitmek üzere, Kesinleşmeyi bekleyen siparişler, Süresi doldu (son 7 gün); max 10 rows per section (orders 5) with "Tümünü gör (N)"; a "Bugünün işi" counter line; outline "Takip gir" (one primary per screen); errors per section. Manager: "Bu hafta (dates)" strip, an "Ekip" card with three linked team counts, then his own sections with `ownerId = me` (chosen)**
- B. Keep today's layout and only fix the manager's order list

**Why A:** With real volumes (431 due quotes, 4.299 team orders) today's page never ends and hides three of four sections. Capping and counting keep the whole day on about three screens.

### Q52. Customer list filters and sort. (proposal — awaiting user approval)
- **A. Filters Ülke, Segment, Satış temsilcisi (manager), Son teklif (30 gün / 90 gün / 6 aydan eski / hiç), Açık teklif (var / yok); sort by Firma, Ülke, Son teklif, Son sipariş, Açık teklif, Son 12 ay ton; new columns from the backend (chosen)**
- B. Only Ülke and Segment

**Why A:** These are the questions reps and the owner ask ("which German distributors got no quote for 6 months?", "who buys most?"). All filtering and sorting on the server (BE-05).

### Q53. Default sort of the manager's quote list and the customer's quotes. (proposal — awaiting user approval)
- **A. Newest sent first (`sentAt desc`) with server-side sortable columns (chosen)**
- B. Keep `validUntil` ascending

**Why A:** B puts 2022 quotes on page 1 of "Tümü" and on top of every customer page. The rep's "Açık" list keeps `validUntil` ascending (soonest expiring first is right for open quotes).

### Q54. Phone report filters. (proposal — awaiting user approval)
- **A. One button "Filtrele (n)" opening a sheet, with active filters as removable chips (chosen)**
- B. Keep the stacked drop-downs

**Why A:** Seven stacked drop-downs push the first number ~600 px down on a 390 px phone.

### Q55. The "%2.190" percent on Takip disiplini. (proposal — awaiting user approval)
- **A. Backend sends `expiredWithoutContact.percent` as a ratio like every other percent (spec 2.3); the frontend formats it unchanged (chosen)**
- B. Frontend adds a "percentage points" formatter for this one field

**Why A:** One contract for all percentages avoids the same bug elsewhere. B is the fallback if the backend change has to wait.

### Q56. Rep performance sorting. (proposal — awaiting user approval)
- **A. Sort in the browser, because the list is complete and small (≤ 30 rows, not paged), by tons, counts and win rate; never by money (chosen)**
- B. Add server sort

**Why A:** The "server-side sort" rule exists for paged data; sorting a complete list does not calculate anything. Money is excluded because rows have several currencies.

## User approval (2026-11-14)
The user approved all proposals Q47–Q56, all batches B1–B6 in docs/features/web-ux-improvements.md, and the missing date rules in docs/features/date-rules.md. Answers to the open questions:
- **Should very old unconfirmed orders be closed automatically?** Yes. The business analyst writes the exact rule, and the domain expert reviews it.
- **Back-dating limit?** The domain expert's suggestion: a setting with a default of 7 days and a maximum of 21 days, for trade fairs and customer trips.
- **Is 180 days the right window for "Son teklif" in the customer filters?** Yes.

## Build decisions for batches B1 and B2 (2026-11-14)

### Q57. Manager strip on Bugün: heading, "≥" and number size.
- **A. Visible heading "Bu hafta (10–16 Kasım)" from `weekStart`/`weekEnd` of the digest; "≥" is a small prefix on the same line (`Kpi prefix`); the number is `white-space: nowrap` and its font size follows the tile width with a container query, `clamp(16px, 13cqw, 34px)`; 2 columns below 768 px, 4 from 768 px (chosen)**
- B. `clamp(22px, 2.4vw, 34px)` as in the proposal

**Why A:** `vw` does not know the tile width. With a sidebar and four tiles, "1.773.669,1 t" at 22 px is wider than a tile between 768 and 1100 px. The container query fits any tile; the number only gets smaller when it must. The week range is formatted by `formatDayRange` (same month "10–16 Kasım", else "30 Kasım – 6 Aralık").

### Q58. Takip disiplini percent (F06, BE-10).
- **A. `formatFollowUpPercent` in `lib/format.js` formats percentage points ("21.9" → "%21,9") (chosen)**
- B. Wait for the backend ratio

**Why A:** the wrong number is visible today. When BE-10 sends a ratio, change that one export to `formatPercent`; `Snapshots.jsx` already calls only `formatFollowUpPercent`.

### Q59. DateField and DateRangeField behaviour.
- **A. As in section 4 of the proposal, with these simplifications (chosen):**
  - The value is emitted as soon as a full date with a four-digit year is typed (no wait for blur), so a click on "Kaydet" or Enter never sees an old value. Unreadable text is checked on blur and Enter; the typed text is never cleared or clamped.
  - A field reports its problem to the form (`onErrorChange`). Unreadable text blocks every save; a date outside its rule bounds blocks the send/revise and the sheets, but not "Taslak" (a draft may be incomplete). The field shows the reason, the form shows "Tarih alanlarını kontrol edin."
  - The calendar has a days view and a months view (title button, year arrows). There is no separate year list; PageUp/PageDown (Shift = year) and the year arrows reach any year.
  - The range field shows one month, not two side by side. After a day is picked for Başlangıç, the Bitiş calendar opens. Days before Başlangıç are greyed in the Bitiş calendar.
  - Reports (`requireBoth`) only reload when both ends are set and Bitiş ≥ Başlangıç; the team quote filter may have one end. Report ranges are limited to 5 years (D26).
  - The popover is rendered in a portal (never clipped by a sheet), fixed under the field on desktop and a bottom sheet below 768 px (CSS only).
- B. A date library

**Why A:** same behaviour with ~500 lines and no dependency (Q3). The simplifications keep the keyboard path complete and avoid a second popover design.

### Q60. Date bounds live in `lib/dateRules.js`.
- **A. One entry per field with the rule IDs of date-rules.md (D1, D2, D3, D5, D8, D10, D15, D16, D17, D25, D26); forms call `boundsFor(field, context)`; reasons are Turkish texts in `tr.js` (`t.dates.reasons`) (chosen)**
- B. Bounds inline in each form

**Why A:** the same `sentAt` rule now serves the quote form, the revise form and the "Gönderildi işaretle" sheet. Details:
- Back-dating window: `backdateDaysFrom(defaults)` reads `maxBackdateDays` from `GET /quotes/defaults` when the backend sends it (1–21), else **7**. The backend does not expose it yet (assumption; if the setting is raised, a rep who needs more is blocked in the UI until the field exists).
- `inquiryReceivedAt` min is the quote's creation date − 14 (defect 3 of date-rules.md), today − 14 for a new quote.
- Follow-up date max (`validUntil`) is applied in the follow-up sheet only. In the send forms the validity end depends on the validity days, which the backend owns.
- Not built yet: `contactedOn` on the follow-up (D13/D14, needs the backend field), business-day quick chips (D9), L/C and loading dates (D32/D33, no web fields).

### Q61. Soft warnings after a save.
- **A. `lib/warnings.js` `extractWarnings(response)` takes every `warnings[]` entry that has a Turkish `message`, without looking at the code; `WarningsNote` shows them as an amber note. The quote form passes them to the detail page through router state; the send sheet, follow-up sheet and order card keep them from their responses; the detail page also shows `warnings` of the loaded quote (chosen)**
- B. A table of known codes

**Why A:** the backend adds codes (FOLLOW_UP_WEEKEND, PAYMENT_BEFORE_PI, ...) without a UI change. `TRADE_MEASURE` and `MELT_COUNTRY_MISSING` keep their own wording on the detail page and are skipped by the generic note. A warning never blocks and is not a toast (it stays until the next action).

### Q62. Small layout decisions of B1.
- "Takip gir" is an outline (`secondary`) small button. A compact row on a phone makes the link `display: contents`, so "amount + tons" and the action share the last line.
- The quote form: "Vazgeç" moved to the page header, "Taslak olarak kaydet" is the short visible text "Taslak" (accessible name keeps the full text), so the sticky bar is one row; the tab bar is hidden on `/quotes/new`, `/quotes/:id/edit`, `/quotes/:id/revise` (`.shell.no-tabs`).
- All chip rows wrap (`scroll` prop kept for compatibility, it no longer scrolls).
- Counts are formatted in `Card count`, `Kpi value` (numbers), the tab badge and the `tr.js` sentence functions (local `Intl.NumberFormat('tr-TR')`; `tr.js` cannot import `format.js`, which imports it).
- Login: the button is never disabled; empty fields get "E-posta adresinizi yazın." / "Şifrenizi yazın." on submit.

### Q63. Numbered pages instead of "Daha fazla göster" (B3).
- **A. `Pagination` + `usePaging` (page 1-based in the URL, `size` only when not the default), range line "51–100 / 3.719 kayıt" above and below, old page stays visible with a thin loading bar (`keepPreviousData`), page beyond the last jumps to the last page, focus moves to the list wrapper after a page change (chosen)**
- B. Keep "show more" with a counter

**Why A:** back button, reload and shared links restore the exact page. Details:
- `useUrlFilters().setMany` deletes `page` whenever another key changes, so every filter or sort returns to page 1.
- Sizes: 25/50/100 (approvals 10/20/50); customer detail card, rep page and approvals default to 20; the size selector is hidden on a phone.
- Report pages (missed, won): the whole response is re-read per page (summary tiles included, same numbers); BE-09 `listOnly` is not built.
- Quotes (S4): "Teklif no" sorts by `sentAt` (the API has no quote-number key). Rep "Açık" keeps the server default (`validUntil` asc), every other list defaults to `sentAt` desc. "Takibi gelenler" and "Süresi bitmek üzere olanlar" are two checkboxes (`followUp=due`, `expiring=soon`), reachable from Bugün.
- Rep page for a manager asks `/quotes/team?status=DRAFT&status=SENT&status=NEGOTIATING` instead of filtering a page in the browser.

### Q64. Bugün redesign (B4).
- **A. Four sections in the order Aranacaklar, Süresi bitmek üzere, Kesinleşmeyi bekleyen siparişler, Süresi doldu; caps 10 / 10 / 5 / 10 via `limit` and `size`; full counts from `counts` and `totalItems`; per-section loading and error; "Bugünün işi" jump line; manager sees strip, then the "Ekip" card (`/me/badges` team counts), then own sections (chosen)**
- B. A table for the orders

**Why A:** Bugün is a to-do list; the table lives in `/reports/orders`.
- "Tümünü gör" goes to `/quotes?followUp=due`, `/quotes?expiring=soon` and the order report; the order report period is limited to 5 years, so the link uses a custom range of the last 1825 days (`allOrdersLink`). The expired section has no link (no matching list); it prints "İlk 10 kayıt gösteriliyor".
- A quote in both `due` and `expiringSoon` is hidden in the second section only if it is among the loaded due rows; the section count is the API count. With a cap this can leave a duplicate beyond row 10 (rare).
- The "Onay bekleyen fiyatlar" card at the bottom is replaced by the Ekip card. Empty state for a rep uses a secondary button so only one primary exists.
- Order rows show `missing` codes as badges and the outline action "Sipariş bilgisi gir" (`/quotes/{id}#siparis`, the order card scrolls into view).
- Auto-close hint: amber badge "{n} gün içinde otomatik kapanacak" / "Bugün otomatik kapanacak" only when `autoClosingSoon` and `autoCloseOn` are present; n is the day difference to today (display only, `daysUntil`). The quote detail order card shows "Bu sipariş {tarih} tarihinde otomatik kapatılacak." and, for an auto-closed order, "Siparişi geri al" (note required, `POST /order/restore`); `AUTO_CLOSED` is not offered in the manual cancel reasons. The won report prints `summary.autoClosed`.
- `maxBackdateDays` from `/quotes/defaults` was already read by `backdateDaysFrom`; only the comment changed.

### Q65. Müşteriler filters and sort (B5).
- **A. Server filters/sort/paging; filter options from `GET /customers/filter-options`; plain drop-downs (not searchable); phone: "Filtrele (n)" sheet, removable chips, "Sırala" select; phone card = name + one left-aligned meta line (chosen)**
- B. Searchable country select

**Why A:** a plain select with ~40 countries is enough and keeps one component; revisit if reps complain. Search results are paged like the browse list; the "İlk 20 sonuç" text is gone. The Satış temsilcisi filter and column exist only for a manager and `ownerId` is never sent for a rep.

### Q66. Report polish (B6).
- Phone report filters (missed, won, reorder) sit behind `FilterPanel` ("Filtrele (n)" sheet, chips, clear link). Period chips stay visible.
- Missed: top 5 reasons + "Tüm nedenler (N)". **"Neden girilmedi" is an amber note, not a filter**: the backend rejects `reason=NO_REASON_YET` (enum `LostReason`), so there is nothing to filter by. Backend gap.
- Weekly summary: titles use the `*Count` fields, "Tümünü gör (N)" links to the matching report (expiring quotes and top deals have no matching list: caption "İlk 10 kayıt gösteriliyor").
- Granularity chips: removed from Takip disiplini and from the manager view of rep performance (no bucket list there); labelled "Gruplama" where buckets are shown (rep's own performance).
- Rep performance (manager table, complete list): sorted in the browser by tons, win rate and counts (default Kazanılan ton, high to low); never by money.
- Reorder radar: status chip, sort (customer, last order, expected order, 12-month tons) and paging on the server; without a sort the server default order is kept.
- Takip disiplini uses `expiredWithoutContact.ratio` (falls back to `percent` points when the ratio is missing).

## Redesign decisions (2026-11-23)
The product owner found the UI not clean enough for non-technical sales reps and managers. CRM research: docs/design/crm-ui-research.md. The owner asked which direction I prefer, then said "implement".

### Q67. Which CRM is the model?
- **A. Pipedrive as the main model (sales-first, few screens, overdue items red and on top), plus: the Close daily focus list with "Sıradaki" on Bugün, the HubSpot three-part record page (facts / history / related), the Salesforce stage bar on the quote page, and Attio's flat, light look with a side panel for opening rows. The look stays the company's own (chosen)**
- B. Attio-like flexible tables
- C. HubSpot-like dashboards

**Why A:** Pipedrive is built around "what's the next step on this deal", which is what reps and the boss need. The borrowed patterns each fix one specific problem found in the review.

### Q68. Visual system
- **A. Calm and flat: light neutral sidebar with the real logo, brand blue only for the active item and primary buttons, semantic colours only (red = overdue/lost, amber = attention, green = won, grey = closed), one status style, no cards inside cards, desktop tables at 14 px with one-line rows, large touch targets kept on phones (chosen)**

### Q69. Bugün
- **A. Focus list grouped into Gecikmiş / Bugün / Bu hafta, one line per item, quick actions (Takip gir, Ertele, Kapat), a "Sıradaki" flow, and items more than 30 days overdue collapsed into one line "Eski gecikmiş: N – gözden geçir" (no bulk close for now) (chosen)**

### Q70. Quote page
- **A. Stage bar (Taslak › Gönderildi › Pazarlık › Kazanıldı / Kaybedildi) with the 2–3 currently valid actions in the header; then key facts, lines and history, and related customer information (chosen)**

### Q71. Global search and the pipeline board
- **A. Global search (top bar, Ctrl+K) now; the pipeline board later as a second view (chosen)**

### Q72. Charts
- **A. Five chart types with fixed meanings, all in tons (money is never summed across currencies):**
  - horizontal bars, sorted largest first, with values printed on the bars (max 7 + "Diğer");
  - won-versus-missed columns per month;
  - a progress bar against the target;
  - big numbers with a comparison arrow;
  - one stacked "where did the quoted tons go" bar (won / missed / open).

  **No pie, donut, gauge, 3D, area, dual-axis, scatter or radar charts. Labels on the bars instead of legends. Same colours everywhere: green won, red missed, grey open, blue neutral (chosen)**

### Q73. Prototype or build?
- **A. Build directly on branch `feature/web-redesign`; the owner reviews in the browser (chosen by the owner)**

## Redesign build decisions (2026-11-23, spec `docs/features/web-redesign.md`)
Design choices made while writing the build spec. Each can be changed after the owner's browser review.

### Q74. Font
- **A. Keep the system font stack, led by "Segoe UI", with tabular numerals for every number (chosen)**
- B. Self-host Inter (one variable woff2 with Turkish characters, ~300 KB)

**Why A:** the owner and the reps use Windows and Android, where Segoe UI and Roboto are already clean and support tabular numerals. Inter would add a download on phones at trade fairs for little visible gain. The "calm" look comes from size, weight and spacing, not the typeface.

### Q75. Status colours
- **A. One dot + text style. Open statuses (Taslak, Gönderildi, Pazarlıkta) are grey; won is green; lost is red (filled dot); expired is red (ring); neutral closed is a grey ring. Replaces Q25 (won = blue) (chosen)**
- B. A colour per status

**Why A:** Q68 reserves colour for meaning. If open statuses were coloured, every row of the open-quotes list would carry a colour and the one real signal (the overdue follow-up) would drown. The text always names the status, so the dot never carries meaning alone.

### Q76. Density switch
- **A. Phone sizes below 768 px; desktop sizes from 768 px; `(pointer: coarse)` raises all controls to 44 px on tablets (chosen)**
- B. Desktop density only from 1024 px

**Why A:** a 768–1023 px window on a laptop deserves the dense table, and a tablet still gets touch-size targets through the pointer query.

### Q77. Saved views
- **A. Fixed presets in code (`view` in the URL), tabs on desktop and a "Görünüm" sheet on a phone (chosen)**
- B. User-saved views stored on the backend

**Why A:** the reps need five or six obvious views, not a view editor. Presets need no backend and still survive reload and sharing. On a phone, six tabs would wrap into two rows, so a single "Görünüm: Açık ▾" button shows the choice instead.

### Q78. Side panel behaviour
- **A. A right drawer without backdrop, 480/560 px, `?open={id}` in the URL; the list stays clickable; phones open the full page instead (chosen)**
- B. A modal drawer with a backdrop

**Why A:** the point of the drawer is not losing your place in a long list, so the list must stay usable. On a 390 px phone a drawer would cover the whole list anyway.

### Q79. Where Bugün's groups come from
- **A. A new read-only endpoint `GET /api/quotes/my-focus` (BE-12) that puts each quote in exactly one group with one reason (chosen)**
- B. Merge `/my-follow-ups` lists in the browser

**Why A:** which group and which reason a quote gets is a business decision (precedence between "overdue" and "expires today"), and with capped lists the browser cannot de-duplicate correctly (the Q64 duplicate problem). Orders awaiting confirmation and recently expired quotes stay as their own groups, because their actions differ.

### Q80. Ertele (postpone)
- **A. A new write endpoint `PATCH /api/quotes/{id}/next-follow-up` (BE-13) that records a RESCHEDULE activity and does not count as a follow-up; no undo (chosen)**
- B. Reuse `POST /follow-ups` with outcome "Cevap yok"

**Why A:** B would log a customer contact that never happened and inflate the follow-up discipline report. There is no undo, because the old date is usually in the past and rule D8 rejects past dates.

### Q81. "Sıradaki" flow
- **A. After saving a follow-up opened from a Bugün group, the sheet loads the next item of that group (queue snapshot, max 10), with "Atla" and "Bitir" (chosen)**
- B. Close the sheet and highlight the next row

**Why A:** this is the Close "Next lead" pattern. The rep works through the day without going back to the list. A snapshot queue avoids loops when a saved quote stays due.

### Q82. The manager's Bugün
- **A. A selector "Ekip / Benim listem / Satış temsilcisi"; default "Ekip"; another rep's list is read-only (chosen)**

**Why A:** the owner has no quotes of his own, so "Ekip" is the useful start, and the last choice is remembered. The backend lets only the owner log follow-ups, so a rep's list must not show actions the manager cannot use.

### Q83. Chart details beyond Q72
- **A. (1) Counts are allowed in bars when the question is about work (overdue follow-ups per rep, quote age); volume charts stay in tons. (2) Ordered buckets (quote age) keep their natural order instead of largest first. (3) "Diğer" after 7 bars is a "Diğer {n} … – göster" row that expands the rest; a summed "Diğer" bar is drawn only if the API sends the sum (chosen)**

**Why A:** (1) an overdue follow-up has no tonnage meaning. (2) Sorting age buckets by size would hide the age story. (3) The UI never sums figures.

### Q84. Won-versus-missed columns
- **A. Shown on Kazanılan and Kaçan satışlar when the period spans two or more months; on a phone the columns become per-month rows with two labelled bars; the last month's columns carry the words "Kazanılan" / "Kaçan" instead of a legend (chosen)**

**Why A:** one month gives one pair of columns, which says nothing the big numbers do not already say. Until BE-15 exists, the data comes from the won and missed reports with `granularity=MONTH&size=1`, paired by month.

### Q85. Logo
- **A. The company's PNG logo (no hot-linking); 28 px in the desktop sidebar, 24 px in the tablet/phone top bar, 40 px on the login page (chosen)**

_Public copy: the logo is not included; a text wordmark (`.wordmark`, the app name) takes its place at 18 / 16 / 24 px._

### Q86. Row actions on phone cards
- **A. Only Bugün shows action buttons on phone cards ("Takip gir", "Diğer"); Teklifler, Müşteriler and report cards open the record, where the actions are (chosen)**
- B. Show the row action on every phone card

**Why A:** a 44 px button on every card doubles card height and brings back the noise the redesign removes. Bugün is the to-do list where acting from the list is the job.

### Q87. (Orchestrator) Should "Ertele" (postpone) have a limit?
- **A. Always allowed, but from the 2nd postponement in a row without a logged contact, a short reason is required. The history shows each postponement, so the manager can see quotes that keep being pushed (chosen)**
- B. Unlimited, no reason
- C. Hard limit of 3

**Why A:** Postponing is normal (the customer asks to call next week), but endless silent postponing hides dead quotes. A reason costs the rep a few seconds and gives the manager the signal.

### Q88. (Orchestrator) In the "where did the quoted tons go" bar, where does the unwon part of a partial win go?
- **A. Into "Kaçan" (red), the same as the R3 partial-win shortfall, with the label "kısmi kazanımda kalan" in the detail line (chosen)**
- B. A separate fourth segment

**Why A:** For the boss, tons quoted but not ordered are missed tons. A fourth colour would break the green/red/grey rule.

### Q89. (Orchestrator) Which view does a manager see first on Bugün?
- **A. "Ekip"; the last choice is remembered on that device (chosen)**
- B. "Benim listem"

**Why A:** The boss opens the app to see the team. A manager who also sells switches once, and the choice is remembered.

### Q90. (Build, V1–V8) View tabs are buttons with `role="tab"`
- **A. Tabs are `<button role="tab" aria-selected>`; the view is in the URL (`view=`) either way (chosen)**
- B. Tabs as links

**Why A:** the spec asks for links; buttons give the same keyboard behaviour with no extra markup, and a view change must also reset sort and the side panel, which is simpler in one handler.

### Q91. (Build) Row click uses a real link plus a row handler
- **A. The first cell holds a router `Link` (`data-row-link`), a plain click opens the side panel, Ctrl/Cmd/Shift/middle click keeps the normal link; the `<tr>` click opens the panel when the click is not on a control (chosen)**

**Why A:** new-tab use and keyboard Tab stay native; focus returns to `[data-row-link]` when the panel closes. The list URL a record was opened from goes in router state (`from`), used by the record page's back link.

### Q92. (Build) Customer page quote view
- **A. The customer page's "Teklifler" section defaults to "Tümü" (newest first); "Açık" is the other tab (chosen)**
- B. Default "Açık"

**Why A:** nothing is hidden on arrival and the old behaviour and test intent (all own quotes, newest first) stay.

### Q93. (Build) Only one coloured signal per quote row
- **A. `rowSignal(q)` picks overdue (red) > validity within 3 days (amber) > freight expired (amber); the table shows red in "Sonraki takip" and amber in "Geçerlilik" only when it is the row's single signal (chosen)**

**Why A:** matches section 1.2; every other flag lives in the side panel or the record page's warnings line.

### Q94. (Build) Approvals need the quote for currency and total
- **A. The approval side panel reads `GET /quotes/{quoteId}` once per opened row (gap G5, BE-17 not built); the list itself loads nothing per row (chosen)**

### Q95. (Build) Month columns fallback until BE-15
- **A. `useMonthlyTons` pairs `/reports/won` and `/reports/missed` with `granularity=MONTH&size=1` by `bucketStart`; shown only when the period spans two or more calendar months (chosen)**

**Why A:** as in 6.2. The missed bucket's tons are read from `missed.tons` (spec), falling back to `figures.tons`.

### Q96. (Build) Not built in this round (all of it was built later: see Q97 to Q101)
- Bugün focus list, Ertele (BE-13), queue mode of the follow-up sheet and the manager "Ekip" view (V6/V7); `OutcomeBar` is built and tested but not placed (needs BE-16); the report record tables (Kaçan, Kazanılan, Siparişler, Radar) keep the flat `.tbl` and do not yet open the side panel; "Takibi ertele" is missing from the quote page header for the same reason.

### Q97. (Build) Ertele: quick choices act at once, the reason sheet only when needed
- **A. A quick Ertele item calls `PATCH /quotes/{id}/next-follow-up` with the item's `version`; when `consecutivePostpones >= 1` (Q87) it opens `PostponeSheet` with the date pre-filled and a required reason instead; "Tarih seç…" always opens the sheet (a sheet, not a popover, so the same component serves the quote page header) (chosen)**
- B. A popover for the date as drawn in 4.2

**Why A:** one component for Bugün and the quote page; the 2nd-postponement rule needs a text field either way. The backend text of a failed quick item is shown as a toast. The menu is hidden when `validUntil` is today or earlier (D8); `followUpReschedule` is the new date rule (today .. `validUntil`).

### Q98. (Build) Queue mode is a separate controller, the sheet stays the same
- **A. `FollowUpQueue` holds a snapshot of the group (clicked item to the end, max 10) and renders `FollowUpSheet` with `key={id}` plus a `queue` prop (title "(k / n)", saved line, footer Bitir / Atla / Kaydet); a remount resets the form, and the channel stays remembered in `localStorage` (chosen)**

**Why A:** no reset logic inside the long form. "Atla" clears the saved line; after the last item a small "Bu gruptaki işler bitti." sheet with "Listeye dön" closes the flow. Every save invalidates the `focus` queries, so counts are right when it ends. Kapat → Kazanıldı/Kaybedildi use the same queue with `initialOutcome`.

### Q99. (Build) Bugün details
- Manager selector is the same on phone and desktop: two toggle buttons (Ekip, Benim listem) and a select for one rep (not a single full-width select on a phone; it wraps at 360 px).
- URL `?who=team|me|rep&repId=`; the last choice is stored as JSON in `app.today.who`; the URL wins over the stored value; a rep id without a `who=rep` falls back to Ekip.
- "Ekip" shows only the team blocks (4.5); the manager's own orders belong to "Benim listem". "Tümünü gör" and the old-backlog link carry `ownerId=me` or the rep id for a manager so Teklifler shows the same scope.
- A focus failure replaces the three work groups (and Gecikmiş/Bugün/Bu hafta/Süresi doldu) by one error line; the orders group loads and fails on its own.
- The order auto-close hint stays (appended to the reason cell, full text in the title); it exists only while the API sends the fields.
- Group choices open/closed live in `sessionStorage` `app.today.open`; the first non-empty group (including orders) is open until the user chooses.

### Q100. (Build) Report record tables
- **A. `ReportTable` (DataTable + `?open=` side panel) for Kaçan, Kazanılan, Siparişler (quote drawer) and Radar (customer drawer); the customer name is the row link to the quote or customer page; the rep link stays; "Teklife git" is gone (the row replaces it); "Kaybedildi olarak kapat" and "Sipariş bilgisi gir" are row actions (chosen)**

**Why A:** same pattern as Teklifler. The customer-page link of Kaçan/Kazanılan/Siparişler rows is reachable from the drawer.

### Q101. (Build) BE-15/16/17 wiring
- `useMonthlyTons` is one call to `/reports/monthly-tons` with the page's period and filters (Q95 fallback removed). `OutcomeBar` sits above the table on Satış temsilcisi performansı (`/reports/quoted-outcome`, `repId` only for a manager), with segments Kazanıldı / Kaçtı / Açık / Diğer; it fails on its own. The approval panel reads `currency`, `quoteTotal`, `totalTons`, `tonsIncomplete` from the approval item (Q94 superseded).
- `--c-on-color` is the new token for text on filled colours; no raw hex remains in the CSS outside `tokens.css`.

### Q102. (Orchestrator, 2026-11-29) Fewer subagents, know-how in skills
Based on Anthropic's article "Building agents: When to fold subagents into your main agent loop" and this project's own experience (lost detail between spec, screen spec and code; stalled subagents finished by the main session).
- **A. Hybrid (chosen):** `business-analyst` and `ux-designer` are folded into the main session as the `sales-spec` and `sales-ux` skills. `domain-expert` stays a read-only subagent (independent review). `developer` and `frontend-developer` stay for larger or parallel work and preload `sales-backend` / `sales-web` (+ `sales-ux`); small work is done in the main session. Agent memories were merged into the skills' `pitfalls.md` files.
- B. Keep all five subagents.
- C. Fold everything into the main session.

**Why A:** specs and screen design need the user's decisions from the conversation; reviews need a fresh context; big builds would flood the main context. **Check:** on the next `/spec` and the next screen change, compare review gaps and browser-found bugs with earlier rounds; bring a subagent back (git history) if the folded version does worse.
