-- Quote tracker v1.1: related quote link and the final agreed price per line.
-- Revisions need no schema change (same quote_no, revision_no + 1; unique (quote_no, revision_no) exists since V2).

ALTER TABLE quote ADD COLUMN related_quote_no varchar(20);
CREATE INDEX ix_quote_related_quote_no ON quote (related_quote_no);

ALTER TABLE quote_line ADD COLUMN final_unit_price numeric(14,2);
