# Login and Roles (REP / MANAGER)

### Login and Roles

Problem: The app holds each rep's quotes, customers and prices. Without login, nobody knows who recorded a quote, a rep could see a colleague's deals, and the manager has no team view. The quote follow-up tracker (`quote-follow-up-tracker.md`) cannot be built until there are users, owners and roles.

Solution: Email + password login against the backend. Users have one of two roles, `REP` or `MANAGER`. The mobile app keeps a short-lived access token in memory and a long-lived refresh token in device secure storage, so a rep who uses the app regularly stays logged in for weeks. Managers create, edit, deactivate and reset the passwords of users from a small "Users" screen. One first manager is seeded from environment variables. The backend gives every other feature one way to read the current user, their role and the business date (Europe/Istanbul), plus fixed rules for 401, 403 and 404. No SSO, no email, no MFA in the MVP.

User: Sales rep, sales manager. Possibly an IT person as user admin (see Assumptions).

Build order:
1. **v1 (M: backend S, mobile S):** everything in this file except the items marked v2.
2. **v2+:** see "Optional enhancements".

Business rules:

**Roles**
- Two roles: `REP` and `MANAGER`. A user has exactly one role.
- A `MANAGER` has every `REP` permission. Every check is written as "requires REP" (any logged-in, active user) or "requires MANAGER". There is no "REP only" check.
- A manager can own quotes and customers like a rep.
- The role is read from the database on each request (cached, see "Current user"). It is never trusted from the client. A role change takes effect on the user's next request.

**Users**
- `email` is the login name. Rules:
  - **ASCII only** (printable characters 0x21–0x7E). Any other character returns 400 `VALIDATION_ERROR`. This avoids Turkish İ/ı lookalikes.
  - It is trimmed and lowercased with `Locale.ROOT` before it is stored or compared. Never use the default or Turkish locale: in Turkish, "I" lowercases to "ı". The same `Locale.ROOT` normalization is used everywhere: login, the uniqueness check, the lockout keys, and the password identity and blocklist checks.
  - Exactly one `@` with a non-empty part on each side, and at most 200 characters.
  - Unique (409 `EMAIL_TAKEN`).
  - The app sends no emails, so the address does not need to be a real mailbox, but it should be the company address.
- `fullName` is required, 2 to 120 characters, trimmed. It is shown as owner name on quotes, activities and lists. Every list sorted by name (users, user options, rep filters) uses Turkish collation (ICU `tr`, e.g. a Postgres ICU collation `tr-x-icu` or `Collator` with `tr`), so "Çağlar" sorts after "Can" and before "Deniz".
- Users are never deleted, because quotes, customers and activities reference them. They are deactivated instead.
- Only a `MANAGER` can create users, change `fullName`, `email` or `role`, deactivate or reactivate users, and reset passwords.
- A manager cannot deactivate themselves or change their own role (409 `CANNOT_CHANGE_SELF`).
- There must always be at least one active `MANAGER`. Any change that would leave zero active managers returns 409 `LAST_MANAGER`.
- Deactivating a user:
  - sets `active = false` and revokes all of their refresh tokens;
  - evicts the user from the cache, so their next request returns 401 `ACCOUNT_DISABLED`, even with an unexpired access token;
  - optionally reassigns all their open quotes to another user in the same action (see "Bulk reassign on deactivation"). Without it, their quotes stay as they are. Customers are never reassigned (their `ownerId` is informational). Their name stays visible on old records with an "(inactive)" label.
- Reactivating sets `active = true`. The user logs in again with their old password, or the manager resets it.

**Bulk reassign on deactivation**
- The deactivate request (`PATCH /api/users/{id}` with `active = false`) accepts an optional `reassignOpenQuotesTo` (user id).
- If it is given:
  - The target must be an active user other than the one being deactivated. Otherwise the request returns 400 `INVALID_REASSIGN_TARGET`.
  - Every quote of the deactivated user in `DRAFT`, `SENT` or `NEGOTIATING` gets `ownerId` = the target. WON, LOST, EXPIRED and SUPERSEDED quotes keep their owner, for history and the summary.
  - Each reassigned quote gets one `QuoteActivity` of type `REASSIGN`: `userId` = the manager, note "Reassigned from {old name} to {new name} (user deactivated)".
  - Deactivation and reassignment run in **one transaction**. If either fails, nothing changes.
  - The response includes `reassignedQuoteCount`.
