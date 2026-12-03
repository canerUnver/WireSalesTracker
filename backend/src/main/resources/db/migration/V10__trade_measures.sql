-- Country rules (documents, notes), trade measures (anti-dumping, quota, ...), melt country on lines and the loss link.
-- No seed data: the facts are unconfirmed and are entered by the manager.

CREATE TABLE country_rule (
    country_code       varchar(2)  PRIMARY KEY,
    required_documents text,
    notes              text,
    updated_at         timestamptz NOT NULL,
    updated_by         uuid,
    version            integer     NOT NULL DEFAULT 0
);

CREATE TABLE trade_measure (
    id                 uuid          PRIMARY KEY,
    name               varchar(200)  NOT NULL,
    measure_type       varchar(20)   NOT NULL CHECK (measure_type IN
                           ('ANTI_DUMPING', 'QUOTA', 'SAFEGUARD', 'CBAM', 'SANCTIONS', 'OTHER')),
    scope_countries    varchar(500)  NOT NULL,
    product_categories varchar(500),
    cn_codes           varchar(500),
    status             varchar(20)   NOT NULL CHECK (status IN
                           ('INVESTIGATION', 'REGISTRATION', 'PROVISIONAL', 'DEFINITIVE', 'EXPIRED')),
    expected_date      date,
    duty_rate          varchar(200),
    source_url         varchar(500),
    note               varchar(1000),
    active             boolean       NOT NULL DEFAULT true,
    created_at         timestamptz   NOT NULL,
    updated_at         timestamptz   NOT NULL,
    version            integer       NOT NULL DEFAULT 0
);

ALTER TABLE quote_line ADD COLUMN melt_country varchar(2);
ALTER TABLE quote ADD COLUMN trade_measure_id uuid REFERENCES trade_measure (id) ON DELETE SET NULL;
CREATE INDEX ix_quote_trade_measure ON quote (trade_measure_id);
