-- Customer segment and group name, contact persons, reorder radar setting.
ALTER TABLE customer ADD COLUMN segment varchar(30)
    CHECK (segment IN ('DISTRIBUTOR', 'FENCE_INSTALLER', 'CONTRACTOR_PROJECT', 'AGRICULTURE', 'MANUFACTURER', 'RETAIL', 'OTHER'));
ALTER TABLE customer ADD COLUMN group_name varchar(120);

CREATE TABLE customer_contact (
    id           uuid         PRIMARY KEY,
    customer_id  uuid         NOT NULL REFERENCES customer (id) ON DELETE CASCADE,
    name         varchar(120) NOT NULL,
    role         varchar(20)  NOT NULL CHECK (role IN ('PURCHASING', 'FINANCE', 'LOGISTICS', 'OWNER', 'OTHER')),
    email        varchar(200),
    phone        varchar(40),
    whatsapp     boolean      NOT NULL DEFAULT false,
    language     varchar(10),
    is_primary   boolean      NOT NULL DEFAULT false,
    created_at   timestamptz  NOT NULL,
    updated_at   timestamptz  NOT NULL,
    version      integer      NOT NULL DEFAULT 0
);
CREATE INDEX ix_customer_contact_customer ON customer_contact (customer_id);

INSERT INTO setting (key, value) VALUES ('reorder.dormantDays', '90');