- The app's deactivate dialog shows "This user has N open quotes. Reassign them to: [user picker]", with the option "Keep with this user". N comes from `GET /api/users/{id}/open-quote-count` (MANAGER).
- **Dependency on the quote tables:** the auth migration runs before the quote tables exist and must not reference them. The auth build therefore defines only an interface, implemented later in the quote tracker build:
  - `OpenQuoteReassigner.countOpen(userId) → int`
  - `OpenQuoteReassigner.reassignOpen(fromUserId, toUserId, actorUserId) → int`. It runs inside the caller's transaction, writes the REASSIGN activities, and returns the number of quotes moved.
  - Until the quote tracker is built, a no-op implementation returns 0. The dialog then shows no reassign step, and `reassignOpenQuotesTo` is accepted and ignored.
  - The quote tracker v1 build replaces the no-op and adds the REASSIGN activity type to v1. Single-quote reassign stays in quote tracker v1.1.

**Initial manager (bootstrap)**
- On startup, if the `app_user` table has **zero rows**, the backend creates one `MANAGER` from the environment variables `APP_BOOTSTRAP_EMAIL`, `APP_BOOTSTRAP_NAME` and `APP_BOOTSTRAP_PASSWORD`, with `mustChangePassword = true`.
- If the table has any row, the variables are ignored. The bootstrap never overwrites or re-creates a user.
- If the table is empty and the variables are missing, the backend starts and logs a warning "No users and no bootstrap admin configured". It does not fail.
- The bootstrap password must meet the password rules; otherwise startup fails with a clear message.
- No password, real or test, is ever written in a Flyway migration or committed to the repo. Development seed users (one manager, two reps) are created only under the `dev` Spring profile.

**Manager recovery (when no manager can log in)**
- For when the only manager is locked out, has forgotten the password, or has left the company. IT runs a one-shot command on the server, for example by starting the backend with `APP_RECOVER_MANAGER_EMAIL=<email>` (or the CLI flag `--recover-manager=<email>`).
- The command:
  - finds the user with that email (normalized as above);
  - if the user is not a `MANAGER`, makes it one, so a rep can be promoted when the manager has left;
  - sets `active = true` and `mustChangePassword = true`, revokes all of the user's refresh tokens, and clears its lockout;
  - generates a temporary password and prints it **once** to the server console (not to the log file);
  - then exits. The variable or flag must be removed before the normal start.
- If the email is not found, the command exits with an error and changes nothing.
- It never runs implicitly, and it is not reachable through the API.
- **Recommendation:** keep at least **2 active managers**, so a manager reset in the app covers most cases. The Users screen shows a warning when only 1 active manager exists.

**Passwords**
- Every password (set, change, login) is first normalized to Unicode **NFC**, so "ş" typed on different keyboards gives the same bytes.
- Length: at least 10 characters and at most **72 bytes in UTF-8**, which is the bcrypt input limit. Turkish letters take 2 bytes each, so the cap is reached sooner. Any characters are allowed, including spaces. No rules about upper case, digits or symbols.
- Rejected (400 `WEAK_PASSWORD`, with a `reason`; the `message` states the rule, e.g. "Use at least 10 characters and at most 72 bytes (about 36–72 characters; Turkish letters count double).", and the app shows it):
  - shorter than 10 characters or longer than 72 UTF-8 bytes → `LENGTH`
  - equal to the email, the part of the email before `@`, or `fullName` (case-insensitive, lowercased with `Locale.ROOT`) → `CONTAINS_IDENTITY`
  - on a short blocklist (compared after `Locale.ROOT` lowercasing) shipped with the app (e.g. `1234567890`, `password123`, `company123`, `qwertyuiop`) → `TOO_COMMON`
- Stored as a bcrypt hash (cost 12). Plain passwords are never logged or returned, except the one-time temporary password below.
- **Change own password** (any user): requires the current password (wrong → 400 `INVALID_CURRENT_PASSWORD`). The new password must pass the rules and differ from the current one (400 `WEAK_PASSWORD`, reason `SAME_AS_CURRENT`). On success: `mustChangePassword = false`, `passwordChangedAt = now`, every refresh token of the user except the current session's is revoked.
- **Manager resets a password** (instead of "forgot password" by email): the backend generates a random 12-character temporary password (letters and digits, no look-alike characters 0/O, 1/l/I), returns it **once** in the response, and sets `mustChangePassword = true` and `temporaryPasswordExpiresAt = now + 72 hours`. All refresh tokens of that user are revoked. The manager gives the password to the rep in person or by phone. A manager can reset their own password only through "Change own password".
- **Creating a user** works the same way: the backend generates the temporary password, returns it once, and sets `mustChangePassword = true` and `temporaryPasswordExpiresAt`. The manager never chooses another user's password.
- **Temporary password expiry:** a temporary password works for **72 hours**. After that, a login with it returns 401 `TEMPORARY_PASSWORD_EXPIRED` ("Your temporary password has expired. Ask your manager for a new one."), checked only after the password has matched. The manager resets the password again. A successful password change clears `temporaryPasswordExpiresAt`.
- While `mustChangePassword = true`, the user can only call `GET /api/me`, `POST /api/me/password`, `POST /api/auth/refresh` and `POST /api/auth/logout`. Every other endpoint returns 403 `PASSWORD_CHANGE_REQUIRED`.

