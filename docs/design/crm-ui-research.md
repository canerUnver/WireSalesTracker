# CRM UI research: what the best CRMs do, and where our web app differs

Date: 2026-11-23. Status: research only, nothing implemented.
Question from the product owner: "The UI should be clean and understandable for sales reps and managers. Investigate the best CRM UIs."

## 1. Short answer

The best-rated CRM interfaces (Pipedrive, Attio, Close, HubSpot's record page) feel calm because they show **less at once**:
- the layout is flat and neutral;
- colour appears only where it means something;
- lists are dense and have one row per record;
- every record page uses the same "header + timeline + side panel" layout;
- each person starts the day from one focused to-do list.

Our app has the right content but a heavy look. It has a large blue sidebar, cards inside cards, many coloured badges per row, oversized type in tables, and up to 250 px of filters above the data.

**Recommendation:** keep the features and redesign the *visual system* and *three screen patterns* (list, record, today), following Pipedrive and Attio.

## 2. What the leaders do (with evidence)

| Product | What reviewers praise | Pattern worth copying |
|---|---|---|
| **Pipedrive** | Its visual pipeline is called "best-in-class" by reviewers. It is built around "activity-based selling". | Deals as cards in stage columns. A deal with an **overdue next activity gets a red icon and sorts to the top** of its stage. Pulse feed: one place for past-due follow-ups and "deals without a next step". |
| **Attio** | The interface gets the most praise for look and feel: "clean, fast"; "navigation is logical, record views uncluttered". | **Flat design:** cards appear only in the record's highlights section; everything else is plain rows. Saved table views remember columns, sort, filter and grouping. Each row opens a record page with a right sidebar of collapsible sections. |
| **Close** | "Pretty clean and simple with not too many buttons everywhere." | The **Inbox** holds today's tasks and missed contacts in one list. A **"Next lead"** button walks the rep through the queue without going back to the list. **Smart Views** are saved filters in the left menu, one click each. Managers can switch to a rep's inbox. |
| **HubSpot** | Easy to start with; it gets cluttered as modules are added. That is a warning for us too. | **The record page standard:** left = key facts and actions; middle = timeline of activities; right = associated records (company, contacts, deals) as collapsible preview cards. |
| **Salesforce (Path)** | The rest of Salesforce is heavy, but **Path** is widely reused. | A **stage bar** across the top of a record (one chevron per stage), showing at most about **5 key fields** and short guidance for the current stage. |
| **Bigin (Zoho)** | Built for small firms leaving spreadsheets; quick to learn for non-technical users. | A **single pipeline and a short menu**. It deliberately leaves features out. |

Data-table practice:
- Right-align amounts and quantities, and align each header with its column.
- Keep the header sticky.
- Put row actions in a last column, or reveal them on hover.
- Keep rows the same height; move extra detail into a side panel instead of adding lines to every row.

## 3. Where our app differs (from screenshots of the current build, 1440 px and 390 px)

| # | What we do now | Why it feels "not clean" | What the leaders do |
|---|---|---|---|
| 1 | A solid dark-blue 240 px sidebar; the logo is the placeholder text "TS Tel Satış". | The heaviest element on every screen is the navigation, not the work. | A light, neutral sidebar. Brand colour only on the active item and the primary button. The real logo. |
| 2 | Tables, lines and history sit inside white cards on a grey page, and the quote lines are **cards inside a card**. | Borders everywhere; the eye keeps hitting frames. | Flat page, a single table or panel, thin dividers (Attio: "flat everywhere except highlights"). |
| 3 | Several colours per row: red triangle text, amber chips ("Geçerlilik: süresi doldu", "Navlun süresi doldu"), blue outlined status, blue links. | Everything shouts, so nothing stands out. | One status pill per row in one consistent style. Red is kept for a single "overdue" signal. Details go to the record. |
| 4 | Body text of 16 px or more and 44 px buttons on desktop, too. A quote row is 3 lines (customer / country / product), so about **5 quotes fit on a desktop screen**. | Feels like a mobile app blown up; managers can't scan. | Desktop tables at 14 px, one line per row of about 44 px, 12–15 rows visible. Large touch targets only on phones. |
| 5 | Above the quote table: a full-width search box, 8 status chips and two checkboxes, about 250 px before the first row. | Users see controls first, data second. | One toolbar line: search, **saved views as tabs** ("Açık", "Takibi gelen", "Süresi bitiyor", "Kazanılan"), a "Filtre" button, and the count on the right. |
| 6 | Bugün: one long list of 864 "Aranacaklar", each row with 3–4 badges and its own button. | Overwhelming. A rep can't finish it, so they stop opening it. | A Pipedrive/Close-style **focus list** (see 4.3 below). |
| 7 | Quote detail: three huge number tiles, a single "Kopyala" button, a meta line of small grey text, and the stage hidden in a small badge. | The main question, "where is this deal and what do I do next?", has no answer at the top. | **Stage bar plus next actions in the header**, then key facts, timeline and related records (HubSpot + Salesforce Path). |
| 8 | Customer names, quote numbers and rep names are all blue links. | Blue text everywhere reads as noise. | Names in normal ink colour; the whole row is clickable, with a hover highlight. |
| 9 | No global search. | Finding a customer means going to Müşteriler first. | A search box in the top bar (and **Ctrl+K**) that finds customers, quotes and contacts. |
| 10 | Opening a record leaves the list. | Reps lose their place in long lists. | A **preview drawer** (Attio/HubSpot) opens on the right; Esc returns to the list. |

## 4. Proposed direction (for approval before any design work)

### 4.1 Visual system "calm and flat"
- **Colours:**
  - Background white with a light grey `#F7F8FA` canvas.
  - Neutral sidebar with ink text; Brand blue `#26418F` only for the active nav item, primary buttons and focus.
  - Semantic colours only: red = overdue or lost, amber = needs attention, green = won, grey = closed.
- **Type:** Inter 14 px for tables and meta text on desktop, 15–16 px for forms and on phones, tabular numerals for all numbers.
- **Status:** one style, a small dot plus text ("● Pazarlıkta"), the same colour everywhere for the same status.
- **Frames:** no cards inside cards. Tables sit directly on the page under a sticky header, separated by 1 px dividers.
- **Density:** desktop rows about 44 px and one line; phones keep 44 px touch targets and card rows.

### 4.2 List pattern (Teklifler, Müşteriler, report records)
- **Toolbar:** title and count, then one row with a search box, **view tabs** and a "Filtre" button that opens a popover. Active filters show as removable chips.
- **Table:**
  - One line per row.
  - Secondary info, such as country or product, in muted text on the same line or in the drawer.
  - Amounts right-aligned with their currency.
  - Row actions in the last column, shown on hover on desktop and always on phones.
- **Opening a row** opens the **preview drawer**; "Tam sayfa aç" opens the full record.

### 4.3 Bugün as a focus list (Pipedrive Pulse + Close Inbox)
- **Groups:** **Gecikmiş**, **Bugün**, **Bu hafta**, each collapsed to its count except the first.
- **One line per item:** customer, quote no, amount, why it's here (one reason only, e.g. "9 gün gecikti").
- **Quick actions** on every line: **Takip gir**, **Ertele** (tomorrow, next week) and **Kapat** (won/lost).
- **"Sıradaki"** (next): after logging a follow-up, the next item opens automatically, so a rep can work through the list without returning to it.
- **Old backlog:** items more than 30 days overdue go into one line, "Eski gecikmiş: 812 teklif – toplu kapat / gözden geçir", instead of hundreds of rows. This needs a product decision (see 6).
- **Manager:** the same page, with a rep selector ("Ekip" or one rep's view, as in Close) above the team strip.

### 4.4 Record page (Quote, Customer)
- **Header:**
  - name, owner, value and tons;
  - a **stage bar** (Taslak › Gönderildi › Pazarlık › Kazanıldı / Kaybedildi);
  - the 2–3 actions valid now (e.g. "Takip gir", "Kazanıldı", "Kaybedildi", "Revize et").
- **Desktop, three columns:**
  - **left:** key facts (Incoterm, payment, validity, next follow-up);
  - **middle:** lines as a compact table, then one **timeline** of follow-ups, status changes and approvals;
  - **right:** customer, contacts and the customer's other quotes.
- **Phone:** the header and stage bar stay; the columns become tabs "Özet / Kalemler / Geçmiş".
- **Warnings** (e.g. a missing melt country) go into one line under the header that opens a list, not a full-width banner.

### 4.5 Optional, high value for the boss
- **Pipeline board** for quotes, with columns by stage and cards showing customer, tons and amount. Overdue cards come first with a red dot, as in Pipedrive. Managers get a rep filter. It is the most-praised CRM view and needs no training.
- **Global search** with Ctrl+K.

## 5. What stays
- The navigation items and roles, Turkish wording, report content, pagination, date fields and the backend rules.
- The changes are visual and layout patterns, which keeps the risk low and lets them ship screen by screen.

## 6. Decisions needed from the product owner
1. Approve the "calm and flat" visual direction (4.1)?
2. Bugün as a focus list with "Sıradaki" and quick actions (4.3)? Should the 30-day-old overdue backlog be collapsed (and optionally bulk-closed)?
3. Record page with a stage bar and three columns (4.4)?
4. Add the pipeline board and global search (4.5) now or later?
5. Before coding, should the `ux-designer` produce a clickable prototype of the new list, Bugün and quote pages for review?

## Sources
- [HubSpot vs Attio vs Pipedrive in 2026 (DEV Community)](https://dev.to/devtoolpicks/hubspot-vs-attio-vs-pipedrive-for-indie-hackers-in-2026-which-crm-is-actually-worth-it-fgg)
- [Best CRM software 2026 (Rework)](https://resources.rework.com/tools/crm/best-crm-software-2026)
- [Attio vs HubSpot (Softr)](https://www.softr.io/blog/attio-vs-hubspot)
- [Attio CRM review (TechRadar)](https://www.techradar.com/pro/software-services/attio-crm-review)
- [Attio: understanding records](https://attio.com/help/reference/attio-101/attios-data-model/understanding-records)
- [Attio layout patterns (third-party breakdown)](https://nadesign.pages.dev/references/attio-layout-patterns/)
- [Attio table pattern (SaaS UI)](https://www.saasui.design/pattern/table/attio)
- [Pipedrive: how deals are ordered in the pipeline view](https://support.pipedrive.com/en/article/how-are-deals-ordered-in-the-pipeline-view)
- [Pipedrive: coloured icons on deals](https://support.pipedrive.com/hc/en-us/articles/115001107229-What-are-the-colored-icons-on-the-deals-in-the-Pipeline-View-)
- [Pipedrive Pulse feed](https://support.pipedrive.com/article/pulse-feed)
- [Close: Inbox](https://help.close.com/docs/inbox)
- [Close: Smart Views](https://help.close.com/docs/smart-views)
- [Close for sales reps](https://www.close.com/sales-reps)
- [Close reviews (G2)](https://www.g2.com/products/Close/reviews)
- [HubSpot: work with records](https://knowledge.hubspot.com/records/work-with-records)
- [Salesforce Path overview](https://help.salesforce.com/apex/HTViewHelpDoc?id=path_overview.htm)
- [Implement Salesforce Path (Salesforce Ben)](https://www.salesforceben.com/implement-salesforce-path/)
- [Bigin by Zoho CRM (Capterra)](https://www.capterra.com/p/204998/Bigin-by-Zoho-CRM/)
- [Zoho Bigin review (TechRadar)](https://www.techradar.com/au/reviews/zoho-bigin)
- [Elastic EUI table layout guidelines](https://eui.elastic.co/docs/components/tables/layout-guidelines/)
- [GitHub Primer data table guidelines](https://primer-docs-preview.github.com/product/components/data-table/guidelines)
- [SaaS data table UI patterns](https://www.saasui.design/blog/saas-data-table-ui-patterns)
