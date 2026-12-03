-- Database performance, part 1 (transactional): extensions, a Turkish collation, a sort-key helper and CHECK
-- constraints for the enum-backed columns that had none. The indexes that use them are in V15.

-- Trigram indexes for "contains" searches (quote number, customer name).
create extension if not exists pg_trgm;

-- Turkish alphabet order (dotless i, dotted I, c-cedilla, ...) done by PostgreSQL, so customer lists can be paged in
-- SQL instead of sorting every visible customer in the JVM with java.text.Collator.
-- ka-shifted + kv-space: spaces are ignorable at the first levels but punctuation ("S.p.A.") is not. That is exactly how
-- java.text.Collator for tr-TR orders names; plain 'tr-TR' (spaces significant) gave 1152 different positions out of
-- 20,000 mock customers, 'ka-shifted' alone (punctuation ignorable too) 3246, this setting 0.
create collation if not exists tr_icu (provider = icu, locale = 'tr-TR-u-ka-shifted-kv-space', deterministic = true);

-- java.util.UUID.compareTo compares the two 64-bit halves as SIGNED numbers, PostgreSQL compares uuid bytes unsigned.
-- The customer list breaks name ties with the id; flipping the top bit of each half reproduces the Java order exactly.
create or replace function uuid_java_order(u uuid) returns bytea
language sql immutable parallel safe
as $$
select set_byte(set_byte(uuid_send(u), 0, get_byte(uuid_send(u), 0) # 128), 8, get_byte(uuid_send(u), 8) # 128)
$$;

-- CHECK constraints from the Java enums (QuoteEnums). Added NOT VALID and validated right after, so the lock on the
-- big tables stays short on a large existing database (VALIDATE only needs a SHARE UPDATE EXCLUSIVE lock).
alter table quote
    add constraint quote_order_status_check check (order_status in ('AWAITING_CONFIRMATION', 'CONFIRMED', 'CANCELLED')) not valid,
    add constraint quote_currency_check check (currency in ('USD', 'EUR', 'TRY')) not valid,
    add constraint quote_incoterm_check check (incoterm in ('EXW', 'FCA', 'FOB', 'CFR', 'CIF', 'CPT', 'CIP', 'DAP', 'DPU', 'DDP')) not valid,
    add constraint quote_lost_reason_check check (lost_reason in ('PRICE', 'LEAD_TIME', 'COMPETITOR', 'SPEC_NOT_AVAILABLE',
        'PAYMENT_TERMS', 'MOQ_QUANTITY', 'PROJECT_CANCELLED', 'FREIGHT_LOGISTICS', 'COMPLIANCE', 'TRADE_MEASURE',
        'NO_RESPONSE', 'OTHER', 'PRICE_WITHDRAWN_OUR_SIDE', 'CAPACITY_DECLINED')) not valid,
    add constraint quote_source_check check (source in ('FAIR', 'WEBSITE', 'AGENT', 'B2B_PLATFORM', 'REFERRAL', 'REPEAT',
        'COLD_OUTREACH', 'OTHER')) not valid,
    add constraint quote_balance_method_check check (balance_method in ('CAD_DP', 'DA', 'LC_AT_SIGHT', 'LC_DEFERRED',
        'OPEN_ACCOUNT_INSURED')) not valid,
    add constraint quote_competitor_origin_check check (competitor_origin in ('CN', 'IN', 'EG', 'TR_DOMESTIC', 'EU', 'OTHER')) not valid,
    add constraint quote_not_quoted_reason_check check (not_quoted_reason in ('SPEC_NOT_PRODUCED', 'QTY_TOO_SMALL',
        'PRICE_NOT_COMPETITIVE', 'CAPACITY', 'CUSTOMER_RISK', 'OTHER')) not valid,
    add constraint quote_cancel_reason_check check (cancel_reason in ('NO_ADVANCE', 'NO_LC', 'CUSTOMER_CANCELLED',
        'PRICE_DISPUTE', 'OTHER')) not valid;

alter table quote_line
    add constraint quote_line_unit_check check (unit in ('TON', 'KG', 'ROLL', 'PIECE', 'M2')) not valid,
    add constraint quote_line_product_category_check check (product_category in ('GALVANIZED_WIRE', 'BLACK_ANNEALED_WIRE',
        'WELDED_MESH_PANEL', 'WELDED_FENCE_ROLL', 'OTHER')) not valid,
    add constraint quote_line_coating_check check (coating in ('NONE', 'GALVANIZED', 'PVC')) not valid;

alter table quote validate constraint quote_order_status_check;
alter table quote validate constraint quote_currency_check;
alter table quote validate constraint quote_incoterm_check;
alter table quote validate constraint quote_lost_reason_check;
alter table quote validate constraint quote_source_check;
alter table quote validate constraint quote_balance_method_check;
alter table quote validate constraint quote_competitor_origin_check;
alter table quote validate constraint quote_not_quoted_reason_check;
alter table quote validate constraint quote_cancel_reason_check;
alter table quote_line validate constraint quote_line_unit_check;
alter table quote_line validate constraint quote_line_product_category_check;
alter table quote_line validate constraint quote_line_coating_check;
