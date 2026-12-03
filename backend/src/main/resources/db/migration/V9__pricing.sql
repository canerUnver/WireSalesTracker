-- Price list (base price per ton plus extras), floor check snapshot on quote lines and price approvals.

CREATE TABLE price_base (
    id                 uuid          PRIMARY KEY,
    product_category   varchar(30)   NOT NULL,
    currency           varchar(3)    NOT NULL,
    base_price_per_ton numeric(14,2) NOT NULL CHECK (base_price_per_ton > 0),
    valid_from         date          NOT NULL,
    created_at         timestamptz   NOT NULL,
    updated_at         timestamptz   NOT NULL,
    version            integer       NOT NULL DEFAULT 0,
    CONSTRAINT uq_price_base UNIQUE (product_category, currency, valid_from)
);

CREATE TABLE price_extra (
    id               uuid          PRIMARY KEY,
    product_category varchar(30),
    currency         varchar(3)    NOT NULL,
    extra_type       varchar(20)   NOT NULL,
    diameter_min_mm  numeric(5,2),
    diameter_max_mm  numeric(5,2),
    coating          varchar(20),
    zinc_gsm_min     integer,
    zinc_gsm_max     integer,
    max_tons         numeric(12,3),
    amount_per_ton   numeric(14,2) NOT NULL,
    valid_from       date          NOT NULL,
    active           boolean       NOT NULL DEFAULT true,
    created_at       timestamptz   NOT NULL,
    updated_at       timestamptz   NOT NULL,
    version          integer       NOT NULL DEFAULT 0
);

INSERT INTO setting (key, value) VALUES ('pricing.repMaxDiscountPct', '3'), ('pricing.spreadFlagPct', '8');

-- Price per metric ton of every line (derived from unit, price and unit weight) and of the won part.
ALTER TABLE quote_line ADD COLUMN price_per_ton numeric(16,2);
ALTER TABLE quote_line ADD COLUMN won_price_per_ton numeric(16,2);
-- Snapshot of the list check, written when the quote is sent (null before and on quotes sent earlier).
ALTER TABLE quote_line ADD COLUMN list_price_per_ton numeric(16,2);
ALTER TABLE quote_line ADD COLUMN floor_price_per_ton numeric(16,2);
ALTER TABLE quote_line ADD COLUMN discount_pct numeric(7,2);
ALTER TABLE quote_line ADD COLUMN below_floor boolean NOT NULL DEFAULT false;
ALTER TABLE quote_line ADD COLUMN list_check_skipped varchar(30);
ALTER TABLE quote_line ADD COLUMN floor_approval varchar(20);
ALTER TABLE quote ADD COLUMN price_list_changed boolean NOT NULL DEFAULT false;

UPDATE quote_line SET price_per_ton = round(CASE unit
    WHEN 'TON' THEN unit_price
    WHEN 'KG' THEN unit_price * 1000
    ELSE CASE WHEN unit_weight_kg > 0 THEN unit_price * 1000 / unit_weight_kg END END, 2);
UPDATE quote_line SET won_price_per_ton = round(CASE unit
    WHEN 'TON' THEN coalesce(final_unit_price, unit_price)
    WHEN 'KG' THEN coalesce(final_unit_price, unit_price) * 1000
    ELSE CASE WHEN unit_weight_kg > 0 THEN coalesce(final_unit_price, unit_price) * 1000 / unit_weight_kg END END, 2)
    WHERE won_quantity > 0;

CREATE INDEX ix_quote_line_category ON quote_line (product_category);

CREATE TABLE price_approval (
    id            uuid         PRIMARY KEY,
    quote_id      uuid         NOT NULL REFERENCES quote (id) ON DELETE CASCADE,
    requested_by  uuid         NOT NULL REFERENCES app_user (id),
    status        varchar(20)  NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    reason        varchar(500) NOT NULL,
    competitor_info varchar(500),
    decided_by    uuid         REFERENCES app_user (id),
    decided_at    timestamptz,
    decision_note varchar(500),
    created_at    timestamptz  NOT NULL,
    updated_at    timestamptz  NOT NULL,
    version       integer      NOT NULL DEFAULT 0
);
CREATE INDEX ix_price_approval_quote ON price_approval (quote_id);
CREATE INDEX ix_price_approval_status ON price_approval (status);

-- The below-floor lines at request time; the approved price per ton is the lowest price the rep may send.
CREATE TABLE price_approval_line (
    id                   uuid          PRIMARY KEY,
    approval_id          uuid          NOT NULL REFERENCES price_approval (id) ON DELETE CASCADE,
    line_no              integer       NOT NULL,
    price_per_ton        numeric(16,2) NOT NULL,
    list_price_per_ton   numeric(16,2) NOT NULL,
    floor_price_per_ton  numeric(16,2) NOT NULL,
    discount_pct         numeric(7,2)  NOT NULL
);
CREATE INDEX ix_price_approval_line_approval ON price_approval_line (approval_id);
