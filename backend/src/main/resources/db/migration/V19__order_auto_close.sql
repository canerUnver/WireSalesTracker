-- Order auto-close (docs/features/order-auto-close.md): new system cancel reason, restore date and the two settings.

ALTER TABLE quote DROP CONSTRAINT quote_cancel_reason_check;
ALTER TABLE quote ADD CONSTRAINT quote_cancel_reason_check CHECK (cancel_reason IN ('NO_ADVANCE', 'NO_LC',
    'CUSTOMER_CANCELLED', 'PRICE_DISPUTE', 'OTHER', 'AUTO_CLOSED'));

ALTER TABLE quote ADD COLUMN order_restored_at date;

INSERT INTO setting (key, value) VALUES ('order.autoCloseDays', '60');
-- The grace period: the job does nothing until this date, so reps can fix the backlog first.
INSERT INTO setting (key, value) VALUES ('order.autoCloseStartDate', to_char(current_date + 7, 'YYYY-MM-DD'));
