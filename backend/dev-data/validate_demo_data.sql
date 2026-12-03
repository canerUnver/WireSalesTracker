-- Invariant checks for the DEMO data (run after demo_data.sql). Every row must show 0 violations.
--   docker compose exec -T postgres psql -U sales -d sales -f - < backend/dev-data/validate_demo_data.sql
WITH today AS (SELECT (now() AT TIME ZONE 'Europe/Istanbul')::date AS d),

sums AS (
  SELECT quote_id, coalesce(sum(estimated_tons), 0) AS tons, bool_or(tons_unknown) AS incomplete, sum(line_total) AS total,
         sum(won_value) AS won_total, coalesce(sum(won_tons), 0) AS won_tons, bool_or(won_quantity IS NOT NULL AND won_tons IS NULL) AS won_inc
  FROM quote_line GROUP BY quote_id
),
chk(name, violations) AS (
  VALUES
  ('WON without won_at', (SELECT count(*) FROM quote q WHERE status = 'WON' AND won_at IS NULL)),
  ('won_at on a non-WON quote', (SELECT count(*) FROM quote q WHERE status <> 'WON' AND won_at IS NOT NULL)),
  ('WON without order_status', (SELECT count(*) FROM quote q WHERE status = 'WON' AND order_status IS NULL)),
  ('order_status on a non-WON quote', (SELECT count(*) FROM quote q WHERE status <> 'WON' AND order_status IS NOT NULL)),
  ('LOST/EXPIRED without missed_at', (SELECT count(*) FROM quote q WHERE status IN ('LOST','EXPIRED') AND missed_at IS NULL)),
  ('missed_at on a quote that is not LOST/EXPIRED', (SELECT count(*) FROM quote q WHERE status NOT IN ('LOST','EXPIRED') AND missed_at IS NOT NULL)),
  ('DRAFT/NOT_QUOTED/SUPERSEDED with next_follow_up_date', (SELECT count(*) FROM quote q WHERE status IN ('DRAFT','NOT_QUOTED','SUPERSEDED') AND next_follow_up_date IS NOT NULL)),
  ('DRAFT/NOT_QUOTED with sent_at/valid_until/validity_days', (SELECT count(*) FROM quote q WHERE status IN ('DRAFT','NOT_QUOTED') AND (sent_at IS NOT NULL OR valid_until IS NOT NULL OR validity_days IS NOT NULL))),
  ('sent quote without sent_at/valid_until', (SELECT count(*) FROM quote q WHERE status NOT IN ('DRAFT','NOT_QUOTED') AND (sent_at IS NULL OR valid_until IS NULL OR validity_days IS NULL))),
  ('inquiry_received_at null or after sent_at', (SELECT count(*) FROM quote q WHERE inquiry_received_at IS NULL OR inquiry_received_at > sent_at)),
  ('valid_until <> sent_at + validity_days', (SELECT count(*) FROM quote q WHERE sent_at IS NOT NULL AND valid_until <> sent_at + validity_days)),
  ('quote owner differs from customer owner', (SELECT count(*) FROM quote q JOIN customer c ON c.id = q.customer_id WHERE c.owner_id <> q.owner_id)),
  ('total_tons / quote_total / container_estimate / tons_incomplete mismatch', (SELECT count(*) FROM quote q JOIN sums s ON s.quote_id = q.id
      WHERE q.total_tons <> s.tons OR q.quote_total <> s.total OR q.tons_incomplete <> s.incomplete
         OR q.container_estimate <> round(s.tons / 25.0, 1))),
  ('quote without lines', (SELECT count(*) FROM quote q WHERE NOT EXISTS (SELECT 1 FROM quote_line l WHERE l.quote_id = q.id))),
  ('WON totals mismatch', (SELECT count(*) FROM quote q JOIN sums s ON s.quote_id = q.id
      WHERE q.status = 'WON' AND (q.won_total <> s.won_total OR q.won_total_tons <> s.won_tons OR q.won_tons_incomplete <> s.won_inc))),
  ('WON without a won line', (SELECT count(*) FROM quote q WHERE status = 'WON' AND NOT EXISTS (SELECT 1 FROM quote_line l WHERE l.quote_id = q.id AND l.won_quantity > 0))),
  ('quote_no with more or less than one non-SUPERSEDED revision', (SELECT count(*) FROM (SELECT quote_no FROM quote q GROUP BY quote_no HAVING count(*) FILTER (WHERE status <> 'SUPERSEDED') <> 1) x)),
  ('non-SUPERSEDED revision is not the newest', (SELECT count(*) FROM quote a WHERE a.status <> 'SUPERSEDED' AND EXISTS (SELECT 1 FROM quote b WHERE b.quote_no = a.quote_no AND b.revision_no > a.revision_no))),
  ('quote_number_counter below the max number of the year', (SELECT count(*) FROM (
      SELECT substring(quote_no FROM 3 FOR 4)::int AS y, max(substring(quote_no FROM 8)::int) AS m FROM quote q GROUP BY 1) x
      LEFT JOIN quote_number_counter c ON c.quote_year = x.y WHERE c.last_value IS NULL OR c.last_value < x.m)),
  ('WON/LOST/EXPIRED without a STATUS_CHANGE to that status', (SELECT count(*) FROM quote q WHERE status IN ('WON','LOST','EXPIRED')
      AND NOT EXISTS (SELECT 1 FROM quote_activity a WHERE a.quote_id = q.id AND a.type = 'STATUS_CHANGE' AND a.to_status = q.status))),
  ('LOST quote with an EXPIRED status change but missed_at differs from it', (SELECT count(*) FROM quote q WHERE status IN ('LOST','EXPIRED') AND missed_at <>
      (SELECT (min(a.created_at) AT TIME ZONE 'Europe/Istanbul')::date FROM quote_activity a WHERE a.quote_id = q.id AND a.type = 'STATUS_CHANGE' AND a.to_status IN ('EXPIRED','LOST')))),
  ('won_at differs from the WON status change (Istanbul date)', (SELECT count(*) FROM quote q WHERE status = 'WON' AND won_at <>
      (SELECT (max(a.created_at) AT TIME ZONE 'Europe/Istanbul')::date FROM quote_activity a WHERE a.quote_id = q.id AND a.type = 'STATUS_CHANGE' AND a.to_status = 'WON'))),
  ('live quote already past valid_until', (SELECT count(*) FROM quote q, today WHERE status IN ('SENT','NEGOTIATING') AND valid_until < today.d)),
  ('EXPIRED quote not past valid_until', (SELECT count(*) FROM quote q, today WHERE status = 'EXPIRED' AND valid_until >= today.d)),
  ('live quote without next_follow_up_date or beyond valid_until', (SELECT count(*) FROM quote q WHERE status IN ('SENT','NEGOTIATING') AND (next_follow_up_date IS NULL OR next_follow_up_date > valid_until))),
  ('activity before the quote was created or in the future', (SELECT count(*) FROM quote_activity a JOIN quote q ON q.id = a.quote_id WHERE a.created_at < q.created_at OR a.created_at > now())),
  ('quote updated_at before created_at or in the future', (SELECT count(*) FROM quote q WHERE updated_at < created_at OR updated_at > now())),
  ('customer created after its first quote', (SELECT count(*) FROM customer c WHERE c.created_at > (SELECT min(q.created_at) FROM quote q WHERE q.customer_id = c.id))),
  ('below_floor lines without an approval on the quote', (SELECT count(DISTINCT l.quote_id) FROM quote_line l WHERE l.below_floor AND NOT EXISTS (SELECT 1 FROM price_approval p WHERE p.quote_id = l.quote_id AND p.status = 'APPROVED'))),
  ('approval line discount differs from its prices', (SELECT count(*) FROM price_approval_line l WHERE abs(round((l.list_price_per_ton - l.price_per_ton) * 100 / l.list_price_per_ton, 2) - l.discount_pct) > 0.01 OR l.floor_price_per_ton >= l.list_price_per_ton)),
  ('tons_unknown inconsistent with estimated_tons', (SELECT count(*) FROM quote_line WHERE tons_unknown <> (estimated_tons IS NULL))),
  ('line_total <> quantity * unit_price', (SELECT count(*) FROM quote_line WHERE line_total <> round(quantity * unit_price, 2))),
  ('lead status inconsistent', (SELECT count(*) FROM lead WHERE (status = 'CONVERTED') <> (converted_customer_id IS NOT NULL AND converted_at IS NOT NULL)
      OR (status = 'DISCARDED') <> (discard_reason IS NOT NULL) OR converted_at < created_at::date)),
  ('sales_target month not the 1st', (SELECT count(*) FROM sales_target WHERE extract(day FROM month) <> 1)),
  ('quote_no format', (SELECT count(*) FROM quote q WHERE quote_no !~ '^Q-[0-9]{4}-[0-9]{5}$')),
  ('rep owns quotes but is not a REP', (SELECT count(*) FROM quote q JOIN app_user u ON u.id = q.owner_id WHERE u.role <> 'REP'))
)
SELECT name, violations FROM chk ORDER BY (violations > 0) DESC, name;
