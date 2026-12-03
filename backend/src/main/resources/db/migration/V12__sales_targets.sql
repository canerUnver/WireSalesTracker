-- Monthly sales targets per rep (set by the manager).
CREATE TABLE sales_target (
    id         uuid          PRIMARY KEY,
    rep_id     uuid          NOT NULL REFERENCES app_user (id),
    month      date          NOT NULL CHECK (extract(day FROM month) = 1),
    tons       numeric(12,3) NOT NULL CHECK (tons >= 0),
    value_usd  numeric(16,2) CHECK (value_usd >= 0),
    value_eur  numeric(16,2) CHECK (value_eur >= 0),
    value_try  numeric(16,2) CHECK (value_try >= 0),
    created_at timestamptz   NOT NULL,
    updated_at timestamptz   NOT NULL,
    version    integer       NOT NULL DEFAULT 0,
    CONSTRAINT uq_sales_target_rep_month UNIQUE (rep_id, month)
);
