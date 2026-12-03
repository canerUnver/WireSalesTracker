-- BE-13 (web redesign): "Ertele" moves the next follow-up date without logging a contact. The history entry
-- (quote_activity.type = 'RESCHEDULE', note = the optional reason) keeps the old and the new date.
ALTER TABLE quote_activity ADD COLUMN from_date date;
ALTER TABLE quote_activity ADD COLUMN to_date date;

-- BE-12: a follow-up more than this many days late counts as "old overdue" and leaves the Bugün list.
INSERT INTO setting (key, value) VALUES ('followUp.oldOverdueDays', '30');
