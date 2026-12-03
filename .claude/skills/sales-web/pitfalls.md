# Web pitfalls

One line per pitfall. Add new ones to the matching section; delete lines that stop being true.

## Shell and file editing (Windows)
- Bash heredocs with many quotes/apostrophes fail ("unexpected EOF"); write files with the Write tool. Write/Edit need a prior Read of the file (even `limit: 1`).
- No Python; use node only for small edits. In node scripts run through the Bash tool, backslashes get halved: avoid regex, use indexOf/split or the Edit tool.
- Bash `/tmp` is not node's `C:\tmp`; put helper files in the scratchpad.
- Source files are CRLF on disk: normalise with `.replace(/\r\n/g,'\n')` before matching multi-line text. A loop waiting for `'});'` on CRLF lines never ends; kill a hung node process by its own PID, never all node processes.

## Build and lint
- JSX builds even with undefined names; always run `npx eslint .` before committing.

## Tests
- `src/test/utils.jsx` `mockApi()`: an array handler means `[status, body, headers]`. To return a JSON array body write `[200, [...]]`; a bare array is read as a status.
- The Field component renders an error as "! message" in two text nodes; match with a regex.
- Sidebar and bottom tab bar both render (CSS hides one): use `getAllByRole('navigation')[0]`.
- List rows are links inside a table; a link with `role="option"` loses the link role (use `getByRole('option')`). Charts add an `sr-only` table, so `findAllByRole('table')[0]` may be a chart table.
- `getByLabelText` becomes ambiguous when a chip group has the same `aria-label` as an input; give them distinct labels.
- A manager's Bugün has a rep `<select>`, so tests that need the single combobox find it by placeholder text.
- Under full-suite load a few form tests flake (dates, QuoteForm prefill); rerun the file alone before assuming a regression.

## Components and data
- Esc inside the calendar popover must `stopPropagation`, or the surrounding Sheet closes too.
- Bugün (`Today.jsx`) uses `/quotes/my-focus`; query keys `['focus', ownerKey]`. `invalidateQuoteData` must list every new query key. Queue = `FollowUpQueue` + `FollowUpSheet queue`; Ertele = `PostponeSheet` / `usePostpone` (PATCH `/next-follow-up`, `note` required from `consecutivePostpones >= 1`).
- Report record tables: `components/ReportTable.jsx` + `pages/reports/recordColumns.jsx` (row link to the quote or customer page, `?open=` drawer).
- Approvals read `currency`, `quoteTotal`, `totalTons`, `tonsIncomplete` from the approval item, not from `/quotes/{id}`. The approvals list is a page envelope (`.items`).
- Backend facts: `WEAK_PASSWORD` has `details.reason`; `weekly-digest` moves any `weekStart` back to Monday; the customers list total is the `X-Total-Count` header.

## Layout
- `.shell` uses `minmax(0,1fr)` and tables sit in `.tbl-wrap{overflow-x:auto}`; an `sr-only` chart table must sit in a clipped wrapper or it widens the page on phones.
- Desktop tables: the first column takes the spare width (`width:99%`, min 180 px); long text cells truncate (`td.trunc`). Check at 1440 px with the side drawer open.
- ListToolbar shows "Filtreleri temizle" only while a chip exists: a search text needs its own chip (Approvals has one). The approvals API sort is one param `sort=key,dir`; `useSort` keeps `sort` and `dir` apart in the URL.
