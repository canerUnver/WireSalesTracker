# Order auto-close (stale unconfirmed orders)

Status: **approved by the user; backend implemented 2026-11-14** (see "Implementation notes"); frontend pending.
Decision (product owner): very old unconfirmed orders are closed automatically.
Builds on F3 / R23 in `aligned-improvements.md`, D35 in `date-rules.md`, Bugün (B4) in `web-ux-improvements.md`.

### Order auto-close
Problem: Bugün shows 4,299 won quotes whose order was never confirmed, some won 1,723 days ago. The real "chase today" orders are buried, and R23 awaiting figures are meaningless.
Solution: A daily job cancels orders that stayed AWAITING_CONFIRMATION too long, using the existing CANCELLED order status with a new system reason `AUTO_CLOSED`. A warning shows N days before. The owner or a manager can restore an auto-closed order.
User: sales rep, sales manager.

Business rules:
- **State reused, no new status.** End state: `orderStatus = CANCELLED`, `cancelReason = AUTO_CLOSED` (new enum value, system-only), `cancelledAt = run date`, `cancelNote = null`. Quote `status` stays **WON**.
- `POST /order/cancel` with `reason = AUTO_CLOSED` from a user → 400 ("Bu neden yalnızca sistem tarafından kullanılır.").
- **Clock start:** `clockStart = max(wonAt, piDate, orderRestoredAt)` (all `LocalDate`, Europe/Istanbul; nulls ignored). New nullable field `orderRestoredAt`. Issuing or re-issuing a PI restarts the clock (domain review: a fresh PI is real activity; L/C opening often takes 2–6 weeks after the PI).
- **Due date:** `autoCloseOn = max(clockStart + autoCloseDays, autoCloseStartDate)`. Calendar days, not business days.
- **Eligible to close** (all must be true): `status = WON`, `orderStatus = AWAITING_CONFIRMATION`, `advanceReceivedAt IS NULL`, `lcReceivedAt IS NULL`, `today >= autoCloseOn`.
  - Orders with advance or L/C already received are **never** auto-closed. Money has moved, so a person has to decide.
  - A `piDate` alone does not stop auto-close, and PI validity (D35, `piValidUntil`) does **not** shorten the clock. An expired PI means "re-price", not "dead order"; D35 already flags it.
- **Settings:**
  - `order.autoCloseDays`: int, default **60**, min 30, max 365. It must also be greater than `order.confirmationAlertDays` + 7; otherwise the save is rejected with 400.
  - `order.autoCloseStartDate`: LocalDate. The migration sets it to migration date + 7.
  - The job does nothing while `today < autoCloseStartDate`.
  - The warning window is fixed at **7 days** (not a setting).
- **Warning:** an order is "closing soon" when `0 <= autoCloseOn - today <= 7`.
  - Add `autoCloseOn` (date) and `autoClosingSoon` (bool) to `AwaitingOrder` (`/awaiting-confirmation`, R23 `awaiting[]`).
  - Bugün order row: amber badge "{n} gün içinde otomatik kapanacak", or "Bugün otomatik kapanacak" when n = 0.
  - Quote detail order card: "Bu sipariş {dd.MM.yyyy} tarihinde otomatik kapatılacak."
- **Restore (undo):** `POST /api/quotes/{id}/order/restore` `{note}`. Allowed for the owner or a manager. `note` is required (400 if blank).
  - Only allowed when `orderStatus = CANCELLED` and `cancelReason = AUTO_CLOSED`. Any other state → 409 `ORDER_NOT_AUTO_CLOSED`. A manual cancel stays final, as in F3.
  - Effect: `orderStatus = AWAITING_CONFIRMATION`; clears `cancelledAt` and `cancelReason`; `orderRestoredAt = today`. The order therefore gets a full new `autoCloseDays` period.
  - Manager `reopen` of the quote (F3) still clears all order fields, including `orderRestoredAt`.
- **Activity notes** (SYSTEM actor, type SYSTEM):
  - Close: "Sipariş otomatik kapatıldı: {d} gün boyunca avans/akreditif kaydı girilmedi." ({d} = today − clockStart)
  - Restore: "Otomatik kapatılan sipariş yeniden açıldı: {note}"
- **Job:** `@Scheduled(cron = "0 15 6 * * *", zone = "Europe/Istanbul")`. It runs as SYSTEM, after QuoteExpiryJob (06:00). It processes batches of 500 and logs the count. It is idempotent: running it twice on the same day changes nothing.
- **Reports:**
  - R3 Won: still counts these quotes, so won tons do not change. They appear in the existing `cancelled` figure, and R3 shows auto-closed separately as "Kazanıldı, siparişe dönmedi" (count/tons), so the boss sees won tons next to confirmed and not-converted tons.
  - R23: they leave `awaiting[]` and are counted in cancelled-by-reason under `AUTO_CLOSED`. Label: "Otomatik kapatıldı (siparişe dönmedi)".
  - R20 confirmed tons: no change. Missed/lost reports: not counted, because the quote is not LOST.
  - R30 reorder radar: excluded, like every other CANCELLED order.
  - Weekly digest and badges: excluded from awaiting counts.
- **Existing backlog (one-time):** no separate script. Thanks to `autoCloseStartDate`, every backlog order older than 60 days gets `autoCloseOn = startDate`.
  - For 7 days after deploy, all of them show "N gün içinde otomatik kapanacak" so reps can enter missing dates.
  - The first real run then closes the rest.

Data fields:
- `cancel_reason` enum gains `AUTO_CLOSED`. Update the DB check constraint if one exists.
- `order_restored_at` DATE, nullable.
- Settings `order.autoCloseDays` (int, required, default 60) and `order.autoCloseStartDate` (date, required). Both are set in a Flyway migration.

