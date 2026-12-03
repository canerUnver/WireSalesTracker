# Backend pitfalls

One line per pitfall. Add new ones to the matching section; delete lines that stop being true.

## Shell and file editing (Windows Git Bash)
- No Python: `python`/`python3` is a Windows Store stub that hangs (`python -` waits for stdin). Script with `java Tool.java` single-file programs, sed, or the Edit tool.
- Bash heredocs with apostrophes, many quotes or non-ASCII text break or hang the tool; write files with the Write tool. A stray `cat > /dev/null` or other stdin reader hangs the shell.
- Never put `&` in a sed replacement (it expands to the match). `sed -i 'N,Mc\` multi-line text collapses onto one line; verify after use.
- Source files mix LF and CRLF (e.g. `QuoteOrderService.java`, `report/*.java`). Normalise `\r\n` before multi-line replacements; convert back with `sed -i 's/$/\r/'` to keep the diff small.
- A scripted `edit()` must assert the old text exists, otherwise a missed replacement is silent.
- `git checkout <file>` on a partly edited file silently drops earlier edits.
- The Write/Edit tools turn a typed backslash-u escape into the real character (UTF-8 files compile fine), and in `sed` a backslash-u upper-cases the next letter: never script such escapes through sed.
- Turkish text in Java source: `\uXXXX` escapes; a lone `\s` or `\.` in a scripted Java string is wrong.

## Build
- The IDE hook can compile a broken class into `target/classes` ("Unresolved compilation problem", every integration test fails on context load). After fixing a compile error, `rm -rf target/classes target/test-classes`. `./mvnw -o clean` fails offline (plexus Os missing): delete those folders by hand after big refactors.
- Spring Boot 4.1: MockMvc annotation is `org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc`. Jackson 3 lives in `tools.jackson.databind` (`JsonMapper`, `JsonNode.asString()`).
- Nimbus JWT comes via `spring-security-oauth2-jose` (managed by the spring-security BOM, not the Boot BOM).
- Context7 may be unavailable to subagents; then verify APIs by compiling and testing.

## JPA, Hibernate, Spring Data
- `ddl-auto=validate`: use varchar (not char(n)); smallint columns need `@JdbcTypeCode(SqlTypes.SMALLINT)`.
- Spring Data ignores repository interfaces nested in another class: one file per repository. Derived queries must name properties of that repository's own entity.
- JPQL bulk updates with `clearAutomatically` (e.g. `RefreshTokenRepository`): save entity changes BEFORE calling them, or later changes to loaded entities are lost.
- A unique (quote_id, line_no) index conflicts with in-place line replacement: Hibernate runs inserts before deletes.
- Nulls-last ordering in a Specification: `cb.coalesce(validUntil, 9999-12-31)` or JPA 3.2 `cb.asc(expr, Nulls.LAST)`; skip `query.orderBy` when `query.getResultType() == Long.class` (count query).
- Turkish collation in Criteria: `HibernateCriteriaBuilder.collate(expr, "tr_icu")` (`JpaExpression.collate` does not exist in Hibernate 7.4).
- SQL NULL logic: never write `not (F = today or V = today)` (a NULL F drops the row); use explicit `isNull or ...` terms.
- Do NOT add a secondary public constructor to a request record: Jackson 3 then answers 400 for the whole body. Add the components and update the positional call sites (`QuoteRequest`, `FollowUpRequest`, `LeadService`, `CustomerServiceUpdateTest`, `QuoteRulesTest`, `QuoteWorkflowServiceTest`).
- Adding a constructor parameter to `QuoteWorkflowService` / `QuoteMapper` breaks the positional `new` in their unit tests; prefer a new service class (as `QuoteRevisionService`, `QuoteOrderService`, `QuoteSummaryService` did).
- `SettingService.RANGES` is `Map.ofEntries`. A new setting needs a migration INSERT, a RANGES entry and a reset line in `AbstractIntegrationTest.resetState`.
- Quote status CHECK constraint is `quote_status_check`. Activity type `RESCHEDULE` fits `varchar(20)`; activity type has no CHECK.

## Domain code facts
- `QuoteLoader.owned` = owner only (403 for a manager); `QuoteLoader.visible` = owner or manager.
- Customers belong to a rep (`Customer.ownerId`); `CustomerService.requireVisible(id)` → 404 for others. `DUPLICATE_CUSTOMER`: own/manager → `existingCustomerId`; another rep's → only `details.ownerName`; the unique-index race maps by constraint name with empty details.
- Reassign lives in `quote.QuoteReassigner` (customer + its DRAFT/SENT/NEGOTIATING quotes). Never make it depend on `CustomerService` (cycle). Open quotes need target == customer owner (409 `QUOTE_CUSTOMER_OWNER_MISMATCH`); closed quotes are exempt. Do not reintroduce `@ConditionalOnMissingBean` in a normal `@Configuration`.
- A manager can quote any customer; that quote is owned by the manager.
- Price snapshot lives on `quote_line` (`QuotePriceChecker.snapshotAtSend` on send/revise); a DRAFT shows the live check.
- Back-dating window: setting `quote.maxBackdateDays` (1..21, default 7). With a mocked `QuoteSettings` it returns 0: stub `maxBackdateDays()` to 7.
- Focus groups (`QuoteQueryService.focusGroup`) are shared by `/quotes/my-focus` and the `followUp=` list filter, so both always agree. Postpone streak = RESCHEDULE activities after the last FOLLOW_UP by `quote_activity.seq`.
- BE-16 cohort leaves out SUPERSEDED and re-quoted quotes; won part = least(won, total), shortfall = greatest(total − won, 0), so segments add up exactly.
- Report sort (`ReportSort`): keys map to SQL in `SalesReportRepository.WON_SORT/MISSED_SORT`; money sorts by currency then amount; status/reason/competitor sort by code; tail tie-breaker date desc, quote_no, id.
- Customer list stats come from one native aggregate (`CustomerNamePagingImpl.STATS`), joined only when a filter or sort needs it. `CustomerService.get` returns the same stats as the list row.
- CSV export: `common.CsvResponse.of(file, records, Record.class)`; controller returns `ResponseEntity<?>` and checks `CsvResponse.isCsv(format)`.
- Price-approvals list is a page envelope `{items,page,size,totalItems}`.
- Default places (V17): EXW "Fabrika", FOB "İzmir".

## Report SQL and performance
- No correlated subquery inside `percentile_cont` / `FILTER`; compute it as a column of a derived table (see `InquiryReportRepository.ANSWERED`). Conditional counts: `count(case when .. then 1 end)`.
- Java `Collator(tr-TR)` order == ICU `tr-TR-u-ka-shifted-kv-space`. Tie order: `java.util.UUID.compareTo` is SIGNED, so SQL uses `uuid_java_order(id)`.
- Drop order: index → collation → `uuid_java_order` function.
- `CREATE INDEX CONCURRENTLY` needs `V<n>__x.sql.conf` with `executeInTransaction=false` AND `spring.flyway.postgresql.transactional-lock=false`, otherwise Flyway hangs at "Migrating ... [non-transactional]".
- Applied migrations cannot be edited (checksum). To rework one: revert its objects by hand and delete its row from `flyway_schema_history`.
- Hikari `options=-c statement_timeout=...` also hits Flyway; `spring.flyway.init-sqls=SET statement_timeout = 0` lifts it.
- Measured non-gains: `COLLATE "C"` group keys, `percentile_cont(array[..])`, a covering quote_line index. reorder-radar / weekly-digest stay ~2 s on mock volume.
- `source_quote_id` is never set in mock data; the REQUOTED subquery needs the V16 partial index plus the redundant `is not null` predicate.

## Redis cache
- `com.wiresales.cache`: RedisCacheManager (prefix `sales:v1:`, single key `all`) wrapped by `BreakerCache.Manager` (30 s breaker) wrapped by `TransactionAwareCacheManagerProxy` (puts/evicts after commit). Loaders: `SettingCache`, `PriceListCache`, `TradeCache`; writes `@CacheEvict(key = CacheNames.ALL)`.
- Spring Data Redis 4 + Lettuce writes are ASYNC by default; build the writer with `RedisCacheWriter.create(cf, c -> c.immediateWrites().batchStrategy(BatchStrategies.scan(100)))` and use `Cache.invalidate()` for a synchronous wipe.
- Do not cache entities. The cached `TradeMeasureResponse` has no warnings; `TradeService.withWarnings` adds `TRADE_DATE_PASSED` for API responses.

## Integration tests
- `AbstractIntegrationTest.resetState` deletes child tables before customer/app_user (`lead` first; quote tables, sales_target, price_base, price_extra, trade_measure, country_rule), resets `quote.*` and `pricing.*` settings, then flushes Redis. Keep it updated for every new table or setting.
- Raw SQL changes to cached tables (`setting`, `price_*`, `country_rule`, `trade_measure`) are invisible until the cache is evicted: use the API or flush Redis.
- Access tokens are checked against the injected clock: log in again after moving the clock days ahead (`AbstractQuoteIntegrationTest.advanceDays`).
- The test clock is fixed, so `created_at` ties are common; assert tie order only on id.
- A rule like `sentAt >= inquiryReceivedAt` breaks tests that back-date sends: give the draft an `inquiryReceivedAt` (up to 14 days back); report tests set dates with `jdbc.update`.
- MockMvc: `getServletPath()` is empty (use requestURI minus contextPath in filters); `"/path?q=a%20b"` double-encodes `%`, pass raw text.
- Mockito: `QuoteActivityRepository.postponesSinceLastFollowUp` is overloaded; stub with `(UUID) any()`. A new `Quote` has a null id, so `any(UUID.class)` does not match.
- Redis outage test: pause the Testcontainers redis container, `app.redis.breaker-open-seconds=2`, unpause in `finally`.
- `generate_series(date, date, interval)` returns timestamptz; use integer offsets (`date + i`).

## Dev database and mock data
- Dev Postgres on port 5433; `backend/dev-data/mock_data.sql` wipes and reloads it (guard: db `sales` and `-v confirm_wipe=yes`, ~3 min); `validate_mock_data.sql` must show 0 violations. All mock users share the password `MockPass!2026`.
- `mock_data.sql` must stay pure ASCII with no control characters: Turkish literals as `U&'Ali\011Fa'` escapes.
- Live (SENT/NEGOTIATING) quotes exist only for the last ~25 days (nightly expiry). `price_base` is empty in dev; do not add rows without telling the user (rep sends would need approvals).
- SQL traps: `random()` in a LATERAL `generate_series` argument that does not reference the outer row is evaluated once; a CTE referenced many times is materialised without indexes (correlated subqueries become quadratic).
- Docker `/dev/shm` must be 512 MB (`shm_size` in compose) for parallel queries on mock volume.
- Demo dataset: `backend/dev-data/demo_data.sql` (`load-demo-data.ps1`, `dev.cmd -DemoData`) is the small one for demos; its floor is 5 % below list, so approval lines can sit above the floor (use `validate_demo_data.sql`, not the mock validator). Do not use `rc` random() per customer for markets (lumpy); it uses a golden-ratio sequence.
- Price-approval list (BE-18): filters and the order live in ONE Specification (`PriceApprovalQuery`, extra roots `Quote` and `Customer`, `maxDiscount` is a subquery in `orderBy`), so the `PageRequest` is unsorted; the rep scope is the only difference between roles. A rep still gets 200 with own rows (the quote page uses `?quoteId=`), not 403.
