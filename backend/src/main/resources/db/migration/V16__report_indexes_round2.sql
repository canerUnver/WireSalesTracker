-- Database performance, round 2. Runs OUTSIDE a transaction (see V16__report_indexes_round2.sql.conf) so the indexes are
-- built CONCURRENTLY. If a build is interrupted PostgreSQL leaves an INVALID index behind (see pg_index.indisvalid): drop
-- it by hand and re-run the migration.

-- "Did the quote ever reach status X?" (follow-up report: exists (... type = 'STATUS_CHANGE' and to_status = 'EXPIRED')).
-- An index-only semi join per quote instead of fetching every activity row of the quote and filtering it.
create index concurrently if not exists ix_quote_activity_status_change on quote_activity (quote_id, to_status)
    where type = 'STATUS_CHANGE';

-- "Was this quote duplicated into a live quote?" (the REQUOTED condition of the missed/win-rate reports). Only
-- re-quoted chains are indexed, so PostgreSQL reads a tiny index to build the lookup instead of scanning the quote
-- table. The queries repeat "source_quote_id is not null" so the planner can prove the index predicate.
create index concurrently if not exists ix_quote_requoted_source on quote (source_quote_id)
    where source_quote_id is not null and status not in ('DRAFT', 'NOT_QUOTED');
