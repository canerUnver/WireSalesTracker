-- Inquiry intake: inquiry date and source on the quote, NOT_QUOTED status, customer source, leads.

ALTER TABLE quote DROP CONSTRAINT IF EXISTS quote_status_check;
ALTER TABLE quote ADD CONSTRAINT quote_status_check
    CHECK (status IN ('DRAFT', 'SENT', 'NEGOTIATING', 'WON', 'LOST', 'EXPIRED', 'SUPERSEDED', 'NOT_QUOTED'));

ALTER TABLE quote ADD COLUMN inquiry_received_at date;
ALTER TABLE quote ADD COLUMN source varchar(20);
ALTER TABLE quote ADD COLUMN source_detail varchar(100);
ALTER TABLE quote ADD COLUMN not_quoted_reason varchar(30);
ALTER TABLE quote ADD COLUMN not_quoted_note varchar(500);

-- Backfill: the day the quote was sent, else the day it was created (Istanbul).
UPDATE quote SET inquiry_received_at = coalesce(sent_at, cast(created_at AT TIME ZONE 'Europe/Istanbul' AS date));
ALTER TABLE quote ALTER COLUMN inquiry_received_at SET NOT NULL;
CREATE INDEX ix_quote_inquiry_received_at ON quote (inquiry_received_at);

ALTER TABLE customer ADD COLUMN source varchar(20);
ALTER TABLE customer ADD COLUMN source_detail varchar(100);

CREATE TABLE lead (
    id                    uuid          PRIMARY KEY,
    company_name          varchar(200)  NOT NULL,
    country_code          varchar(2),
    contact_name          varchar(120),
    contact_email         varchar(200),
    contact_phone         varchar(40),
    product_interest      varchar(500),
    source                varchar(20),
    source_detail         varchar(100),
    note                  varchar(1000),
    owner_id              uuid          NOT NULL REFERENCES app_user (id),
    next_follow_up_date   date,
    status                varchar(20)   NOT NULL CHECK (status IN ('OPEN', 'CONVERTED', 'DISCARDED')),
    converted_customer_id uuid          REFERENCES customer (id),
    converted_at          date,
    discard_reason        varchar(300),
    created_at            timestamptz   NOT NULL,
    updated_at            timestamptz   NOT NULL,
    version               integer       NOT NULL DEFAULT 0
);

CREATE INDEX ix_lead_owner_status ON lead (owner_id, status);
CREATE INDEX ix_lead_created_at ON lead (created_at);