**Login**
- `POST /api/auth/login` with `email`, `password` and an optional `deviceName` (e.g. "Ahmet's iPhone", max 100 characters, sent by the app from the device model).
- Unknown email and wrong password both return 401 `INVALID_CREDENTIALS` with the same message and similar response time (run a bcrypt check against a dummy hash for unknown emails). The response never says whether the email exists.
- Correct password but `active = false` → 401 `ACCOUNT_DISABLED`.
- Correct temporary password past `temporaryPasswordExpiresAt` → 401 `TEMPORARY_PASSWORD_EXPIRED`.
- On success: issue an access token and a refresh token, set `lastLoginAt`, reset the failure counter for that email, and return the user (`id`, `email`, `fullName`, `role`, `mustChangePassword`).

**Rate limiting and lockout (Redis)**
- Counted per email (normalized, whether or not the user exists) and per client IP, in Redis keys with a TTL. Only failed logins are counted.
- **Per email:** 5 failed logins within 15 minutes lock that email for 15 minutes. During the lock, every login for that email returns 429 `TOO_MANY_ATTEMPTS` with `retryAfterSeconds`, **even with the right password**. The lock expires on its own; a manager password reset also clears it.
- **Per IP:** 30 failed logins within 15 minutes block logins from that IP for 15 minutes (429 `TOO_MANY_ATTEMPTS`). The office may share one public IP, so this limit is set higher than the per-email one.
- **Client IP:** the TCP remote address, unless the request comes from a configured trusted proxy (`APP_TRUSTED_PROXIES`, a list of IPs or CIDRs; empty by default). Only then is the `X-Forwarded-For` header used: take the right-most address that is not a trusted proxy. From any other source the header is ignored, so a client cannot fake its IP to dodge the limit.
- **Refresh endpoint:** at most 30 calls per minute per IP (429 `TOO_MANY_ATTEMPTS`).
- Limits are settings (see `Setting` below), not hard-coded.
- Lockout lives only in Redis. Clearing Redis clears lockouts. This is accepted.
- If Redis is unreachable, login still works (fail-open) and the backend logs an error. See Assumptions.
- Every failed login is logged with email, IP and timestamp (never the password). An `auth_event` table is v2.

**Tokens and sessions**
- **Access token:** a signed JWT (HS256, secret from the env variable `APP_JWT_SECRET`, at least 32 bytes; startup fails if it is missing or shorter). Claims: `sub` = user id, `role`, `iat`, `exp`. Lifetime **15 minutes**. Sent as `Authorization: Bearer <token>`. The backend does not store access tokens.
- **Refresh token:** a random opaque value of 32 bytes (base64url). Only its SHA-256 hash is stored, in the `refresh_token` table. Lifetime **30 days from issue**.
- **Refresh with rotation:** `POST /api/auth/refresh` with the refresh token. If the token is valid, not revoked and not expired, and the user is active: mark it revoked with `replacedById` pointing to a newly issued refresh token, and return a new access token + new refresh token. A rep who opens the app at least once every 30 days is never asked to log in again.
- **Reuse detection, with a 60-second grace window:** an already-rotated token (revoked with `replacedById`) can be presented again, for example when the phone lost its connection before it received the refresh response.
  - **Within 60 seconds** of its rotation (`revokedAt + 60 s ≥ now`): the backend does not treat it as theft. It walks the chain to the current active successor, rotates that successor (it becomes revoked, with `replacedById` = a new child token), and returns a new access token + the new child refresh token. If the chain has no active successor (it was logged out or revoked another way), the response is 401 `SESSION_EXPIRED`.
  - **After 60 seconds:** someone may have copied the token. The backend revokes **all** refresh tokens of that user and returns 401 `SESSION_REVOKED`. The user logs in again on every device.
  - The window is the setting `auth.refreshReuseGraceSeconds` (60).
