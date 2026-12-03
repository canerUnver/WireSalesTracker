-- Date rules (docs/features/date-rules.md): back-dating window setting, follow-up contact date, L/C and loading dates.

INSERT INTO setting (key, value) VALUES ('quote.maxBackdateDays', '7');

-- Day the contact really happened (D13/D14). Only FOLLOW_UP rows have one; existing rows get their logging day.
ALTER TABLE quote_activity ADD COLUMN contacted_on date;
UPDATE quote_activity SET contacted_on = (created_at AT TIME ZONE 'Europe/Istanbul')::date WHERE type = 'FOLLOW_UP';

-- Order details of a WON quote (D32, D33, D35).
ALTER TABLE quote ADD COLUMN lc_latest_shipment_date date;
ALTER TABLE quote ADD COLUMN lc_expiry_date date;
ALTER TABLE quote ADD COLUMN planned_loading_date date;
ALTER TABLE quote ADD COLUMN pi_valid_until date;

-- Default order of the team and own quote lists: newest sent first (web UX improvements BE-03).
CREATE INDEX ix_quote_sent_at_created ON quote (sent_at DESC NULLS LAST, created_at DESC, id);
