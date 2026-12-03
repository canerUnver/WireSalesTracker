# Open Items (to handle later)

The user deferred these items on 2026-11-09. Pick them up as separate `/spec` or `/build` steps.

## To verify with the company (TBC)
- Product categories, units (TON, KG, ROLL, PIECE, M2) and whether rolls/panels have known unit weights.
- Per-unit price and quantity sanity limits.
- Default places of loading ("Plant gate" for EXW, "Izmir" for FOB) and other loading ports (nearby Aegean ports).
- Tons per container (25 t assumed) and any MOQ or full-container rule.
- Typical quote validity (7 days assumed).
- Payment-term practice and credit insurance; whether 100% advance is common.
- Currencies beyond USD/EUR/TRY (e.g. GBP).
- Domestic sale with export registration (ihraç kaydıyla satış): currency, KDV, and whether it needs its own flag.
- How quotes are tracked today (Excel, email, WhatsApp).
- Number of users (5–15 assumed), and whether the sales manager or IT administers users.
- A read-only VIEWER role (director, or IT without price access).
- A back-office sales assistant who enters quotes for reps ("create on behalf of").
- Cover for a rep on leave (deputy with a date range in v2), and whether reps must really be hidden from each other.
- Personal or company phones, shared fair-stand tablets, company email for every rep.
- Whether 30 days without opening the app before a forced login is acceptable.
- Whether login should keep working without lockout when Redis is down.
- KVKK: employee privacy notice, retention of login logs and IPs, hosting location and Art. 9 transfers, VERBIS registration.
- Microsoft 365 or Google Workspace (for SSO later).

## Decisions to confirm (TBD)
- Managers cannot send, edit, delete or log follow-ups on a rep's quote (owner-only writes); they can read, duplicate and reassign.
- Only DRAFT quotes are editable.
- A manager can quote any customer, and owns that quote even when a rep owns the customer. Should managers create quotes on behalf of the customer's owner instead?
- A single open quote can only be reassigned to the rep who owns its customer (409 `QUOTE_CUSTOMER_OWNER_MISMATCH`); the manager reassigns the customer instead.

## Not built yet
- Mobile app: login, quote screens, manager Team quotes and reassign.
- Quote tracker v1.1: revisions, `relatedQuoteNo`, manager summary, reopen, country/`sentAt` filters on Team quotes.
- Reporting (see `docs/features/reporting-overview.md`).
- v2+ items listed in each spec (push notifications, quote PDF, price helper, FX conversion, holiday calendar, SSO, MFA, password reset by email, similar-customer warnings, audit table).

## Technical gaps
- `@Scheduled` cron wiring of the expiry job is not tested (the service it calls is).
- The Spring Security 7 / Boot 4 code was verified by compile and tests only; the Context7 docs were not reachable for the developer agent.
- Quote settings are read from Postgres each time, with no Redis cache.
- The race on concurrent manager deactivation has no DB lock (fine for a small team).