- Unknown, expired or logged-out refresh token → 401 `SESSION_EXPIRED`. Inactive user → 401 `ACCOUNT_DISABLED`.
- **Logout:** `POST /api/auth/logout` with the refresh token revokes it (idempotent; returns 204 even if it was already revoked). The app then deletes its stored tokens.
- Each login creates one session (one refresh token chain). A user can be logged in on several devices.
- A daily cleanup deletes `refresh_token` rows that expired or were revoked more than 30 days ago.
- If a password change or reset, deactivation or reuse detection revokes a session, an access token already issued for it stays usable until it expires (at most 15 minutes), **except** deactivation, which is checked on every request.

**Current user (for other features)**
- Every authenticated request resolves a `CurrentUser` (`id`, `fullName`, `role`, `active`, `mustChangePassword`) from the JWT `sub`. The user is loaded from Postgres and cached in Redis for 60 seconds; the cache is evicted on every user update (role, active, name, password reset).
- Services get the current user from one shared component (e.g. `CurrentUserProvider.get()`), not from the controller layer. It offers `id()`, `role()`, `isManager()` and `requireManager()` (throws 403 `FORBIDDEN`).
- **SYSTEM actor:** scheduled jobs (e.g. the 06:00 quote expiry) run with no current user. Records they write store `userId = null`, and the app shows the actor as "System". `CurrentUserProvider` returns an explicit "system" value in jobs; code that needs a real user (ownership, `ownerId` on create) throws if called from a job.
- `ownerId` / `createdBy` on new records is always set from `CurrentUser`. Any `ownerId` sent by the client on create is ignored. Changing `ownerId` later is a manager-only action: bulk reassign on deactivation (v1, this spec) and single-quote reassign (quote tracker v1.1).
- **Business date:** one shared clock component returns "today" and "now" in the zone `Europe/Istanbul`. All rules that say "today" (quote `sentAt` checks, follow-up dates, expiry job) use it. Timestamps are stored as `timestamptz` (UTC). Dates without time (`sentAt`, `validUntil`) are stored as `date` and mean the Istanbul calendar date. The clock is injectable, so tests can fix the date.
- **Dates in the app:** the app shows every date and time in Istanbul time, whatever the phone's time zone (reps travel abroad). Lists and forms with dates show a small note "Dates in Istanbul time (TRT)".

