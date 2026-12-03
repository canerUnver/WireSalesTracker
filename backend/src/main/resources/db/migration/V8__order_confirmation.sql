-- Order confirmation after a win (PI, advance payment, L/C) and its alert setting.

ALTER TABLE quote ADD COLUMN order_status varchar(30);
ALTER TABLE quote ADD COLUMN pi_no varchar(50);
ALTER TABLE quote ADD COLUMN pi_date date;
ALTER TABLE quote ADD COLUMN advance_received_at date;
ALTER TABLE quote ADD COLUMN lc_received_at date;
ALTER TABLE quote ADD COLUMN confirmed_at date;
ALTER TABLE quote ADD COLUMN cancelled_at date;
ALTER TABLE quote ADD COLUMN cancel_reason varchar(30);
ALTER TABLE quote ADD COLUMN cancel_note varchar(500);

-- Existing wins have no confirmation data yet.
UPDATE quote SET order_status = 'AWAITING_CONFIRMATION' WHERE status = 'WON';
CREATE INDEX ix_quote_order_status ON quote (order_status);

INSERT INTO setting (key, value) VALUES ('order.confirmationAlertDays', '14');
