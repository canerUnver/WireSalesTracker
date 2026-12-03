-- Reporting prerequisites: wonAt / missedAt (Istanbul dates) and the re-quote link (sourceQuoteId).
-- lost_reason has no CHECK constraint, so the two new our-side reasons need no schema change.

ALTER TABLE quote ADD COLUMN won_at date;
ALTER TABLE quote ADD COLUMN missed_at date;
ALTER TABLE quote ADD COLUMN source_quote_id uuid REFERENCES quote (id);

CREATE INDEX ix_quote_won_at ON quote (won_at);
CREATE INDEX ix_quote_missed_at ON quote (missed_at);
CREATE INDEX ix_quote_source_quote ON quote (source_quote_id);

-- Backfill won_at: the latest status change into WON.
UPDATE quote q SET won_at = s.d
FROM (SELECT quote_id, (max(created_at) AT TIME ZONE 'Europe/Istanbul')::date AS d
      FROM quote_activity WHERE type = 'STATUS_CHANGE' AND to_status = 'WON' GROUP BY quote_id) s
WHERE q.id = s.quote_id AND q.status = 'WON';

-- Backfill missed_at: the first status change into EXPIRED or LOST (an EXPIRED quote later closed as LOST keeps it).
UPDATE quote q SET missed_at = s.d
FROM (SELECT quote_id, (min(created_at) AT TIME ZONE 'Europe/Istanbul')::date AS d
      FROM quote_activity WHERE type = 'STATUS_CHANGE' AND to_status IN ('EXPIRED', 'LOST') GROUP BY quote_id) s
WHERE q.id = s.quote_id AND q.status IN ('EXPIRED', 'LOST');

-- Backfill source_quote_id from the SYSTEM note "Duplicated from <quoteNo>" (latest revision of that number).
UPDATE quote c SET source_quote_id = s.id
FROM quote_activity a
JOIN LATERAL (SELECT id FROM quote WHERE quote_no = substring(a.note FROM '^Duplicated from (.+)$')
              ORDER BY revision_no DESC LIMIT 1) s ON true
WHERE a.quote_id = c.id AND a.type = 'SYSTEM' AND a.note LIKE 'Duplicated from %' AND s.id <> c.id;