**Authorization rules (apply to every feature)**
| Situation | Response |
|---|---|
| No token, malformed token, bad signature | 401 `UNAUTHENTICATED` |
| Access token expired | 401 `TOKEN_EXPIRED` (the app refreshes and retries once) |
| User deactivated | 401 `ACCOUNT_DISABLED` |
| `mustChangePassword = true` and endpoint not on the allowed list | 403 `PASSWORD_CHANGE_REQUIRED` |
| Valid user, endpoint or action needs `MANAGER`, user is `REP` | 403 `FORBIDDEN` |
| Rep asks for a record that exists but is not theirs (e.g. another rep's quote) | 404 `NOT_FOUND`, the same response as a record that does not exist |
| Record does not exist | 404 `NOT_FOUND` |
- Rule of thumb: **403 for actions** a rep can never do (the action itself is manager-only, e.g. reopen, reassign, settings, users), **404 for records** a rep cannot see. A rep must not be able to find out that another rep's quote exists.
- Ownership filtering is done in the query (`WHERE ownerId = :currentUser` for reps), not by loading the record and checking afterwards, so lists and counts never include other reps' records.
- Shared reference data (customer search, settings read, product enums) needs only REP.
- Public endpoints (no token): `POST /api/auth/login`, `POST /api/auth/refresh`, `POST /api/auth/logout`, and a health check. Everything else requires a valid access token.

**Error format**
- Every error body: `{ "code": "<CODE>", "message": "<human-readable English>", "details": { ... } }`. The app switches on `code`, never on `message`.

**Endpoints**
| Method and path | Who | Purpose |
|---|---|---|
| POST /api/auth/login | public | email + password → tokens + user |
| POST /api/auth/refresh | public (refresh token) | rotate tokens |
| POST /api/auth/logout | public (refresh token) | revoke the session |
| GET /api/me | REP | current user |
| POST /api/me/password | REP | change own password |
| GET /api/users | MANAGER | list users, filter `active`, `role`; sorted by `fullName` |
| POST /api/users | MANAGER | create user → returns user + `temporaryPassword` once |
| PATCH /api/users/{id} | MANAGER | change `fullName`, `email`, `role`, `active`; optional `reassignOpenQuotesTo` on deactivation |
| GET /api/users/{id}/open-quote-count | MANAGER | number of open quotes, for the deactivate dialog |
| POST /api/users/{id}/reset-password | MANAGER | returns `temporaryPassword` once |
| GET /api/users/options | REP | `id`, `fullName` and `active` for filters and owner names. Active users only by default; `includeInactive=true` adds inactive users marked `active: false`. Sorted by `fullName` (Turkish collation) |

**Mobile app**
- **Startup:** if a refresh token is in secure storage, call refresh. On success, go to the home screen (or to "Change password" if `mustChangePassword`). The stored token is deleted **only** on the codes `SESSION_EXPIRED`, `SESSION_REVOKED` or `ACCOUNT_DISABLED`, which then open Login. On a timeout, network error, 5xx or 429, the token is kept and the app shows "No connection, retry".
- **Login screen:** email (email keyboard, no auto-capitalize, no autocorrect), password (with show/hide), "Log in" button. Messages by code:
  - `INVALID_CREDENTIALS`: "Email or password is wrong."
  - `TOO_MANY_ATTEMPTS`: "Too many attempts. Try again in N minutes."
  - `ACCOUNT_DISABLED`: "Your account is disabled. Contact your manager."
  - Below the button: "Forgot your password? Ask your sales manager to reset it."
- **Change password screen:** shown alone, with no navigation, when `mustChangePassword = true`; also reachable from Profile. Fields: current password, new password, repeat new password. The app checks that the two new passwords match and are at least 10 characters; the backend checks everything else.
- **Token storage:**
  - Refresh token in `expo-secure-store` (Keychain / Keystore). Never in AsyncStorage, never logged.
  - Access token in memory only.
  - User data (`fullName`, `role`) in memory, refreshed from the login/refresh response.
- **Automatic refresh:** on 401 `TOKEN_EXPIRED`, the app calls refresh **once**, then repeats the original request. Concurrent requests wait for the same refresh call (single-flight), so the app never sends the same refresh token twice, which would trigger reuse detection.
- **Session expired:** only on 401 `SESSION_EXPIRED`, `SESSION_REVOKED` or `ACCOUNT_DISABLED` does the app delete the stored token and open Login with a banner "Your session has ended. Please log in again." Unsaved form input is lost in that case in v1.
- **Network trouble is not a logout:** if a refresh or any other call fails with a timeout, a network error, 5xx or 429, the app keeps the refresh token, keeps the current screen and form input, and shows "No connection, retry". Retry repeats the refresh (if needed) and then the original request. The 60-second grace window on the backend makes a retried refresh safe.
- **Profile screen:** name, email, role, "Change password", "Log out". Logout calls `/api/auth/logout`, then deletes the stored token even if the call fails (e.g. offline).
- **Users screen (manager only; the menu item is hidden for reps, and the backend still enforces 403):**
  - List with name, email, role, active/inactive, last login. Filter: active / all.
  - "Add user": full name, email, role → shows the temporary password once in a dialog with a "Copy" button and the text "Give this password to the user. It will not be shown again."
  - "Edit": name, email, role, active switch. Turning a user inactive opens the deactivate dialog, with the reassign step described in "Bulk reassign on deactivation".
  - A warning banner appears when only 1 active manager exists: "Add a second manager so someone can reset passwords."
  - "Reset password" with a confirmation → shows the temporary password once.
- The app shows or hides manager features from `role`, but it is only for display. The backend decides.

Data fields:

`AppUser` (table `app_user`; `user` is a reserved word in Postgres)
| Field | Type | Required |
|---|---|---|
| id | UUID | yes |
| email | varchar(200), lowercased, unique | yes |
| fullName | varchar(120) | yes |
| role | enum REP, MANAGER | yes |
| active | boolean | yes (default true) |
| passwordHash | varchar(100) (bcrypt) | yes |
| mustChangePassword | boolean | yes (default true) |
| temporaryPasswordExpiresAt | timestamptz | no (set with a temporary password, cleared on change) |
| passwordChangedAt | timestamptz | no |
| lastLoginAt | timestamptz | no |
| createdBy | UUID (user) | no (null for bootstrap and dev seed) |
| createdAt / updatedAt | timestamptz | yes |
| version | int (optimistic lock) | yes |

`RefreshToken` (table `refresh_token`)
| Field | Type | Required |
|---|---|---|
| id | UUID | yes |
| userId | UUID | yes |
| tokenHash | char(64), SHA-256 hex, unique | yes |
| deviceName | varchar(100) | no |
| issuedAt | timestamptz | yes |
| expiresAt | timestamptz | yes |
| lastUsedAt | timestamptz | no |
| revokedAt | timestamptz | no |
| replacedById | UUID (refresh_token) | no (set on rotation) |

Index on `userId`. Refresh tokens are kept in Postgres, not Redis, so a Redis restart does not log everyone out.

`Setting` (table `setting`, **created by the auth migration**: `key` varchar(100) primary key, `value` varchar(500), `updatedAt` timestamptz, `updatedBy` UUID null. The quote tracker migration adds its own keys; it does not create the table. Read with REP, changed with MANAGER.)
| Key | Type | Initial value |
|---|---|---|
| auth.accessTokenMinutes | int (5–60) | 15 |
| auth.refreshReuseGraceSeconds | int (0–300) | 60 |
| auth.temporaryPasswordHours | int (1–168) | 72 |
| auth.refreshTokenDays | int (1–90) | 30 |
| auth.loginMaxFailuresPerEmail | int | 5 |
| auth.loginMaxFailuresPerIp | int | 30 |
| auth.loginLockMinutes | int | 15 |

Redis keys (TTL-based, no table): `login:fail:email:{email}`, `login:fail:ip:{ip}`, `login:lock:email:{email}`, `login:lock:ip:{ip}`, `user:{id}` (60 s cache).

Error codes:
| HTTP | Code | When |
|---|---|---|
| 400 | VALIDATION_ERROR | missing or bad field (`details` lists the fields) |
| 400 | WEAK_PASSWORD | password rules (`details.reason`: LENGTH, CONTAINS_IDENTITY, TOO_COMMON, SAME_AS_CURRENT) |
| 400 | INVALID_CURRENT_PASSWORD | change password with a wrong current password |
| 401 | UNAUTHENTICATED | no / bad token |
| 401 | TOKEN_EXPIRED | access token expired |
| 401 | INVALID_CREDENTIALS | login failed |
| 401 | ACCOUNT_DISABLED | user inactive |
| 401 | SESSION_EXPIRED | refresh token unknown, expired or logged out |
| 401 | SESSION_REVOKED | refresh token reuse detected after the grace window |
| 401 | TEMPORARY_PASSWORD_EXPIRED | temporary password older than 72 h |
| 400 | INVALID_REASSIGN_TARGET | reassign target inactive, missing, or the same user |
| 403 | FORBIDDEN | manager-only action |
| 403 | PASSWORD_CHANGE_REQUIRED | must change password first |
| 404 | NOT_FOUND | no record, or not visible to this rep |
| 409 | EMAIL_TAKEN | duplicate email |
| 409 | LAST_MANAGER | change would leave no active manager |
| 409 | CANNOT_CHANGE_SELF | manager deactivates self or changes own role |
| 429 | TOO_MANY_ATTEMPTS | rate limit or lockout (`details.retryAfterSeconds`) |

Acceptance criteria:
- [ ] On an empty database with the bootstrap variables set, startup creates one active MANAGER with `mustChangePassword = true`. A second startup creates nothing. With an existing user, changed bootstrap variables have no effect.
- [ ] With an empty database and no bootstrap variables, the backend starts and logs a warning. A bootstrap password of 8 characters makes startup fail.
- [ ] Startup fails if `APP_JWT_SECRET` is missing or shorter than 32 bytes.
- [ ] Login with " Ahmet@Example.com " works for the user stored as "ahmet@example.com".
- [ ] "IBRAHIM@example.com" logs in as "ibrahim@example.com", even on a server or JVM with a Turkish default locale. Creating "İbrahim@example.com" (non-ASCII) returns 400.
- [ ] A password of 30 Turkish letters (60 bytes) is accepted. One of 40 Turkish letters (80 bytes) returns `WEAK_PASSWORD` / `LENGTH` with the 72-byte rule in the message. A password typed in NFD form logs in after being set in NFC form.
- [ ] A temporary password used 73 hours after the reset returns 401 `TEMPORARY_PASSWORD_EXPIRED`. A new reset makes login work again.
- [ ] With `APP_TRUSTED_PROXIES` empty, a client sending `X-Forwarded-For: 1.2.3.4` is still rate-limited by its real address.
- [ ] Presenting a rotated refresh token again 10 seconds after rotation returns new tokens, and the other sessions stay alive. Presenting it 2 minutes after rotation returns 401 `SESSION_REVOKED` and ends all sessions.
- [ ] If the refresh call times out or the network drops, the app keeps the stored refresh token and the form input, shows "No connection, retry", and the retry succeeds without a new login. Only `SESSION_EXPIRED`, `SESSION_REVOKED` and `ACCOUNT_DISABLED` delete the token.
- [ ] The manager recovery command with an existing email resets that user's password, makes them an active MANAGER with `mustChangePassword = true`, prints the temporary password once, and exits. With an unknown email it changes nothing.
- [ ] Deactivating a rep with `reassignOpenQuotesTo` = another active rep moves all the rep's DRAFT/SENT/NEGOTIATING quotes and writes one REASSIGN activity per quote. WON and LOST quotes keep their owner. An inactive target returns 400 `INVALID_REASSIGN_TARGET`, and the rep stays active. (Testable once the quote tracker v1 is built; before that, the no-op returns 0.)
- [ ] `GET /api/users/options` returns active users only. With `includeInactive=true` it also returns inactive users marked `active: false`. Names are in Turkish order (Can, Çağlar, Deniz).
- [ ] A wrong password and an unknown email both return 401 `INVALID_CREDENTIALS` with the same body.
- [ ] After 5 wrong passwords for one email within 15 minutes, the 6th attempt returns 429 with `retryAfterSeconds`, even with the right password. After 15 minutes, the right password works. A manager password reset also lifts the lock.
- [ ] Failed logins for 31 different emails from one IP within 15 minutes block that IP (429).
- [ ] An inactive user with the right password gets 401 `ACCOUNT_DISABLED`.
- [ ] A user with `mustChangePassword = true` gets 403 `PASSWORD_CHANGE_REQUIRED` on any quote endpoint, and can call `/api/me` and `/api/me/password`. After changing the password, the quote endpoints work.
- [ ] Password "company123", a password equal to the user's email, and a 9-character password are rejected with `WEAK_PASSWORD` and the right reason. "copper wire roll 2026" is accepted.
- [ ] A request with an expired access token returns 401 `TOKEN_EXPIRED`. The app refreshes once and the repeated request succeeds, with no visible interruption.
- [ ] Refresh returns a new refresh token, and the old one no longer works. Presenting the old one again returns 401 `SESSION_REVOKED` and also kills the new one.
- [ ] A refresh token older than 30 days returns 401 `SESSION_EXPIRED`, and the app shows Login with the "session has ended" banner.
- [ ] Logout revokes the refresh token: a following refresh returns 401. Logging out twice returns 204 both times. Offline logout still clears the device.
- [ ] After a manager deactivates a rep, the rep's next API call returns 401 `ACCOUNT_DISABLED`, within at most 60 seconds, without waiting for the access token to expire. The rep's quotes still show the rep's name with "(inactive)".
- [ ] A manager changing a rep to MANAGER gives the rep manager access on their next request.
- [ ] A rep calling `GET /api/users`, `POST /api/users` or any settings update gets 403 `FORBIDDEN`.
- [ ] A rep requesting another rep's quote by id gets 404 `NOT_FOUND`, with the same body as a random id. The rep's quote lists never contain other reps' quotes.
- [ ] A manager trying to deactivate themselves gets 409 `CANNOT_CHANGE_SELF`. Demoting or deactivating the only active manager returns 409 `LAST_MANAGER`.
- [ ] Creating a user with an existing email (any case) returns 409 `EMAIL_TAKEN`.
- [ ] Creating a user and resetting a password each return a 12-character temporary password once. `GET /api/users` never returns a password or hash. The temporary password works for login and forces a password change.
- [ ] A password change revokes the user's other sessions: another device gets 401 `SESSION_EXPIRED` on its next refresh.
- [ ] A quote created with `ownerId` of another user in the request body is stored with the current user as owner.
- [ ] A record written by the daily job has `userId = null` and shows "System" as actor.
- [ ] With the clock fixed at 2026-11-08 22:30 UTC (2026-11-09 01:30 in Istanbul), "today" is 2026-11-09.
- [ ] The refresh token is in secure storage only. It does not appear in AsyncStorage or in app or backend logs. Passwords never appear in logs.
- [ ] The Users menu item is not shown to a rep.

Impact: High (blocks every other feature; also protects price and customer data) | Effort: M (backend M-, mobile S). The grace window, recovery command, temporary-password expiry and bulk-reassign contract add about 1–2 days to the backend; the bulk-reassign implementation itself is counted in the quote tracker. If it must shrink, the first things to defer are the Users screen (managers use the API with a small script for the first weeks) and per-IP limiting; the bootstrap, recovery command, roles, tokens and per-email lockout stay.

Optional enhancements (v2+):
- Password reset by email ("forgot password"), once the backend can send email. MVP instead: the manager resets the password and gives a temporary one.
- SSO with the company directory (Microsoft 365 / Google Workspace), if the company uses one. MVP instead: app-specific passwords.
- MFA / 2FA (TOTP app or SMS). MVP instead: lockout, short access tokens, refresh rotation with reuse detection.
- Biometric unlock (Face ID / fingerprint) to open the app with the stored session.
- An "Active sessions" list per user, with "Log out this device" and "Log out everywhere" for the user and the manager.
- An `auth_event` audit table (logins, failures, resets, role changes) with a manager view.
- More roles: export operations, finance. A region or team scope for managers. (A read-only VIEWER is listed under Assumptions; it could move into v1.)
- A deputy for a rep on leave, with a date range, who sees and handles that rep's quotes. v1 instead: a manager reassigns quotes temporarily.
- Creating quotes on behalf of a rep (back-office assistant), if the company confirms it.
- Per-user logout on shared tablets (e.g. at a trade fair stand): quick user switch and a short session.
- Keeping unsaved form input when the session ends.
- Turning on lockout notifications to the manager.

Assumptions (open items to verify with the company):
- **Number of users:** about 5–15 people (reps + 1–2 managers). This decides whether a manager-run Users screen is enough.
- **Who administers users:** the sales manager, or an IT person. If IT, they get the `MANAGER` role today (and see all quotes); a separate `ADMIN` role would be v2.
- **Phones:** reps use personal or company phones; whether a phone is shared between people. Shared phones would need a shorter refresh lifetime or a logout on each shift change. Whether the company uses MDM (device management) that can wipe a lost phone.
- **Lost phone:** today the manager deactivates the user or resets the password, which ends all sessions. Is that fast enough?
- **Email addresses:** every rep has a company email to use as the login name. If not, any unique text with an `@` works, or we switch to a username.
- **Company directory:** whether the company uses Microsoft 365 or Google Workspace. If yes, SSO in v2 replaces passwords.
- **Session length:** 30 days without opening the app before a forced login is acceptable for sales reps who travel.
- **Redis down:** login fails open (no lockout) rather than blocking all logins. Acceptable for an internal app with few users; can be changed to fail-closed.
- **Shared office IP:** reps in the office share one public IP, so the per-IP limit is 30, not 5.
- **Managers' visibility:** a manager sees all reps' quotes and there are no regional teams (same as the quote spec).
- **Back-office assistant:** is there an assistant who enters quotes for reps? If so, we need "create on behalf of" (owner = the rep, `createdBy` = the assistant), or a flagged assistant role. Not modeled in v1.
- **Cover for a rep on leave:** in v1 a manager temporarily reassigns quotes and reassigns them back afterwards. A deputy with a date range is v2. Also ask whether reps really must be hidden from each other. Team-wide read access (rep edits only own quotes) would be simpler and would make cover easy.
- **Read-only VIEWER role:** does a director or owner want to see everything without editing? Does an IT admin manage users but must not see prices? Without a VIEWER role, IT or a director **must be MANAGER**, which means full access to all quotes and prices. If the company needs it, VIEWER is a small v1 addition (read all, write nothing, no user admin), or a separate user-admin-only role.
- **KVKK (Turkish data protection law), to verify with the company / KVKK advisor; not solved in code:**
  - whether the employee privacy notice covers app login data (email, login times, IP addresses, device names);
  - a retention period for login logs and IPs (the spec currently keeps refresh token rows 30 days after expiry and leaves log retention to the server setup);
  - hosting location and the cross-border transfer rules (KVKK Art. 9) if the server or backups are outside Turkey;
  - whether the company's VERBIS registration needs updating.
- **Shared tablets:** if tablets are shared at fair stands or in the office, each user must log out after use (see v2).

Implementation notes (backend built 2026-11-09; mobile not built yet):
- Backend tests: 83 auth tests passing at build time (206 in the full suite with quotes).
- `POST /api/me/password` accepts an optional `refreshToken` to identify the current session; without it all sessions are revoked, including the caller's. The mobile build must send it.
- Added `auth.refreshMaxPerMinutePerIp` (default 30) and `GET/PUT /api/settings`.
- Dev profile seeds `manager@example.test`, `rep1@example.test`, `rep2@example.test` with random passwords printed once.
- Real `OpenQuoteReassigner` is supplied by the quote build (`QuoteReassigner`).
