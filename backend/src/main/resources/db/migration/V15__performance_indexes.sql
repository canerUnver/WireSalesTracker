-- Database performance, part 2: indexes. Runs OUTSIDE a transaction (see V15__performance_indexes.sql.conf) so every
-- index is built CONCURRENTLY: writes to quote, quote_line and quote_activity are not blocked while it builds.
-- If a build is interrupted PostgreSQL leaves an INVALID index behind and IF NOT EXISTS would then skip it: drop the
-- invalid index by hand (see pg_index.indisvalid) and re-run `flyway repair` + migrate.

-- Foreign keys without a supporting index (joins, cascades and ON DELETE checks scan the child table otherwise).
create index concurrently if not exists ix_quote_activity_line_price_line on quote_activity_line_price (quote_line_id);
create index concurrently if not exists ix_refresh_token_replaced_by on refresh_token (replaced_by_id) where replaced_by_id is not null;
create index concurrently if not exists ix_quote_activity_user on quote_activity (user_id) where user_id is not null;
create index concurrently if not exists ix_price_approval_requested_by on price_approval (requested_by, created_at desc);
create index concurrently if not exists ix_price_approval_decided_by on price_approval (decided_by) where decided_by is not null;
create index concurrently if not exists ix_lead_converted_customer on lead (converted_customer_id) where converted_customer_id is not null;
create index concurrently if not exists ix_customer_updated_by on customer (updated_by) where updated_by is not null;
create index concurrently if not exists ix_app_user_created_by on app_user (created_by) where created_by is not null;

-- Report predicates: each report filters on status AND a date, so the partial index is smaller and exact.
create index concurrently if not exists ix_quote_won_at_won on quote (won_at) where status = 'WON';
create index concurrently if not exists ix_quote_missed_at_missed on quote (missed_at) where status in ('LOST', 'EXPIRED');
create index concurrently if not exists ix_quote_sent_at_sent on quote (sent_at)
    where status in ('SENT', 'NEGOTIATING', 'WON', 'LOST', 'EXPIRED');
create index concurrently if not exists ix_quote_inquiry_status on quote (inquiry_received_at, status);
-- First sent_at of a quote number (inquiry-response reports): index-only scan, no heap visit per revision.
create index concurrently if not exists ix_quote_no_sent_at on quote (quote_no) include (sent_at);
-- Awaiting-confirmation list: exactly the rows, already in display order.
create index concurrently if not exists ix_quote_awaiting_confirmation on quote (won_at, created_at)
    where status = 'WON' and order_status = 'AWAITING_CONFIRMATION';
-- Team / my-open lists sort by valid_until (NULLs last = PostgreSQL's default for ASC) then newest first.
create index concurrently if not exists ix_quote_valid_until_created on quote (valid_until, created_at desc);

-- The V5 single-column indexes are now covered by the partial ones above (every report query also filters on status).
drop index concurrently if exists ix_quote_won_at;
drop index concurrently if exists ix_quote_missed_at;

-- Follow-up reports: range on the raw timestamptz (no per-row AT TIME ZONE conversion) and the first follow-up per quote.
create index concurrently if not exists ix_quote_activity_follow_up_created on quote_activity (created_at)
    include (quote_id, user_id, channel) where type = 'FOLLOW_UP';
create index concurrently if not exists ix_quote_activity_follow_up_quote on quote_activity (quote_id, created_at)
    where type = 'FOLLOW_UP';

-- "Contains" searches: lower(quote_no) LIKE '%x%' and customer.normalized_name LIKE '%x%'.
create index concurrently if not exists ix_quote_no_lower_trgm on quote using gin (lower(quote_no) gin_trgm_ops);
create index concurrently if not exists ix_customer_normalized_name_trgm on customer using gin (normalized_name gin_trgm_ops);

-- Customer list in Turkish order, ties broken like java.util.UUID (see uuid_java_order in V14).
create index concurrently if not exists ix_customer_name_tr on customer (name collate tr_icu, uuid_java_order(id));

-- Price approvals: filtered, newest-first lists and the pending badge / digest.
create index concurrently if not exists ix_price_approval_status_created on price_approval (status, created_at desc);
create index concurrently if not exists ix_price_approval_pending on price_approval (created_at) where status = 'PENDING';
drop index concurrently if exists ix_price_approval_status;
