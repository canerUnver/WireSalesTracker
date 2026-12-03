-- Quote follow-up tracker: customers, quotes, lines, activities, quote number counter, quote settings.
-- Enums are stored as varchar; the Java enums are the source of truth (status has a CHECK as a safety net).

CREATE TABLE customer (
    id              uuid         PRIMARY KEY,
    name            varchar(200) NOT NULL,
    normalized_name varchar(200) NOT NULL,
    country_code    varchar(2)   NOT NULL CHECK (country_code ~ '^[A-Z]{2}$'),
    contact_name    varchar(120),
    contact_email   varchar(200),
    contact_phone   varchar(40),
    owner_id        uuid         NOT NULL REFERENCES app_user (id),
    created_at      timestamptz  NOT NULL
);

-- One customer per (country, normalized name). Enforced by the database, checked first by the service.
CREATE UNIQUE INDEX uq_customer_country_normalized_name ON customer (country_code, normalized_name);

-- Quote numbers: Q-{YYYY}-{5 digits}. One counter row per year; the upsert below is atomic, so two quotes created at
-- the same moment never get the same number (the row lock is held until the creating transaction ends).
CREATE TABLE quote_number_counter (
    quote_year integer PRIMARY KEY,
    last_value integer NOT NULL
);

CREATE TABLE quote (
    id                    uuid          PRIMARY KEY,
    quote_no              varchar(20)   NOT NULL,
    revision_no           integer       NOT NULL DEFAULT 1,
    customer_id           uuid          NOT NULL REFERENCES customer (id),
    owner_id              uuid          NOT NULL REFERENCES app_user (id),
    status                varchar(20)   NOT NULL
        CHECK (status IN ('DRAFT', 'SENT', 'NEGOTIATING', 'WON', 'LOST', 'EXPIRED', 'SUPERSEDED')),
    currency              varchar(3),
    incoterm              varchar(3),
    named_place           varchar(100),
    freight_included     boolean       NOT NULL DEFAULT false,
    freight_valid_until   date,
    advance_percent       smallint      CHECK (advance_percent BETWEEN 0 AND 100),
    balance_method        varchar(30),
    payment_note          varchar(300),
    lead_time_weeks_min   smallint      CHECK (lead_time_weeks_min BETWEEN 1 AND 52),
    lead_time_weeks_max   smallint      CHECK (lead_time_weeks_max BETWEEN 1 AND 52),
    sent_at               date,
    validity_days         smallint      CHECK (validity_days BETWEEN 1 AND 30),
    valid_until           date,
    next_follow_up_date   date,
    total_tons            numeric(12,3) NOT NULL DEFAULT 0,
    tons_incomplete       boolean       NOT NULL DEFAULT false,
    container_estimate    numeric(6,1)  NOT NULL DEFAULT 0,
    quote_total           numeric(16,2) NOT NULL DEFAULT 0,
    won_total_tons        numeric(12,3),
    won_tons_incomplete   boolean,
    won_total             numeric(16,2),
    lost_reason           varchar(30),
    lost_note             varchar(500),
    competitor_origin     varchar(20),
    competitor_price      numeric(12,2),
    order_reference       varchar(50),
    note                  text,
    created_at            timestamptz   NOT NULL,
    updated_at            timestamptz   NOT NULL,
    version               integer       NOT NULL DEFAULT 0,
    CONSTRAINT uq_quote_no_revision UNIQUE (quote_no, revision_no)
);

CREATE INDEX ix_quote_owner_status ON quote (owner_id, status);
CREATE INDEX ix_quote_customer ON quote (customer_id);
CREATE INDEX ix_quote_status_valid_until ON quote (status, valid_until);

CREATE TABLE quote_line (
    id                 uuid          PRIMARY KEY,
    quote_id           uuid          NOT NULL REFERENCES quote (id) ON DELETE CASCADE,
    line_no            integer       NOT NULL,
    product_category   varchar(30)   NOT NULL,
    coating            varchar(20),
    diameter_mm        numeric(5,2),
    zinc_gsm           integer,
    aperture           varchar(30),
    panel_or_roll_size varchar(50),
    specification      varchar(300),
    unit               varchar(10)   NOT NULL,
    quantity           numeric(14,3) NOT NULL,
    unit_price         numeric(14,2) NOT NULL,
    unit_weight_kg     numeric(10,3),
    estimated_tons     numeric(12,3),
    tons_unknown       boolean       NOT NULL,
    line_total         numeric(16,2) NOT NULL,
    won_quantity       numeric(14,3),
    won_tons           numeric(12,3),
    won_value          numeric(16,2)
);

CREATE INDEX ix_quote_line_quote ON quote_line (quote_id);

CREATE TABLE quote_activity (
    id          uuid          PRIMARY KEY,
    -- Insertion order, used to sort activities written in the same instant (follow-up, then status change).
    seq         bigint        GENERATED ALWAYS AS IDENTITY,
    quote_id    uuid          NOT NULL REFERENCES quote (id) ON DELETE CASCADE,
    -- null = SYSTEM actor (scheduled jobs)
    user_id     uuid          REFERENCES app_user (id),
    type        varchar(20)   NOT NULL,
    channel     varchar(20),
    outcome     varchar(30),
    from_status varchar(20),
    to_status   varchar(20),
    note        varchar(1000),
    created_at  timestamptz   NOT NULL
);

CREATE INDEX ix_quote_activity_quote ON quote_activity (quote_id, seq);

CREATE TABLE quote_activity_line_price (
    id            uuid          PRIMARY KEY,
    activity_id   uuid          NOT NULL REFERENCES quote_activity (id) ON DELETE CASCADE,
    quote_line_id uuid          NOT NULL REFERENCES quote_line (id) ON DELETE CASCADE,
    target_price  numeric(14,2) NOT NULL
);

CREATE INDEX ix_quote_activity_line_price_activity ON quote_activity_line_price (activity_id);

INSERT INTO setting (key, value) VALUES
    ('quote.defaultValidityDays', '7'),
    ('quote.followUpBusinessDays', '3'),
    ('quote.tonsPerContainer', '25'),
    ('quote.defaultPlace.EXW', 'Plant gate'),
    ('quote.defaultPlace.FOB', 'Izmir');