Acceptance criteria:
- [x] An order won 61 days ago with no advance/L/C dates, AWAITING_CONFIRMATION, today >= start date: after the job runs it is CANCELLED/AUTO_CLOSED, the quote is still WON, and there is one SYSTEM activity with the Turkish note.
- [x] An order with `advanceReceivedAt` or `lcReceivedAt` set is never auto-closed, at any age.
- [x] An order won 90 days ago with `piDate` 20 days ago is not closed; `autoCloseOn` = piDate + 60.
- [x] An order won 55 days ago shows `autoClosingSoon = true`, `autoCloseOn` = won + 60, and the Bugün badge "5 gün içinde otomatik kapanacak".
- [x] The job does nothing before `autoCloseStartDate`. On deploy, backlog orders show `autoCloseOn = autoCloseStartDate`.
- [x] Running the job twice on the same day closes nothing new and writes no second activity.
- [x] Restore with a note → AWAITING_CONFIRMATION, `orderRestoredAt = today`, not closed again until today + 60. Restore without a note → 400. Restore of a manually cancelled order → 409.
- [x] A user calling cancel with `AUTO_CLOSED` → 400.
- [x] Setting `order.autoCloseDays` to 20, 400, or <= alertDays + 7 → 400.
- [x] R3 won tons are the same before and after the job. R23 shows the closed orders under "Otomatik kapatıldı" and no longer in awaiting.
- [x] A rep cannot restore another rep's order (404, as in F3).

Impact: High (clears Bugün, makes R23 usable) | Effort: S

Assumptions (domain expert to confirm):
- 60 days default: an export order with no advance or L/C after two months is effectively dead (wire rod and zinc prices have moved, and the PI has expired).
- A received advance or L/C always means a live order that needs a manual decision.
- Rep-level restore is allowed (not manager-only). Restoring would be rare, so no approval step is needed.

## Domain review (2026-11-14)

Verdict: fits export wire/mesh practice; approve with the changes below.

Confirmed:
- **60 days default (30–365):** sensible. Wire prices follow wire rod and zinc and quotes are valid days to weeks; with no PI, advance or L/C after two months the deal is dead or must be re-quoted anyway.
- **Never auto-close after advance or L/C received:** correct. Money or a bank instrument exists; refund/amendment needs a human decision. Note: CAD/D/A/open-account orders with 0% advance confirm on `piDate` (F3), so they never wait here once a PI exists. No conflict.
- **Keep quote WON, not missed:** correct. The customer did accept; lost/missed is a pricing/competition signal and would be distorted.

Changes made:
- Clock now starts at `max(wonAt, piDate, orderRestoredAt)`. A PI issued late (e.g. after re-pricing) is a live order; L/C opening, import licences (South America) and buyer bank approval commonly take 2–6 weeks after the PI.
- PI validity (D35) does not shorten the clock: an expired PI means re-price, not cancel. D35 flag covers it.
- R3/R23 show auto-closed as "Kazanıldı, siparişe dönmedi" so the boss sees won vs. converted tons.
- Close note uses "avans" (consistent with D35) and clearer wording. Other Turkish texts are natural.
- Added acceptance criterion for the PI clock.

Open points (must be verified with the company):
- Frame/blanket orders and tenders (call-offs over months) may need a per-quote "do not auto-close" flag or longer days.
- Should auto-closed tons count against the rep's win rate / targets? Suggest R3 show net won = won − cancelled.
- Manager visibility of rep restores (weekly digest line), since reps could restore repeatedly to hide dead orders.

## Implementation notes (backend, 2026-11-14)

Flyway `V19__order_auto_close.sql`: check constraint with `AUTO_CLOSED`, `quote.order_restored_at`, settings `order.autoCloseDays` (60) and `order.autoCloseStartDate` (migration date + 7, `yyyy-MM-dd`). Both are changed with `PUT /api/settings/{key}` (manager). `autoCloseDays` must be 30 to 365 and greater than `order.confirmationAlertDays` + 7; the start date must be a valid date.

- **Job:** `QuoteOrderAutoCloseJob`, cron `0 15 6 * * *` Europe/Istanbul, SYSTEM actor, batches of 500 orders per transaction, logs the count. Idempotent (a closed order no longer matches). Does nothing while `today < autoCloseStartDate`.
- **Due date:** `autoCloseOn = max(max(wonAt, piDate, orderRestoredAt) + days, startDate)`; null when an advance or L/C date exists, and for any order that is not AWAITING_CONFIRMATION.
- **API fields:** `autoCloseOn` and `autoClosingSoon` on `/quotes/awaiting-confirmation` items, on `order` of the quote detail (also `orderRestoredAt`) and on R23 `awaiting[]`. `POST /api/quotes/{id}/order/restore` `{note}`: 200 quote detail; 400 blank note; 404 another rep's quote; 409 `ORDER_NOT_AUTO_CLOSED`. `POST /order/cancel` with `AUTO_CLOSED` is 400 (field `reason`).
- **Reports:** R3 `summary.autoClosed` (count/tons/value: "Kazanıldı, siparişe dönmedi"; `won` is unchanged and `cancelled` includes these orders); R23 `cancelledByReason` has reason `AUTO_CLOSED` (label "Otomatik kapatıldı (siparişe dönmedi)"); R23 awaiting, digest, badges and the reorder radar already exclude CANCELLED orders.
- The restore activity is a SYSTEM-type row written with the restoring user as actor; the close activity has no user.
- Not done (open points in the domain review): per-quote "do not auto-close" flag, net-won figure, digest line for restores.
