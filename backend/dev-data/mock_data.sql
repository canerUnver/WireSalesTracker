-- =====================================================================================================================
-- Sales backend: high-volume MOCK DATA for the LOCAL DEV database. Never run this against anything else.
--
--   !!! THIS SCRIPT WIPES ALL BUSINESS DATA (customers, quotes, leads, approvals, targets, tokens, ALL users) !!!
--
-- Run it with load-mock-data.ps1 (see README.md). It refuses to run unless the database is named 'sales' and the psql
-- variable confirm_wipe=yes is passed.
--
-- Shared dev password of every mock user (and of manager@ / rep1@ / rep2@example.test): MockPass!2026
--
-- Volume (about): 36 users, 20,000 customers (+30,000 contacts), 272,000 deals = ~300,000 quotes (10% revised),
-- ~1.2M quote lines, ~1.3M activities, ~15,000 price approvals, 30,000 leads, ~1,800 sales targets.
-- Time span: 2022-02 .. yesterday (Istanbul), skewed towards recent months (a growing business).
-- Pure set-based SQL (generate_series + INSERT ... SELECT), seeded with setseed() so reruns give similar data.
-- Flyway-seeded tables (setting, price_base, price_extra, country_rule, trade_measure, flyway_schema_history) are not
-- touched. The whole load runs in ONE transaction: if anything fails nothing is changed.
-- =====================================================================================================================

\set ON_ERROR_STOP on
\set mock_password 'MockPass!2026'
\set ndeals 272000
\set ncust 20000
\timing on

-- ---- Safety guard ---------------------------------------------------------------------------------------------
\if :{?confirm_wipe}
\else
  \set confirm_wipe no
\endif
SELECT (current_database() = 'sales' AND :'confirm_wipe' = 'yes') AS safe \gset
\if :safe
\else
  SELECT 'ABORT: mock_data.sql only runs on database "sales" with -v confirm_wipe=yes (it wipes all business data).' AS message;
  \echo ABORT: refusing to run (database must be sales and confirm_wipe=yes).
  DO $$ BEGIN RAISE EXCEPTION 'mock_data.sql aborted by the safety guard'; END $$;
  \quit
\endif

-- Business "today" in Istanbul, the date the backend uses.
SELECT (now() AT TIME ZONE 'Europe/Istanbul')::date AS today \gset

CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS pg_stat_statements;

SELECT setseed(0.42);

BEGIN;
SET LOCAL work_mem = '256MB';
SET LOCAL synchronous_commit = off;

-- ---- Helpers (session-local, dropped at disconnect) ------------------------------------------------------------
-- Same algorithm as CustomerNameNormalizer.normalize().
CREATE FUNCTION pg_temp.cust_norm(n text) RETURNS text LANGUAGE plpgsql IMMUTABLE AS $$
DECLARE
  s text;
  removed boolean := true;
  suf text;
  sufs text[] := ARRAY['ltd','limited','gmbh','srl','s r l','bv','b v','sl','s l','sa','a s','as','inc','llc'];
BEGIN
  -- chr(304) = capital dotted I, then c-cedilla, g-breve, dotless i, o-umlaut, s-cedilla, u-umlaut.
  s := btrim(regexp_replace(
         translate(lower(replace(n, chr(304), 'i')),
                   chr(231) || chr(287) || chr(305) || chr(246) || chr(351) || chr(252) || '.,', 'cgiosu  '),
         '\s+', ' ', 'g'));
  WHILE removed LOOP
    removed := false;
    FOREACH suf IN ARRAY sufs LOOP
      IF right(s, length(suf) + 1) = ' ' || suf THEN
        s := btrim(left(s, length(s) - length(suf) - 1));
        removed := true;
        EXIT;
      END IF;
    END LOOP;
  END LOOP;
  RETURN regexp_replace(s, '(?<![a-z0-9])([a-z]) (?=[a-z](?![a-z0-9]))', '\1', 'g');
END $$;

-- QuoteMath.pricePerTon / QuoteMath.tons
CREATE FUNCTION pg_temp.ppt(unit text, price numeric, w numeric) RETURNS numeric LANGUAGE sql IMMUTABLE AS $$
  SELECT CASE unit WHEN 'TON' THEN round(price, 2) WHEN 'KG' THEN round(price * 1000, 2)
              ELSE CASE WHEN w IS NULL OR w <= 0 THEN NULL ELSE round(price * 1000 / w, 2) END END $$;
CREATE FUNCTION pg_temp.tons(unit text, qty numeric, w numeric) RETURNS numeric LANGUAGE sql IMMUTABLE AS $$
  SELECT CASE unit WHEN 'TON' THEN round(qty, 3) WHEN 'KG' THEN round(qty / 1000, 3)
              ELSE CASE WHEN w IS NULL THEN NULL ELSE round(qty * w / 1000, 3) END END $$;
CREATE FUNCTION pg_temp.pick_source(u float8) RETURNS text LANGUAGE sql IMMUTABLE AS $$
  SELECT CASE WHEN u < .12 THEN 'FAIR' WHEN u < .37 THEN 'WEBSITE' WHEN u < .49 THEN 'AGENT' WHEN u < .67 THEN 'B2B_PLATFORM'
              WHEN u < .75 THEN 'REFERRAL' WHEN u < .95 THEN 'REPEAT' WHEN u < .98 THEN 'COLD_OUTREACH' ELSE 'OTHER' END $$;

-- ---- Wipe business data (Flyway-seeded reference tables stay) -------------------------------------------------------
TRUNCATE quote_activity_line_price, quote_activity, price_approval_line, price_approval, quote_line, quote,
         lead, customer_contact, customer, sales_target, refresh_token, quote_number_counter, app_user
         RESTART IDENTITY CASCADE;

-- ---- Word lists -----------------------------------------------------------------------------------------------
CREATE TEMP TABLE wl AS SELECT
  ARRAY['Alpha','Atlas','Baltic','Delta','Euro','Nordic','Orion','Vega','Helios','Titan','Mega','Prima','Nova','Terra',
        'Solid','Rapid','Prime','Global','Inter','Trans','Pan','Eco','Agro','Build','Royal','Golden','Silver','Blue',
        'Green','Star','Sun','Gulf','Levant','Atlantic','Pacific','Danube','Adriatic','Aegean','Balkan','Alpine',
        'Rhine','Nile','Tigris','Sahara','Mediterra','Continental','Meridian','Summit']::text[] AS pre,
  ARRAY['Mueller','Schmidt','Fischer','Weber','Wagner','Becker','Rossi','Ferrari','Russo','Bianchi','Romano','Kowalski',
        'Nowak','Wisniewski','Popescu','Ionescu','Dimitrov','Georgiev','Papadopoulos','Nikolaidis','Dubois','Martin',
        'Moreau','Garcia','Lopez','Fernandez','Jansen','De Vries','Bakker','Smith','Taylor','Murphy','Cohen','Levi',
        'Haddad','Al Farsi','Al Mansour','Khalil','Hassan','Mansour','Benali','Cherif','Johnson','Miller','Petrov',
        'Kovac','Horvat','Novak']::text[] AS sur,
  ARRAY['Trading','Metal','Steel','Wire','Fence','Construction','Building Materials','Hardware','Supply','Distribution',
        'Industrial','Agro','Import Export','Group','Systems','Solutions','Logistics','Engineering','Trade','Materials',
        'Partners','Products','Mesh','Fencing','Cables','Commerce','Ferro','Metals','Stockholding','Netting']::text[] AS noun,
  ARRAY['Anna','Peter','Maria','Jan','Luca','Marco','Giulia','Andrei','Elena','Nikos','Sofia','Pierre','Claire','Carlos',
        'Lucia','Tom','Sarah','David','Ahmed','Omar','Fatima','Yusuf','Layla','Karim','Samir','Nadia','Hassan','Ioana',
        'Stefan','Katarzyna','Piotr','Dimitar','Maya','John','Emily','Ali','Mehdi','Rania','Tarek','Sandra']::text[] AS fn,
  ARRAY['Schneider','Hoffmann','Bauer','Koch','Richter','Costa','Greco','Conti','Marino','Lewandowski','Zielinski',
        'Constantin','Stoica','Ivanov','Stoyanov','Pappas','Karagiannis','Leroy','Roux','Fontaine','Sanchez','Ramirez',
        'Visser','Smit','Brown','Wilson','Katz','Mizrahi','Nasser','Saleh','Rahman','Aziz','Farouk','Idris','Slimani',
        'Bouzid','Anderson','Clark','Horvath','Marek']::text[] AS ln,
  ARRAY['Big 5 Dubai','Bauma Munich','Eurobuild Paris','Batimat Paris','Construma Budapest','Iran Build','Intermat Paris',
        'Agritechnica Hannover','Fensterbau Nuremberg','Wire Dusseldorf']::text[] AS fairs;

-- Export markets: code, weight, dial code, EUR share of quotes, destination port, legal-form suffixes, language.
CREATE TEMP TABLE cw AS
SELECT row_number() OVER () AS ci, t.*, sum(w) OVER (ORDER BY ord) AS cum
FROM (VALUES
 (1,'DE',8.0,'+49',0.85,'Hamburg',ARRAY['GmbH','GmbH & Co. KG'],'de'),
 (2,'NL',5.0,'+31',0.85,'Rotterdam',ARRAY['B.V.'],'nl'),
 (3,'FR',6.0,'+33',0.85,'Marsilya',ARRAY['SARL','SAS'],'fr'),
 (4,'IT',8.0,'+39',0.85,'Cenova',ARRAY['S.r.l.','S.p.A.'],'it'),
 (5,'PL',6.0,'+48',0.80,'Gdansk',ARRAY['Sp. z o.o.'],'pl'),
 (6,'RO',5.0,'+40',0.80,U&'K\00F6stence',ARRAY['S.R.L.'],'ro'),
 (7,'BG',4.0,'+359',0.80,'Varna',ARRAY['EOOD','Ltd'],'bg'),
 (8,'GR',5.0,'+30',0.80,'Pire',ARRAY['S.A.','Ltd'],'el'),
 (9,'ES',5.0,'+34',0.85,'Valencia',ARRAY['S.L.','S.A.'],'es'),
 (10,'PT',2.0,'+351',0.85,'Leixoes',ARRAY['Lda','S.A.'],'pt'),
 (11,'BE',3.0,'+32',0.85,'Anvers',ARRAY['NV','BVBA'],'nl'),
 (12,'AT',2.0,'+43',0.85,'Koper',ARRAY['GmbH'],'de'),
 (13,'CZ',2.0,'+420',0.80,'Hamburg',ARRAY['s.r.o.'],'cs'),
 (14,'HU',2.0,'+36',0.80,'Koper',ARRAY['Kft'],'hu'),
 (15,'GB',5.0,'+44',0.50,'Felixstowe',ARRAY['Ltd','Limited'],'en'),
 (16,'IE',2.0,'+353',0.60,'Dublin',ARRAY['Ltd'],'en'),
 (17,'IL',3.0,'+972',0.20,'Hayfa',ARRAY['Ltd'],'en'),
 (18,'IQ',5.0,'+964',0.03,'Umm Qasr',ARRAY['Co. Ltd','Trading LLC'],'ar'),
 (19,'SA',5.0,'+966',0.05,'Cidde',ARRAY['Trading Co. Ltd','LLC'],'ar'),
 (20,'AE',5.0,'+971',0.05,'Jebel Ali',ARRAY['LLC','FZE'],'ar'),
 (21,'EG',5.0,'+20',0.10,U&'\0130skenderiye',ARRAY['S.A.E.','Co. Ltd'],'ar'),
 (22,'MA',3.0,'+212',0.20,'Kazablanka',ARRAY['SARL','S.A.'],'fr'),
 (23,'DZ',3.0,'+213',0.10,'Cezayir',ARRAY['SARL','EURL'],'fr'),
 (24,'LY',2.0,'+218',0.05,'Misrata',ARRAY['Co. Ltd'],'ar'),
 (25,'JO',2.0,'+962',0.05,'Akabe',ARRAY['Co. Ltd','LLC'],'ar'),
 (26,'LB',1.0,'+961',0.05,'Beyrut',ARRAY['SAL','Co.'],'ar'),
 (27,'KW',1.5,'+965',0.05,'Shuwaikh',ARRAY['Co. W.L.L.'],'ar'),
 (28,'QA',1.0,'+974',0.05,'Doha',ARRAY['W.L.L.'],'ar'),
 (29,'US',3.0,'+1',0.10,'Houston',ARRAY['Inc.','LLC'],'en'),
 (30,'CA',1.5,'+1',0.20,'Montreal',ARRAY['Inc.','Ltd'],'en'),
 (31,'UA',2.0,'+380',0.50,'Odesa',ARRAY['LLC'],'uk'),
 (32,'GE',2.0,'+995',0.20,'Poti',ARRAY['LLC'],'ka'),
 (33,'AZ',1.5,'+994',0.10,U&'Bak\00FC',ARRAY['LLC'],'az'),
 (34,'KZ',1.5,'+7',0.05,'Aktau',ARRAY['LLP'],'ru'),
 (35,'NG',1.0,'+234',0.05,'Lagos',ARRAY['Ltd'],'en'),
 (36,'GH',1.0,'+233',0.05,'Tema',ARRAY['Ltd'],'en'),
 (37,'TN',1.5,'+216',0.20,'Tunus',ARRAY['SARL'],'fr'),
 (38,'RS',1.5,'+381',0.70,'Belgrad',ARRAY['d.o.o.'],'sr'),
 (39,'HR',1.0,'+385',0.80,'Rijeka',ARRAY['d.o.o.'],'hr'),
 (40,'SK',1.0,'+421',0.80,'Koper',ARRAY['s.r.o.'],'sk')
) AS t(ord, code, w, dial, eur_pct, port, sfx, lang);

-- ---- Users ----------------------------------------------------------------------------------------------------
CREATE TEMP TABLE mock_pw AS SELECT crypt(:'mock_password', gen_salt('bf', 10)) AS h;

CREATE TEMP TABLE mu AS
SELECT md5('mock-user-' || email)::uuid AS id, email, full_name, role, rep_no
FROM (
  SELECT 'manager@example.test' AS email, U&'Deneme Y\00F6netici' AS full_name, 'MANAGER' AS role, NULL::int AS rep_no
  UNION ALL SELECT 'rep1@example.test', 'Deneme Temsilci Bir', 'REP', 1
  UNION ALL SELECT 'rep2@example.test', U&'Deneme Temsilci \0130ki', 'REP', 2
  UNION ALL SELECT 'mgr0' || n || '@mock.example.test',
         (ARRAY['Hakan Yildiz','Selin Arslan','Murat Kaya'])[n], 'MANAGER', NULL
    FROM generate_series(1, 3) n
  UNION ALL SELECT 'rep' || lpad(n::text, 2, '0') || '@mock.example.test',
         (ARRAY['Ahmet','Mehmet','Mustafa','Ayse','Fatma','Emre','Burak','Elif','Zeynep','Can','Cem','Deniz','Ece','Furkan',
                'Gizem','Hasan','Ibrahim','Kerem','Leyla','Merve','Naz','Onur','Pelin','Serkan','Tolga','Umut','Volkan',
                'Yasemin','Zafer','Baris'])[n]
         || ' ' ||
         (ARRAY['Yilmaz','Kaya','Demir','Sahin','Celik','Yildiz','Aydin','Ozdemir','Arslan','Dogan','Kilic','Aslan',
                'Cetin','Kara','Koc','Kurt','Ozkan','Simsek','Polat','Tas','Karaca','Acar','Gunes','Erdogan','Bulut',
                'Yavuz','Kaplan','Tekin','Guler','Aksoy'])[((n * 7) % 30) + 1],
         'REP', n + 2
    FROM generate_series(1, 30) n
) u;

INSERT INTO app_user (id, email, full_name, role, active, password_hash, must_change_password, password_changed_at,
                      last_login_at, created_at, updated_at, version)
SELECT mu.id, mu.email, mu.full_name, mu.role, true, mock_pw.h, false,
       TIMESTAMPTZ '2021-12-01 09:00+03', now() - (random() * 5) * interval '1 day',
       TIMESTAMPTZ '2021-12-01 09:00+03', TIMESTAMPTZ '2021-12-01 09:00+03', 0
FROM mu CROSS JOIN mock_pw;

-- Rep pool in a stable order: rep1, rep2, then the 30 mock reps.
CREATE TEMP TABLE mr AS
SELECT row_number() OVER (ORDER BY rep_no) AS rn, id FROM mu WHERE role = 'REP';
CREATE TEMP TABLE mm AS
SELECT row_number() OVER (ORDER BY email) AS rn, id FROM mu WHERE role = 'MANAGER';

-- ---- Customers (staging) --------------------------------------------------------------------------------------
CREATE TEMP TABLE mc_a AS
WITH g AS (
  SELECT i, random() rc, random() r1, random() r2, random() r3, random() r4, random() r5, random() r6, random() r7,
         random() r8, random() r9
  FROM generate_series(1, :ncust) i
), c AS (
  SELECT g.*, cc.code, cc.dial, cc.eur_pct, cc.port, cc.lang,
         cc.sfx[1 + floor(g.r4 * cardinality(cc.sfx))::int] AS suffix,
         (CASE WHEN g.r1 < 0.5 THEN wl.pre[1 + floor(g.r2 * cardinality(wl.pre))::int]
               ELSE wl.sur[1 + floor(g.r2 * cardinality(wl.sur))::int] END
          || ' ' || wl.noun[1 + floor(g.r3 * cardinality(wl.noun))::int]) AS base
  FROM g CROSS JOIN wl
  CROSS JOIN LATERAL (SELECT * FROM cw WHERE cum >= g.rc * (SELECT max(cum) FROM cw) ORDER BY cum LIMIT 1) cc
)
SELECT c.*, row_number() OVER (PARTITION BY code, pg_temp.cust_norm(base || ' ' || suffix) ORDER BY i) AS rn
FROM c;

CREATE TEMP TABLE mc AS
SELECT x.*, pg_temp.cust_norm(x.name) AS norm
FROM (
  SELECT a.i, md5('cust-' || a.i)::uuid AS id,
         CASE WHEN a.rn > 1 THEN a.base || ' ' || (100 + a.rn) ELSE a.base END || ' ' || a.suffix AS name,
         CASE WHEN a.rn > 1 THEN a.base || ' ' || (100 + a.rn) ELSE a.base END AS base2,
         a.code, a.dial, a.eur_pct, a.port, a.lang, a.r6,
         mr.id AS owner_id,
         CASE WHEN a.r8 < 0.08 THEN NULL
              WHEN a.r7 < .30 THEN 'DISTRIBUTOR' WHEN a.r7 < .48 THEN 'FENCE_INSTALLER' WHEN a.r7 < .63 THEN 'CONTRACTOR_PROJECT'
              WHEN a.r7 < .71 THEN 'AGRICULTURE' WHEN a.r7 < .85 THEN 'MANUFACTURER' WHEN a.r7 < .95 THEN 'RETAIL'
              ELSE 'OTHER' END AS segment,
         CASE WHEN a.r9 < 0.08 THEN split_part(a.base, ' ', 1) || ' Group' END AS group_name,
         pg_temp.pick_source(a.r9) AS source,
         wl.fn[1 + floor(random() * cardinality(wl.fn))::int] AS c1_first,
         wl.ln[1 + floor(random() * cardinality(wl.ln))::int] AS c1_last,
         random() AS r_crt
  FROM mc_a a CROSS JOIN wl
  JOIN mr ON mr.rn = 1 + floor((SELECT count(*) FROM mr) * power(a.r5, 1.3))::int
) x;
DROP TABLE mc_a;
CREATE UNIQUE INDEX ON mc (code, norm);
CREATE UNIQUE INDEX ON mc (i);
ANALYZE mc;

-- ---- Deals (one row per quote number) -------------------------------------------------------------------------
-- b = date the (final) quote was sent, or the inquiry date for DRAFT / NOT_QUOTED. Skewed towards recent months.
CREATE TEMP TABLE md0 AS
SELECT d,
       1 + floor(:ncust * power(random(), 1.5))::int AS ci,
       (:'today'::date - 1) - floor(((:'today'::date - 1) - DATE '2022-02-20') * power(random(), 1.6))::int AS b,
       random() u_st, random() u_st2, random() u_rev, random() u_rev2, random() u_gap, random() u_lag, random() u_val,
       random() u_c, random() u_c2, random() u_d, random() u_x, random() u_neg, random() u_cur, random() u_bf,
       random() u_inc, random() u_adv, random() u_bal, random() u_comp, random() u_src, random() u_lr, random() u_cmp,
       random() u_ord, random() u_pi, random() u_fv, random() u_lt, random() u_misc, random() u_misc2
FROM generate_series(1, :ndeals) d;

-- Status by age of the deal. Live (SENT/NEGOTIATING) quotes can only be recent: the nightly expiry job would have
-- expired them otherwise (validity is at most 30 days).
CREATE TEMP TABLE md1 AS
SELECT m.*,
 CASE
  WHEN m.a <= 2 THEN
    CASE WHEN m.u_st < .12 THEN 'DRAFT' WHEN m.u_st < .57 THEN 'SENT' WHEN m.u_st < .92 THEN 'NEGOTIATING' ELSE 'NOT_QUOTED' END
  WHEN m.a <= 25 THEN
    CASE WHEN m.u_st < .10 THEN 'DRAFT' WHEN m.u_st < .40 THEN 'SENT' WHEN m.u_st < .68 THEN 'NEGOTIATING'
         WHEN m.u_st < .76 THEN 'WON' WHEN m.u_st < .84 THEN 'LOST'
         WHEN m.u_st < .94 THEN CASE WHEN m.a >= 9 THEN 'EXPIRED' ELSE 'SENT' END
         ELSE 'NOT_QUOTED' END
  ELSE
    CASE WHEN m.u_st2 < CASE WHEN m.a <= 200 THEN .08 ELSE .012 END THEN 'DRAFT'
         WHEN m.u_st < .285 THEN 'WON' WHEN m.u_st < .625 THEN 'LOST' WHEN m.u_st < .965 THEN 'EXPIRED'
         ELSE 'NOT_QUOTED' END
 END AS status
FROM (SELECT md0.*, (:'today'::date - md0.b) AS a FROM md0) m;
DROP TABLE md0;

-- Dates and validity.
CREATE TEMP TABLE md2 AS
WITH s AS (
  SELECT m.*,
         (m.status IN ('SENT','NEGOTIATING','WON','LOST','EXPIRED')) AS sentlike,
         CASE WHEN m.status IN ('SENT','NEGOTIATING','WON','LOST','EXPIRED') AND m.u_rev < 0.095
              THEN CASE WHEN m.u_rev2 < 0.12 THEN 2 ELSE 1 END ELSE 0 END AS rev_cnt,
         3 + floor(m.u_gap * 8)::int AS gap,
         (ARRAY[7,14,14,21,30,30])[1 + floor(m.u_val * 6)::int] AS v0
  FROM md1 m
), v AS (
  SELECT s.*,
         CASE s.status WHEN 'SENT' THEN greatest(s.v0, s.a) WHEN 'NEGOTIATING' THEN greatest(s.v0, s.a)
                       WHEN 'EXPIRED' THEN least(s.v0, s.a - 2) WHEN 'WON' THEN s.v0 WHEN 'LOST' THEN s.v0 END AS validity
  FROM s
), w AS (
  SELECT v.*, v.b + v.validity AS valid_until,
         CASE WHEN v.status = 'WON' THEN v.b + 1 + floor(v.u_c * least(v.validity + 5, v.a - 1))::int END AS won_at,
         (v.status = 'LOST' AND v.validity <= v.a - 3 AND v.u_x < 0.25) AS via_exp,
         CASE WHEN v.status = 'NOT_QUOTED' THEN least(v.b + 1 + floor(v.u_c * 7)::int, :'today'::date - 1) END AS nq_date,
         CASE WHEN v.sentlike THEN v.b - v.rev_cnt * v.gap END AS sent1,
         CASE WHEN v.sentlike THEN v.b - v.rev_cnt * v.gap - floor(power(v.u_lag, 2) * 8)::int ELSE v.b END AS inq
  FROM v
), x AS (
  SELECT w.*,
         CASE w.status WHEN 'EXPIRED' THEN w.valid_until + 1
              WHEN 'LOST' THEN CASE WHEN w.via_exp THEN w.valid_until + 1
                                    ELSE w.b + 1 + floor(w.u_c * least(w.validity, w.a - 1))::int END END AS missed_at
  FROM w
), y AS (
  SELECT x.*,
         CASE WHEN x.status = 'LOST' THEN
              CASE WHEN x.via_exp THEN x.missed_at + 1 + floor(x.u_d * least(20, :'today'::date - 1 - x.missed_at))::int
                   ELSE x.missed_at END END AS lost_at,
         CASE x.status WHEN 'NEGOTIATING' THEN true WHEN 'WON' THEN x.u_neg < 0.6
                       WHEN 'LOST' THEN (NOT x.via_exp AND x.u_neg < 0.5) WHEN 'EXPIRED' THEN x.u_neg < 0.3
                       ELSE false END AS went_neg,
         CASE x.status WHEN 'NEGOTIATING' THEN x.b + floor(x.u_c2 * x.a)::int
                       WHEN 'WON' THEN x.b + floor(x.u_c2 * (x.won_at - x.b))::int
                       WHEN 'LOST' THEN x.b + floor(x.u_c2 * (x.missed_at - x.b))::int
                       WHEN 'EXPIRED' THEN x.b + floor(x.u_c2 * (x.valid_until - x.b))::int END AS neg_date,
         extract(year FROM x.inq)::int AS qyear
  FROM x
)
SELECT y.*, row_number() OVER (PARTITION BY y.qyear ORDER BY y.inq, y.d) AS qn
FROM y;
DROP TABLE md1;


-- Random Istanbul timestamp on date d, between start_min and start_min + span_min minutes after midnight.
CREATE FUNCTION pg_temp.ts(d date, start_min int, span_min int) RETURNS timestamptz LANGUAGE sql VOLATILE AS $$
  SELECT (d + (start_min + floor(random() * span_min))::int * interval '1 minute') AT TIME ZONE 'Europe/Istanbul' $$;

-- Commercial terms, loss data, order confirmation.
CREATE TEMP TABLE md3 AS
WITH t1 AS (
  SELECT m.*, mc.id AS cust_id, mc.owner_id, mc.code AS ccode, mc.port, mc.eur_pct,
         (m.u_bf < CASE WHEN m.sentlike THEN 0.045 ELSE 0.18 END) AS bf
  FROM md2 m JOIN mc ON mc.i = m.ci
), t2 AS (
  SELECT t1.*,
         (t1.sentlike OR t1.bf OR t1.u_comp < 0.7) AS complete,
         CASE WHEN t1.u_cur < t1.eur_pct THEN 'EUR' ELSE 'USD' END AS currency,
         CASE WHEN t1.bf THEN (ARRAY['FOB','EXW','FCA'])[1 + floor(t1.u_inc * 3)::int]
              WHEN t1.u_inc < .25 THEN 'FOB' WHEN t1.u_inc < .43 THEN 'CIF' WHEN t1.u_inc < .58 THEN 'CFR'
              WHEN t1.u_inc < .70 THEN 'EXW' WHEN t1.u_inc < .75 THEN 'FCA' WHEN t1.u_inc < .87 THEN 'DAP'
              WHEN t1.u_inc < .90 THEN 'CPT' WHEN t1.u_inc < .92 THEN 'CIP' WHEN t1.u_inc < .96 THEN 'DDP'
              ELSE 'DPU' END AS incoterm_raw,
         (ARRAY[0,10,20,30,30,30,40,50,100])[1 + floor(t1.u_adv * 9)::int] AS adv_raw,
         pg_temp.pick_source(t1.u_src) AS source
  FROM t1
), t3 AS (
  SELECT t2.*,
         CASE WHEN t2.complete THEN t2.incoterm_raw END AS incoterm,
         (t2.complete AND t2.incoterm_raw IN ('CFR','CIF','CPT','CIP','DAP','DPU','DDP')) AS freight_included,
         CASE WHEN t2.complete THEN t2.adv_raw END AS advance_percent,
         CASE WHEN t2.status = 'LOST' THEN
           CASE WHEN t2.via_exp AND t2.u_x < 0.15 THEN 'NO_RESPONSE'
                WHEN t2.u_lr < .34 THEN 'PRICE' WHEN t2.u_lr < .42 THEN 'COMPETITOR' WHEN t2.u_lr < .50 THEN 'LEAD_TIME'
                WHEN t2.u_lr < .62 THEN 'NO_RESPONSE' WHEN t2.u_lr < .69 THEN 'PAYMENT_TERMS'
                WHEN t2.u_lr < .75 THEN 'PROJECT_CANCELLED' WHEN t2.u_lr < .80 THEN 'FREIGHT_LOGISTICS'
                WHEN t2.u_lr < .84 THEN 'SPEC_NOT_AVAILABLE' WHEN t2.u_lr < .87 THEN 'MOQ_QUANTITY'
                WHEN t2.u_lr < .89 THEN 'COMPLIANCE' WHEN t2.u_lr < .91 THEN 'TRADE_MEASURE' WHEN t2.u_lr < .94 THEN 'OTHER'
                WHEN t2.u_lr < .97 THEN 'PRICE_WITHDRAWN_OUR_SIDE' ELSE 'CAPACITY_DECLINED' END END AS lost_reason,
         CASE WHEN t2.status = 'WON' THEN
           CASE WHEN :'today'::date - t2.won_at < 20 THEN 'AWAITING_CONFIRMATION'
                WHEN :'today'::date - t2.won_at >= 50 AND t2.u_ord < .07 THEN 'CANCELLED'
                WHEN t2.u_ord < .10 THEN 'AWAITING_CONFIRMATION' ELSE 'CONFIRMED' END END AS order_status,
         CASE WHEN t2.status = 'NOT_QUOTED'
              THEN (ARRAY['SPEC_NOT_PRODUCED','QTY_TOO_SMALL','PRICE_NOT_COMPETITIVE','CAPACITY','CUSTOMER_RISK','OTHER'])[1 + floor(t2.u_misc * 6)::int]
         END AS nq_reason
  FROM t2
), t4 AS (
  SELECT t3.*,
         CASE WHEN NOT t3.complete THEN NULL
              WHEN t3.incoterm IN ('EXW','FCA') THEN U&'Alia\011Fa fabrikas\0131'
              WHEN t3.incoterm = 'FOB' THEN U&'\0130zmir' ELSE t3.port END AS named_place,
         CASE WHEN NOT t3.complete OR t3.advance_percent = 100 THEN NULL
              WHEN t3.u_bal < .35 THEN 'CAD_DP' WHEN t3.u_bal < .45 THEN 'DA' WHEN t3.u_bal < .70 THEN 'LC_AT_SIGHT'
              WHEN t3.u_bal < .85 THEN 'LC_DEFERRED' ELSE 'OPEN_ACCOUNT_INSURED' END AS balance_method,
         CASE WHEN t3.complete THEN 2 + floor(t3.u_lt * 7)::int END AS lead_min,
         CASE WHEN t3.lost_reason IN ('PRICE','COMPETITOR') THEN
           CASE WHEN t3.u_cmp < 0.28 THEN 'CN' WHEN t3.u_cmp < 0.42 THEN 'TR_DOMESTIC' WHEN t3.u_cmp < 0.52 THEN 'IN'
                WHEN t3.u_cmp < 0.58 THEN 'EG' WHEN t3.u_cmp < 0.66 THEN 'EU' WHEN t3.u_cmp < 0.70 THEN 'OTHER' END END AS competitor_origin,
         CASE WHEN t3.lost_reason = 'OTHER' THEN U&'M\00FC\015Fteri karma sipari\015F i\00E7in ba\015Fka bir tedarik\00E7iyi se\00E7ti'
              WHEN t3.lost_reason IS NOT NULL AND t3.u_misc2 < 0.2
              THEN (ARRAY[U&'M\00FC\015Fteri yerel stoktan sat\0131n ald\0131',U&'Proje gelecek y\0131la ertelendi',U&'M\00FC\015Fteri daha k\0131sa termin istiyor'])[1 + floor(t3.u_misc * 3)::int]
         END AS lost_note,
         CASE WHEN t3.nq_reason = 'OTHER' THEN U&'Mevcut \00FCr\00FCn gam\0131m\0131z\0131n d\0131\015F\0131nda'
              WHEN t3.nq_reason IS NOT NULL AND t3.u_misc2 < 0.3 THEN U&'Fabrika m\00FCd\00FCr\00FC ile g\00F6r\00FC\015F\00FCld\00FC' END AS nq_note,
         CASE t3.source WHEN 'FAIR' THEN (SELECT fairs[1 + floor(t3.u_misc2 * 10)::int] FROM wl)
                        WHEN 'B2B_PLATFORM' THEN (ARRAY['Alibaba','Europages','TradeKey'])[1 + floor(t3.u_misc2 * 3)::int] END AS source_detail,
         CASE WHEN t3.order_status IN ('CONFIRMED','CANCELLED') THEN t3.won_at + 1 + floor(t3.u_pi * 4)::int END AS pi_date,
         CASE WHEN t3.status = 'WON' AND t3.u_misc < 0.5 THEN 'SO-' || t3.qyear || '-' || lpad(t3.qn::text, 5, '0') END AS order_reference
  FROM t3
), t5 AS (
  SELECT t4.*,
         CASE WHEN t4.complete THEN t4.lead_min + 1 + floor(t4.u_misc2 * 4)::int END AS lead_max,
         CASE WHEN t4.competitor_origin IS NOT NULL
              THEN round(((850 + 400 * t4.u_misc) * CASE WHEN t4.currency = 'EUR' THEN 0.92 ELSE 1 END)::numeric, 2) END AS competitor_price,
         CASE WHEN t4.pi_date IS NOT NULL THEN 'PI-' || extract(year FROM t4.pi_date)::int || '-' || lpad((t4.d % 100000)::text, 5, '0') END AS pi_no,
         CASE WHEN t4.order_status = 'CONFIRMED' THEN t4.pi_date + 3 + floor(t4.u_misc2 * 12)::int END AS confirmed_at,
         CASE WHEN t4.order_status = 'CANCELLED' THEN t4.pi_date + 10 + floor(t4.u_misc2 * 30)::int END AS cancelled_at,
         CASE WHEN t4.order_status = 'CANCELLED'
              THEN (ARRAY['NO_ADVANCE','NO_LC','CUSTOMER_CANCELLED','PRICE_DISPUTE','OTHER'])[1 + floor(t4.u_lr * 5)::int] END AS cancel_reason
  FROM t4
)
SELECT t5.*,
       CASE WHEN t5.order_status = 'CONFIRMED' AND t5.advance_percent > 0 THEN t5.confirmed_at END AS advance_received_at,
       CASE WHEN t5.order_status = 'CONFIRMED' AND t5.balance_method LIKE 'LC%' THEN t5.confirmed_at - 1 END AS lc_received_at,
       CASE WHEN t5.cancel_reason = 'OTHER' THEN U&'M\00FC\015Fteri proje kapsam\0131n\0131 de\011Fi\015Ftirdi' END AS cancel_note
FROM t5;
DROP TABLE md2;
CREATE UNIQUE INDEX ON md3 (d);
ANALYZE md3;

-- ---- Template lines per deal (the first revision's lines; later revisions copy them with lower prices) ------------
CREATE TEMP TABLE mt AS
WITH g AS (
  SELECT m.d, m.b, m.currency, m.bf, n AS line_no,
         random() u1, random() u2, random() u3, random() u4, random() u5, random() u6, random() u7, random() u8, random() u9,
         random() u10, random() u11, random() u12
  -- nl is computed in a subquery: a random() directly in the LATERAL argument would be evaluated only once.
  FROM (SELECT md3.*, 1 + floor(8 * power(random(), 1.25))::int AS nl FROM md3) m
  CROSS JOIN LATERAL generate_series(1, m.nl) n
), c AS (
  SELECT g.*,
         CASE WHEN g.bf AND g.line_no = 1 THEN 'GALVANIZED_WIRE'
              WHEN g.u1 < .38 THEN 'GALVANIZED_WIRE' WHEN g.u1 < .55 THEN 'BLACK_ANNEALED_WIRE'
              WHEN g.u1 < .77 THEN 'WELDED_MESH_PANEL' WHEN g.u1 < .95 THEN 'WELDED_FENCE_ROLL' ELSE 'OTHER' END AS cat
  FROM g
), d AS (
  SELECT c.*,
         (CASE c.cat
            WHEN 'GALVANIZED_WIRE' THEN (ARRAY[0.9,1.2,1.6,2.0,2.5,3.0,3.4,4.0])[1 + floor(c.u2 * 8)::int]
            WHEN 'BLACK_ANNEALED_WIRE' THEN (ARRAY[1.0,1.2,1.6,2.0,2.5,3.0])[1 + floor(c.u2 * 6)::int]
            WHEN 'WELDED_MESH_PANEL' THEN (ARRAY[3.0,3.5,4.0,5.0,6.0,8.0])[1 + floor(c.u2 * 6)::int]
            WHEN 'WELDED_FENCE_ROLL' THEN (ARRAY[2.0,2.5,2.8,3.0])[1 + floor(c.u2 * 4)::int]
            ELSE (ARRAY[1.0,1.5,2.0])[1 + floor(c.u2 * 3)::int] END)::numeric AS dia,
         CASE c.cat WHEN 'GALVANIZED_WIRE' THEN 'GALVANIZED' WHEN 'BLACK_ANNEALED_WIRE' THEN 'NONE'
              WHEN 'WELDED_MESH_PANEL' THEN CASE WHEN c.u3 < .6 THEN 'GALVANIZED' WHEN c.u3 < .85 THEN 'PVC' ELSE 'NONE' END
              WHEN 'WELDED_FENCE_ROLL' THEN CASE WHEN c.u3 < .55 THEN 'PVC' ELSE 'GALVANIZED' END
              ELSE 'NONE' END AS coating,
         CASE WHEN c.bf AND c.line_no = 1 THEN 'TON'
              WHEN c.cat = 'GALVANIZED_WIRE' THEN CASE WHEN c.u4 < .72 THEN 'TON' WHEN c.u4 < .82 THEN 'KG' ELSE 'ROLL' END
              WHEN c.cat = 'BLACK_ANNEALED_WIRE' THEN CASE WHEN c.u4 < .8 THEN 'TON' ELSE 'ROLL' END
              WHEN c.cat = 'WELDED_MESH_PANEL' THEN CASE WHEN c.u4 < .6 THEN 'PIECE' WHEN c.u4 < .7 THEN 'M2' ELSE 'TON' END
              WHEN c.cat = 'WELDED_FENCE_ROLL' THEN CASE WHEN c.u4 < .8 THEN 'ROLL' ELSE 'TON' END
              ELSE CASE WHEN c.u4 < .6 THEN 'TON' ELSE 'KG' END END AS unit
  FROM c
), e AS (
  SELECT d.*,
         CASE WHEN d.coating = 'GALVANIZED' THEN (ARRAY[30,60,90,120,200,240])[1 + floor(d.u8 * 6)::int] END AS zinc_gsm,
         CASE d.cat WHEN 'WELDED_MESH_PANEL' THEN (ARRAY['50x50','100x100','50x100','75x150','100x200','150x150'])[1 + floor(d.u6 * 6)::int]
                    WHEN 'WELDED_FENCE_ROLL' THEN (ARRAY['50x50','60x60','75x75'])[1 + floor(d.u6 * 3)::int] END AS aperture,
         -- real unit weight (kg per roll / panel / m2); used for the price, hidden when "unknown"
         CASE d.unit WHEN 'ROLL' THEN
                CASE d.cat WHEN 'GALVANIZED_WIRE' THEN ((ARRAY[25,50,100,250,500])[1 + floor(d.u5 * 5)::int])::numeric
                           WHEN 'BLACK_ANNEALED_WIRE' THEN ((ARRAY[50,100,250,500])[1 + floor(d.u5 * 4)::int])::numeric
                           ELSE round((15 + 35 * d.u5)::numeric, 3) END
              WHEN 'PIECE' THEN round((d.dia * d.dia * (1.2 + 0.8 * d.u5))::numeric, 3)
              WHEN 'M2' THEN round((d.dia * d.dia * 0.25 * (0.8 + 0.4 * d.u5))::numeric, 3) END AS w_true,
         CASE d.unit
           WHEN 'TON' THEN CASE WHEN d.u8 < 0.03 THEN round((80 + d.u7 * 400)::numeric, 1)
                                ELSE round((5 + power(d.u7, 2.5) * 60)::numeric, 1) END
           WHEN 'KG' THEN (500 + floor(d.u7 * 400) * 50)::numeric
           WHEN 'ROLL' THEN (20 + floor(power(d.u7, 2) * 1500))::numeric
           WHEN 'PIECE' THEN (100 + floor(power(d.u7, 2) * 2500))::numeric
           ELSE (300 + floor(power(d.u7, 2) * 9000))::numeric END AS qty,
         (d.unit IN ('ROLL','PIECE','M2') AND d.u9 < 0.06) AS w_hidden
  FROM d
)
SELECT e.d, e.line_no, e.cat, e.coating, e.dia, e.zinc_gsm, e.aperture, e.unit, e.qty, e.w_true,
       CASE WHEN e.unit IN ('TON','KG') OR e.w_hidden THEN NULL ELSE e.w_true END AS w_vis,
       CASE e.cat WHEN 'WELDED_MESH_PANEL' THEN (ARRAY['2.0x3.0 m','2.5x3.0 m','1.5x2.5 m'])[1 + floor(e.u10 * 3)::int]
                  WHEN 'WELDED_FENCE_ROLL' THEN (ARRAY['1.5x25 m','1.8x25 m','2.0x25 m'])[1 + floor(e.u10 * 3)::int]
                  WHEN 'GALVANIZED_WIRE' THEN CASE WHEN e.unit = 'ROLL' THEN e.w_true::int || ' kg coil' END
                  WHEN 'BLACK_ANNEALED_WIRE' THEN CASE WHEN e.unit = 'ROLL' THEN e.w_true::int || ' kg coil' END END AS size_txt,
       CASE WHEN e.cat = 'OTHER' THEN (ARRAY[U&'Ba\011Flama teli 1,0 mm, 5 kg bobin','Dikenli tel 2,0x2,0 mm, 250 m rulo',
              'Jilet tel BTO-22, 10 m bobin',U&'\00C7ivi 3 in\00E7, 25 kg koli'])[1 + floor(e.u10 * 4)::int] END AS spec_txt,
       CASE WHEN e.u11 < .55 THEN 'TR' WHEN e.u11 < .63 THEN 'UA' WHEN e.u11 < .68 THEN 'IN' END AS melt_country,
       -- list price per ton in the deal currency (base per category, diameter premium, price drift, zinc / PVC extra)
       round((((CASE e.cat WHEN 'GALVANIZED_WIRE' THEN 980 WHEN 'BLACK_ANNEALED_WIRE' THEN 820 WHEN 'WELDED_MESH_PANEL' THEN 1120
                           WHEN 'WELDED_FENCE_ROLL' THEN 1380 ELSE 900 END)
              * greatest(0.85, least(1.2, 1 + (3 - e.dia) * 0.035))
              * (1 + 0.1 * sin(((e.b - DATE '2022-01-01') / 120.0)::float8))::numeric
              + CASE WHEN e.coating = 'GALVANIZED' THEN coalesce(e.zinc_gsm, 0) * 0.4 WHEN e.coating = 'PVC' THEN 120 ELSE 0 END)
              * CASE WHEN e.currency = 'EUR' THEN 0.92 ELSE 1 END)::numeric, 2) AS list_ppt,
       -- discount versus list in percent (floor = 3 percent): normal lines -1..2, the approval line of a bf deal 5.5..12
       CASE WHEN e.bf AND e.line_no = 1 THEN round((5.5 + 6.5 * e.u12)::numeric, 2)
            ELSE round((-1 + 3 * e.u12)::numeric, 2) END AS disc
FROM e;
CREATE INDEX ON mt (d);
ANALYZE mt;

-- ---- Quote rows (deal x revision) -----------------------------------------------------------------------------
CREATE TEMP TABLE mq AS
WITH r AS (
  SELECT m.*, rev, (rev = m.rev_cnt + 1) AS is_final, m.rev_cnt + 1 AS rev_total
  FROM md3 m CROSS JOIN LATERAL generate_series(1, m.rev_cnt + 1) rev
), s AS (
  SELECT r.*,
         CASE WHEN r.sentlike THEN r.sent1 + (r.rev - 1) * r.gap END AS sent_at,
         CASE WHEN r.is_final THEN r.status ELSE 'SUPERSEDED' END AS row_status,
         CASE WHEN NOT r.sentlike THEN NULL WHEN r.is_final THEN r.validity ELSE 14 + 7 * floor(random() * 3)::int END AS validity_row
  FROM r
), e AS (
  SELECT s.*, s.sent_at + s.validity_row AS valid_until_row,
         CASE WHEN NOT s.sentlike THEN NULL
              WHEN NOT s.is_final THEN s.sent_at + s.gap - 1
              WHEN s.status = 'WON' THEN s.won_at
              WHEN s.status = 'LOST' THEN CASE WHEN s.via_exp THEN s.valid_until ELSE s.missed_at END
              WHEN s.status = 'EXPIRED' THEN s.valid_until
              ELSE :'today'::date - 1 END AS end_d,
         ((CASE WHEN s.rev = 1 THEN s.inq ELSE s.sent_at END) + time '05:00' + floor(random() * 120)::int * interval '1 minute')
           AT TIME ZONE 'Europe/Istanbul' AS created_at,
         'Q-' || s.qyear || '-' || lpad(s.qn::text, 5, '0') AS quote_no
  FROM s
), n AS (
  SELECT e.*, CASE WHEN e.sentlike AND e.end_d - e.sent_at >= 1
                   THEN floor(random() * (1 + least(4, (e.end_d - e.sent_at) / 3)))::int ELSE 0 END AS nfu
  FROM e
)
SELECT x.*, md5('quote-' || x.qi)::uuid AS qid
FROM (SELECT row_number() OVER (ORDER BY n.d, n.rev) AS qi, n.* FROM n) x;
DROP TABLE md3;
CREATE UNIQUE INDEX ON mq (qi);
CREATE INDEX ON mq (d);
ANALYZE mq;

-- ---- Final quote lines ----------------------------------------------------------------------------------------
CREATE TEMP TABLE ml AS
WITH j AS (
  SELECT q.qi, q.qid, q.sentlike, q.row_status, q.freight_included,
         t.line_no, t.cat, t.coating, t.dia, t.zinc_gsm, t.aperture, t.unit, t.qty, t.w_vis, t.w_true, t.size_txt,
         t.spec_txt, t.melt_country, t.list_ppt,
         t.disc - 0.8 * (q.rev_total - q.rev) AS disc_k,
         random() AS uw, random() AS uw2, random() AS uf, random() AS uf2
  FROM mq q JOIN mt t ON t.d = q.d
), p AS (
  SELECT j.*,
         CASE j.unit WHEN 'TON' THEN round(j.list_ppt * (1 - j.disc_k / 100), 2)
                     WHEN 'KG' THEN round(j.list_ppt * (1 - j.disc_k / 100) / 1000, 2)
                     ELSE round(j.list_ppt * (1 - j.disc_k / 100) * j.w_true / 1000, 2) END AS unit_price
  FROM j
), q2 AS (
  SELECT p.*, pg_temp.ppt(p.unit, p.unit_price, p.w_vis) AS price_per_ton, pg_temp.tons(p.unit, p.qty, p.w_vis) AS est_tons,
         round(p.qty * p.unit_price, 2) AS line_total
  FROM p
), c AS (
  SELECT q2.*,
         CASE WHEN q2.freight_included THEN 'FREIGHT_INCLUDED' WHEN q2.price_per_ton IS NULL THEN 'UNKNOWN_WEIGHT'
              WHEN q2.cat = 'OTHER' THEN 'NO_PRICE_LIST' END AS skipped
  FROM q2
), c2 AS (
  SELECT c.*, CASE WHEN c.skipped IS NULL THEN c.list_ppt END AS chk_list FROM c
), c3 AS (
  SELECT c2.*,
         CASE WHEN c2.chk_list IS NOT NULL THEN round(c2.chk_list * 0.97, 2) END AS chk_floor,
         CASE WHEN c2.chk_list IS NOT NULL THEN round((c2.chk_list - c2.price_per_ton) * 100 / c2.chk_list, 2) END AS chk_disc
  FROM c2
), w AS (
  SELECT c3.*,
         (c3.chk_floor IS NOT NULL AND c3.price_per_ton < c3.chk_floor) AS chk_below,
         CASE WHEN c3.row_status = 'WON' THEN
           CASE WHEN c3.line_no = 1 AND c3.uw < 0.12 THEN c3.qty
                WHEN c3.uw < 0.12 THEN 0::numeric
                WHEN c3.uw < 0.75 THEN c3.qty
                WHEN c3.unit = 'TON' THEN greatest(0.1, round((c3.qty * (0.3 + 0.7 * c3.uw2))::numeric, 1))
                ELSE greatest(1, floor((c3.qty * (0.3 + 0.7 * c3.uw2))::numeric)) END END AS won_qty,
         CASE WHEN c3.row_status = 'WON' AND c3.uf < 0.4 THEN round((c3.unit_price * (1 - 0.03 * c3.uf2))::numeric, 2) END AS final_price
  FROM c3
)
SELECT w.*,
       CASE WHEN w.won_qty IS NOT NULL THEN round(w.won_qty * coalesce(w.final_price, w.unit_price), 2) END AS won_value,
       CASE WHEN w.won_qty IS NOT NULL THEN pg_temp.tons(w.unit, w.won_qty, w.w_vis) END AS won_tons,
       CASE WHEN w.won_qty > 0 THEN pg_temp.ppt(w.unit, coalesce(w.final_price, w.unit_price), w.w_vis) END AS won_ppt
FROM w;
DROP TABLE mt;
CREATE INDEX ON ml (qi);
ANALYZE ml;

CREATE TEMP TABLE mla AS
SELECT qi,
       coalesce(sum(est_tons), 0) AS total_tons,
       bool_or(est_tons IS NULL) AS tons_incomplete,
       sum(line_total) AS quote_total,
       sum(won_value) AS won_total,
       coalesce(sum(won_tons), 0) AS won_total_tons,
       bool_or(won_qty IS NOT NULL AND won_tons IS NULL) AS won_incomplete,
       bool_or(chk_below) AS any_below
FROM ml GROUP BY qi;
CREATE UNIQUE INDEX ON mla (qi);

-- ---- Follow-ups (staging, also drives next_follow_up_date and counter-offer prices) ----------------------------
CREATE TEMP TABLE fu AS
WITH f AS (
  SELECT q.qi, q.qid, q.owner_id, q.sent_at, q.end_d, k,
         random() ud, random() uc, random() uo, random() un, random() um
  FROM mq q CROSS JOIN LATERAL generate_series(1, q.nfu) k
), f2 AS (
  SELECT f.*,
         CASE WHEN f.uc < .45 THEN 'EMAIL' WHEN f.uc < .65 THEN 'PHONE' WHEN f.uc < .90 THEN 'WHATSAPP'
              WHEN f.uc < .95 THEN 'VISIT' ELSE 'OTHER' END AS channel,
         CASE WHEN f.uo < .30 THEN 'NO_RESPONSE' WHEN f.uo < .60 THEN 'CUSTOMER_CONSIDERING' WHEN f.uo < .75 THEN 'QUESTIONS'
              ELSE 'COUNTER_OFFER' END AS outcome,
         f.sent_at + 1 + floor(f.ud * (f.end_d - f.sent_at))::int AS d
  FROM f
)
SELECT f2.qi, f2.qid, f2.owner_id, f2.k, md5('fu-' || f2.qi || '-' || f2.k)::uuid AS id, f2.d, f2.channel, f2.outcome,
       CASE WHEN f2.un < .5 THEN NULL
            WHEN f2.outcome = 'COUNTER_OFFER' THEN U&'M\00FC\015Fteri daha d\00FC\015F\00FCk fiyat istiyor'
            ELSE (ARRAY[U&'E-posta ile hat\0131rlatma g\00F6nderildi',U&'M\00FC\015Fteri teslim s\00FCresinin g\00FCncellenmesini istedi',U&'M\00FC\015Fterinin onay\0131 bekleniyor',
                        U&'Fiyat telefonda g\00F6r\00FC\015F\00FCld\00FC',U&'M\00FC\015Fteri gelecek hafta karar verecek',U&'\00D6deme ko\015Fullar\0131 soruldu',
                        U&'Test sertifikas\0131 (EN 10204 3.1) g\00F6nderildi'])[1 + floor(f2.un * 14)::int % 7] END AS note,
       (f2.outcome = 'COUNTER_OFFER' AND f2.um < 0.5) AS has_target,
       pg_temp.ts(f2.d, 8 * 60, 360) AS created_at
FROM f2;
CREATE INDEX ON fu (qi);

-- ---- Customers + contacts -------------------------------------------------------------------------------------
CREATE TEMP TABLE mcd AS
SELECT mc.i,
       pg_temp.ts(
         CASE WHEN q.m IS NOT NULL THEN greatest(DATE '2022-01-01', q.m - 1 - floor(mc.r_crt * 14)::int)
              ELSE (:'today'::date - 1) - floor(((:'today'::date - 1) - DATE '2022-01-01') * power(mc.r_crt, 1.3))::int END,
         4 * 60, 60) AS created_at
FROM mc LEFT JOIN (SELECT ci, min(inq) AS m FROM mq GROUP BY ci) q ON q.ci = mc.i;

INSERT INTO customer (id, name, normalized_name, country_code, contact_name, contact_email, contact_phone, owner_id,
                      created_at, updated_at, updated_by, version, segment, group_name, source, source_detail)
SELECT mc.id, mc.name, mc.norm, mc.code, mc.c1_first || ' ' || mc.c1_last,
       lower(mc.c1_first || '.' || mc.c1_last) || '@' || regexp_replace(lower(mc.base2), '[^a-z0-9]', '', 'g') || '.example',
       mc.dial || ' ' || (100 + floor(random() * 900))::int || ' ' || (1000000 + floor(random() * 9000000))::int,
       mc.owner_id, d.created_at,
       least(d.created_at + (random() * random() * 400) * interval '1 day', now() - interval '1 day'),
       NULL, 0, mc.segment, mc.group_name, mc.source, NULL
FROM mc JOIN mcd d ON d.i = mc.i;

INSERT INTO customer_contact (id, customer_id, name, role, email, phone, whatsapp, language, is_primary, created_at,
                              updated_at, version)
SELECT md5('cc-' || s.i || '-' || s.k)::uuid, s.id, s.fname || ' ' || s.lname,
       CASE WHEN s.k = 1 THEN CASE WHEN s.u < .75 THEN 'PURCHASING' ELSE 'OWNER' END
            ELSE CASE WHEN s.u < .35 THEN 'FINANCE' WHEN s.u < .7 THEN 'LOGISTICS' WHEN s.u < .85 THEN 'OWNER' ELSE 'OTHER' END END,
       lower(s.fname || '.' || s.lname) || '@' || s.slug || '.example',
       s.dial || ' ' || (100 + floor(random() * 900))::int || ' ' || (1000000 + floor(random() * 9000000))::int,
       random() < 0.4, s.lang, s.k = 1, s.created_at, s.created_at, 0
FROM (
  SELECT mc.i, mc.id, k, mc.dial, mc.lang, d.created_at, random() AS u,
         regexp_replace(lower(mc.base2), '[^a-z0-9]', '', 'g') AS slug,
         CASE WHEN k = 1 THEN mc.c1_first ELSE wl.fn[1 + floor(random() * cardinality(wl.fn))::int] END AS fname,
         CASE WHEN k = 1 THEN mc.c1_last ELSE wl.ln[1 + floor(random() * cardinality(wl.ln))::int] END AS lname
  FROM mc JOIN mcd d ON d.i = mc.i CROSS JOIN wl
  CROSS JOIN LATERAL generate_series(1, CASE WHEN mc.r6 < 0.5 THEN 2 ELSE 1 END) k
) s;

-- ---- Quotes ---------------------------------------------------------------------------------------------------
INSERT INTO quote (id, quote_no, revision_no, customer_id, owner_id, status, currency, incoterm, named_place,
                   freight_included, freight_valid_until, advance_percent, balance_method, payment_note,
                   lead_time_weeks_min, lead_time_weeks_max, sent_at, validity_days, valid_until, next_follow_up_date,
                   total_tons, tons_incomplete, container_estimate, quote_total, won_total_tons, won_tons_incomplete,
                   won_total, lost_reason, lost_note, competitor_origin, competitor_price, order_reference, note,
                   created_at, updated_at, version, won_at, missed_at, inquiry_received_at, source, source_detail,
                   not_quoted_reason, not_quoted_note, order_status, pi_no, pi_date, advance_received_at,
                   lc_received_at, confirmed_at, cancelled_at, cancel_reason, cancel_note, price_list_changed)
SELECT q.qid, q.quote_no, q.rev, q.cust_id, q.owner_id, q.row_status, q.currency, q.incoterm, q.named_place,
       q.freight_included,
       CASE WHEN q.freight_included AND q.sentlike AND q.u_fv < .5 THEN q.sent_at + 7 + floor(random() * 21)::int END,
       q.advance_percent, q.balance_method,
       CASE WHEN q.complete AND q.u_misc < .1 THEN U&'Proforma faturadan sonra 5 g\00FCn i\00E7inde T/T ile pe\015Fin \00F6deme' END,
       q.lead_min, q.lead_max, q.sent_at, q.validity_row, q.valid_until_row,
       CASE WHEN q.row_status IN ('SENT','NEGOTIATING')
            THEN least(q.valid_until_row, coalesce(lf.last_fu, q.sent_at) + 3 + floor(q.u_lt * 4)::int) END,
       a.total_tons, a.tons_incomplete, round(a.total_tons / 25.0, 1), a.quote_total,
       CASE WHEN q.row_status = 'WON' THEN a.won_total_tons END,
       CASE WHEN q.row_status = 'WON' THEN a.won_incomplete END,
       CASE WHEN q.row_status = 'WON' THEN a.won_total END,
       CASE WHEN q.is_final THEN q.lost_reason END, CASE WHEN q.is_final THEN q.lost_note END,
       CASE WHEN q.is_final THEN q.competitor_origin END, CASE WHEN q.is_final THEN q.competitor_price END,
       CASE WHEN q.is_final THEN q.order_reference END, NULL,
       q.created_at,
       greatest(q.created_at, ((CASE WHEN NOT q.sentlike THEN q.nq_date
                                     WHEN NOT q.is_final THEN q.sent_at + q.gap
                                     WHEN q.status = 'WON' THEN q.won_at
                                     WHEN q.status = 'LOST' THEN q.lost_at
                                     WHEN q.status = 'EXPIRED' THEN q.missed_at
                                     ELSE coalesce(lf.last_fu, q.sent_at) END) + time '18:00') AT TIME ZONE 'Europe/Istanbul'),
       CASE WHEN q.row_status = 'DRAFT' THEN 0 ELSE floor(random() * 4)::int END,
       CASE WHEN q.is_final THEN q.won_at END,
       CASE WHEN q.is_final AND q.status IN ('LOST','EXPIRED') THEN q.missed_at END,
       q.inq, q.source, q.source_detail,
       CASE WHEN q.is_final THEN q.nq_reason END, CASE WHEN q.is_final THEN q.nq_note END,
       CASE WHEN q.is_final THEN q.order_status END, CASE WHEN q.is_final THEN q.pi_no END,
       CASE WHEN q.is_final THEN q.pi_date END, CASE WHEN q.is_final THEN q.advance_received_at END,
       CASE WHEN q.is_final THEN q.lc_received_at END, CASE WHEN q.is_final THEN q.confirmed_at END,
       CASE WHEN q.is_final THEN q.cancelled_at END, CASE WHEN q.is_final THEN q.cancel_reason END,
       CASE WHEN q.is_final THEN q.cancel_note END, false
FROM mq q
JOIN mla a ON a.qi = q.qi
LEFT JOIN (SELECT qi, max(d) AS last_fu FROM fu GROUP BY qi) lf ON lf.qi = q.qi;

INSERT INTO quote_line (id, quote_id, line_no, product_category, coating, diameter_mm, zinc_gsm, aperture,
                        panel_or_roll_size, specification, unit, quantity, unit_price, unit_weight_kg, estimated_tons,
                        tons_unknown, line_total, won_quantity, won_tons, won_value, final_unit_price, price_per_ton,
                        won_price_per_ton, list_price_per_ton, floor_price_per_ton, discount_pct, below_floor,
                        list_check_skipped, floor_approval, melt_country)
SELECT md5('line-' || l.qi || '-' || l.line_no)::uuid, l.qid, l.line_no, l.cat, l.coating, l.dia, l.zinc_gsm, l.aperture,
       l.size_txt, l.spec_txt, l.unit, l.qty, l.unit_price, l.w_vis, l.est_tons, l.est_tons IS NULL, l.line_total,
       l.won_qty, l.won_tons, l.won_value, l.final_price, l.price_per_ton, l.won_ppt,
       CASE WHEN l.sentlike THEN l.chk_list END, CASE WHEN l.sentlike THEN l.chk_floor END,
       CASE WHEN l.sentlike THEN l.chk_disc END, l.sentlike AND l.chk_below,
       CASE WHEN l.sentlike THEN l.skipped END,
       CASE WHEN l.sentlike AND l.chk_below THEN 'APPROVED' END, l.melt_country
FROM ml l;

-- ---- Activities -----------------------------------------------------------------------------------------------
INSERT INTO quote_activity (id, quote_id, user_id, type, channel, outcome, from_status, to_status, note, created_at)
SELECT id, quote_id, user_id, type, channel, outcome, from_status, to_status, note, created_at
FROM (
  -- DRAFT -> SENT of the first revision
  SELECT md5('a1-' || qi)::uuid AS id, qid AS quote_id, owner_id AS user_id, 'STATUS_CHANGE' AS type, NULL::text AS channel,
         NULL::text AS outcome, 'DRAFT' AS from_status, 'SENT' AS to_status, NULL::text AS note,
         pg_temp.ts(sent_at, 8 * 60, 120) AS created_at
  FROM mq WHERE rev = 1 AND sentlike
  UNION ALL
  -- a new revision
  SELECT md5('a2-' || qi)::uuid, qid, owner_id, 'REVISION', NULL, NULL, NULL, NULL,
         'R' || (rev - 1) || ' teklifinin revizyonu: R' || rev, pg_temp.ts(sent_at, 10 * 60, 30)
  FROM mq WHERE rev > 1
  UNION ALL
  -- the previous revision is superseded
  SELECT md5('a3-' || qi)::uuid, qid, owner_id, 'STATUS_CHANGE', NULL, NULL, 'SENT', 'SUPERSEDED',
         'Revize edildi: R' || rev || ' yerine R' || (rev + 1) || U&' ge\00E7ti', pg_temp.ts(sent_at + gap, 10 * 60, 30)
  FROM mq WHERE NOT is_final
  UNION ALL
  SELECT md5('a3b-' || qi)::uuid, qid, owner_id, 'REVISION', NULL, NULL, NULL, NULL,
         'Yerine R' || (rev + 1) || U&' ge\00E7ti', pg_temp.ts(sent_at + gap, 10 * 60 + 30, 30)
  FROM mq WHERE NOT is_final
  UNION ALL
  -- SENT -> NEGOTIATING
  SELECT md5('a4-' || qi)::uuid, qid, owner_id, 'STATUS_CHANGE', NULL, NULL, 'SENT', 'NEGOTIATING', NULL,
         pg_temp.ts(neg_date, 11 * 60, 180)
  FROM mq WHERE is_final AND went_neg
  UNION ALL
  -- follow-ups
  SELECT id, qid, owner_id, 'FOLLOW_UP', channel, outcome, NULL, NULL, note, created_at FROM fu
  UNION ALL
  -- WON: accepted follow-up, then the status change
  SELECT md5('a6-' || qi)::uuid, qid, owner_id, 'FOLLOW_UP', CASE WHEN qi % 2 = 0 THEN 'EMAIL' ELSE 'PHONE' END, 'ACCEPTED',
         NULL, NULL, NULL, pg_temp.ts(won_at, 14 * 60, 90)
  FROM mq WHERE is_final AND status = 'WON'
  UNION ALL
  SELECT md5('a6b-' || qi)::uuid, qid, owner_id, 'STATUS_CHANGE', NULL, NULL,
         CASE WHEN went_neg THEN 'NEGOTIATING' ELSE 'SENT' END, 'WON', NULL, pg_temp.ts(won_at, 15 * 60 + 30, 150)
  FROM mq WHERE is_final AND status = 'WON'
  UNION ALL
  -- LOST directly: rejected follow-up, then the status change
  SELECT md5('a7-' || qi)::uuid, qid, owner_id, 'FOLLOW_UP', CASE WHEN qi % 2 = 0 THEN 'EMAIL' ELSE 'PHONE' END, 'REJECTED',
         NULL, NULL, lost_note, pg_temp.ts(missed_at, 14 * 60, 90)
  FROM mq WHERE is_final AND status = 'LOST' AND NOT via_exp
  UNION ALL
  SELECT md5('a7b-' || qi)::uuid, qid, owner_id, 'STATUS_CHANGE', NULL, NULL,
         CASE WHEN went_neg THEN 'NEGOTIATING' ELSE 'SENT' END, 'LOST', lost_note, pg_temp.ts(missed_at, 15 * 60 + 30, 150)
  FROM mq WHERE is_final AND status = 'LOST' AND NOT via_exp
  UNION ALL
  -- LOST after expiry: the nightly job expires it, later the rep closes it
  SELECT md5('a8-' || qi)::uuid, qid, NULL::uuid, 'STATUS_CHANGE', NULL, NULL, 'SENT', 'EXPIRED', U&'Ge\00E7erlilik s\00FCresi doldu',
         pg_temp.ts(missed_at, 3 * 60, 60)
  FROM mq WHERE is_final AND status = 'LOST' AND via_exp
  UNION ALL
  SELECT md5('a8b-' || qi)::uuid, qid, owner_id, 'STATUS_CHANGE', NULL, NULL, 'EXPIRED', 'LOST', lost_note,
         pg_temp.ts(lost_at, 14 * 60, 240)
  FROM mq WHERE is_final AND status = 'LOST' AND via_exp
  UNION ALL
  -- EXPIRED by the nightly job
  SELECT md5('a9-' || qi)::uuid, qid, NULL::uuid, 'STATUS_CHANGE', NULL, NULL,
         CASE WHEN went_neg THEN 'NEGOTIATING' ELSE 'SENT' END, 'EXPIRED', U&'Ge\00E7erlilik s\00FCresi doldu', pg_temp.ts(missed_at, 3 * 60, 60)
  FROM mq WHERE is_final AND status = 'EXPIRED'
  UNION ALL
  -- NOT_QUOTED
  SELECT md5('a10-' || qi)::uuid, qid, owner_id, 'STATUS_CHANGE', NULL, NULL, 'DRAFT', 'NOT_QUOTED',
         nq_reason || coalesce(': ' || nq_note, ''), pg_temp.ts(nq_date, 11 * 60, 180)
  FROM mq WHERE status = 'NOT_QUOTED'
) e
ORDER BY created_at, id;

-- Customer target prices on counter-offer follow-ups
INSERT INTO quote_activity_line_price (id, activity_id, quote_line_id, target_price)
SELECT md5('lp-' || fu.id || '-' || l.line_no)::uuid, fu.id, md5('line-' || l.qi || '-' || l.line_no)::uuid,
       round(l.unit_price * (0.90 + 0.08 * random())::numeric, 2)
FROM fu JOIN ml l ON l.qi = fu.qi
WHERE fu.has_target;

-- ---- Price approvals (every quote that has a below-floor line) ---------------------------------------------------
INSERT INTO price_approval (id, quote_id, requested_by, status, reason, competitor_info, decided_by, decided_at,
                            decision_note, created_at, updated_at, version)
SELECT md5('pa-' || q.qi)::uuid, q.qid, q.owner_id, s.status,
       (ARRAY[U&'M\00FC\015Fterinin \00C7in men\015Feli daha d\00FC\015F\00FCk fiyatl\0131 rakip teklifi var',U&'B\00FCy\00FCk hacimli sipari\015F, m\00FC\015Fteri daha iyi fiyat istiyor',
              U&'Uzun s\00FCreli i\015F ili\015Fkisi olan stratejik m\00FC\015Fteri',U&'Fuarda fiyat taahh\00FCd\00FC verildi',
              U&'Proje ihalesi, k\00E2r marj\0131 dar'])[1 + (q.qi % 5)],
       CASE WHEN q.qi % 2 = 0 THEN U&'\00C7inli \00FCretici yakla\015F\0131k y\00FCzde 8 daha d\00FC\015F\00FCk fiyat veriyor, CIF' END,
       CASE WHEN s.status <> 'PENDING' THEN (SELECT id FROM mm WHERE rn = 1 + (q.qi % 4)) END,
       CASE WHEN s.status <> 'PENDING' THEN q.created_at + interval '5 minutes' + (q.qi % 25) * interval '1 minute' END,
       CASE s.status WHEN 'APPROVED' THEN U&'\0130stenen fiyata kadar onayland\0131'
                     WHEN 'REJECTED' THEN U&'Bu m\00FC\015Fteri i\00E7in taban fiyat korunmal\0131' END,
       q.created_at + interval '5 minutes',
       CASE WHEN s.status <> 'PENDING' THEN q.created_at + interval '5 minutes' + (q.qi % 25) * interval '1 minute'
            ELSE q.created_at + interval '5 minutes' END,
       CASE WHEN s.status = 'PENDING' THEN 0 ELSE 1 END
FROM mq q
JOIN mla a ON a.qi = q.qi AND a.any_below
CROSS JOIN LATERAL (SELECT CASE WHEN q.sentlike THEN 'APPROVED'
                                WHEN q.status = 'DRAFT' AND q.a <= 30 THEN 'PENDING'
                                ELSE 'REJECTED' END AS status) s;

INSERT INTO price_approval_line (id, approval_id, line_no, price_per_ton, list_price_per_ton, floor_price_per_ton, discount_pct)
SELECT md5('pal-' || l.qi || '-' || l.line_no)::uuid, md5('pa-' || l.qi)::uuid, l.line_no, l.price_per_ton, l.chk_list,
       l.chk_floor, l.chk_disc
FROM ml l WHERE l.chk_below;

-- ---- Leads ----------------------------------------------------------------------------------------------------
INSERT INTO lead (id, company_name, country_code, contact_name, contact_email, contact_phone, product_interest, source,
                  source_detail, note, owner_id, next_follow_up_date, status, converted_customer_id, converted_at,
                  discard_reason, created_at, updated_at, version)
WITH g AS (
  SELECT n, (:'today'::date - 1) - floor(((:'today'::date - 1) - DATE '2022-01-03') * power(random(), 1.4))::int AS c,
         random() u1, random() u2, random() u3, random() u4, random() u5, random() u6, random() u7, random() u8, random() u9
  FROM generate_series(1, 30000) n
), s AS (
  SELECT g.*, :'today'::date - g.c AS age,
         CASE WHEN :'today'::date - g.c <= 90 THEN CASE WHEN g.u1 < .6 THEN 'OPEN' WHEN g.u1 < .8 THEN 'CONVERTED' ELSE 'DISCARDED' END
              ELSE CASE WHEN g.u1 < .08 THEN 'OPEN' WHEN g.u1 < .38 THEN 'CONVERTED' ELSE 'DISCARDED' END END AS status,
         cc.code, cc.dial,
         (CASE WHEN g.u3 < .5 THEN wl.pre[1 + floor(g.u4 * cardinality(wl.pre))::int]
               ELSE wl.sur[1 + floor(g.u4 * cardinality(wl.sur))::int] END
          || ' ' || wl.noun[1 + floor(g.u5 * cardinality(wl.noun))::int]) AS base,
         wl.fn[1 + floor(g.u6 * cardinality(wl.fn))::int] AS fname, wl.ln[1 + floor(g.u7 * cardinality(wl.ln))::int] AS lname
  FROM g CROSS JOIN wl
  CROSS JOIN LATERAL (SELECT * FROM cw WHERE cum >= g.u2 * (SELECT max(cum) FROM cw) ORDER BY cum LIMIT 1) cc
)
SELECT md5('lead-' || s.n)::uuid, s.base || ' ' || (ARRAY['Ltd','GmbH','LLC','S.r.l.','Trading'])[1 + floor(s.u8 * 5)::int],
       s.code, s.fname || ' ' || s.lname,
       lower(s.fname || '.' || s.lname) || '@' || regexp_replace(lower(s.base), '[^a-z0-9]', '', 'g') || '.example',
       s.dial || ' ' || (100 + floor(random() * 900))::int || ' ' || (1000000 + floor(random() * 9000000))::int,
       (ARRAY['Galvanizli tel 1,2-2,5 mm',U&'Kaynakl\0131 has\0131r paneller 3-5 mm',U&'PVC kapl\0131 \00E7it rulolar',U&'Siyah tavl\0131 tel bobinleri',
              U&'Ba\011Flama teli',U&'\0130n\015Faat i\00E7in kaynakl\0131 has\0131r'])[1 + floor(s.u9 * 6)::int],
       pg_temp.pick_source(s.u9), NULL, NULL,
       mr.id,
       CASE WHEN s.status = 'OPEN' THEN :'today'::date + floor(s.u8 * 30)::int - 10 END,
       s.status,
       CASE WHEN s.status = 'CONVERTED' THEN cu.id END,
       CASE WHEN s.status = 'CONVERTED' THEN s.c + floor(s.u8 * least(60, s.age))::int END,
       CASE WHEN s.status = 'DISCARDED'
            THEN (ARRAY[U&'\0130lgilenmiyor',U&'\00DCr\00FCn gam\0131m\0131zda yok',U&'Fiyat \00E7ok y\00FCksek',U&'3 denemeye ra\011Fmen yan\0131t al\0131namad\0131',
                        U&'Mevcut bir m\00FC\015Fterinin m\00FCkerrer kayd\0131',U&'Yaln\0131zca k\00FC\00E7\00FCk miktar'])[1 + floor(s.u7 * 6)::int] END,
       pg_temp.ts(s.c, 9 * 60, 120),
       pg_temp.ts(CASE WHEN s.status = 'CONVERTED' THEN s.c + floor(s.u8 * least(60, s.age))::int
                       ELSE s.c + floor(s.u5 * least(30, s.age))::int END, 12 * 60, 60),
       0
FROM s
JOIN mr ON mr.rn = 1 + floor((SELECT count(*) FROM mr) * power(s.u3, 1.2))::int
JOIN mc cu ON cu.i = 1 + floor(:ncust * s.u4)::int;

-- ---- Sales targets: every rep, every month (month = 1st) --------------------------------------------------------
INSERT INTO sales_target (id, rep_id, month, tons, value_usd, value_eur, value_try, created_at, updated_at, version)
SELECT md5('target-' || r.rn || '-' || m)::uuid, r.id, m::date,
       t.tons, round(t.tons * 1050, 2), CASE WHEN r.rn % 3 = 0 THEN round(t.tons * 970, 2) END, NULL,
       (m - interval '10 days') AT TIME ZONE 'Europe/Istanbul', (m - interval '10 days') AT TIME ZONE 'Europe/Istanbul', 0
FROM mr r
CROSS JOIN generate_series(TIMESTAMP '2022-01-01', date_trunc('month', :'today'::date)::timestamp, interval '1 month') m
CROSS JOIN LATERAL (SELECT round((120 + ((r.rn * 37) % 160)
                     + 30 * sin((extract(year FROM m) * 12 + extract(month FROM m))::float8 / 2.0))::numeric, 0) AS tons) t;

-- ---- Quote number counter: highest number per year, so new quotes do not collide --------------------------------
INSERT INTO quote_number_counter (quote_year, last_value)
SELECT qyear, max(qn) FROM mq GROUP BY qyear;

COMMIT;

-- ---- Statistics and summary -------------------------------------------------------------------------------------
ANALYZE;

SELECT 'app_user' AS tbl, count(*) FROM app_user
UNION ALL SELECT 'customer', count(*) FROM customer
UNION ALL SELECT 'customer_contact', count(*) FROM customer_contact
UNION ALL SELECT 'quote', count(*) FROM quote
UNION ALL SELECT 'quote_line', count(*) FROM quote_line
UNION ALL SELECT 'quote_activity', count(*) FROM quote_activity
UNION ALL SELECT 'quote_activity_line_price', count(*) FROM quote_activity_line_price
UNION ALL SELECT 'price_approval', count(*) FROM price_approval
UNION ALL SELECT 'price_approval_line', count(*) FROM price_approval_line
UNION ALL SELECT 'lead', count(*) FROM lead
UNION ALL SELECT 'sales_target', count(*) FROM sales_target
UNION ALL SELECT 'quote_number_counter', count(*) FROM quote_number_counter;

SELECT status, count(*), round(100.0 * count(*) / sum(count(*)) OVER (), 1) AS pct FROM quote GROUP BY status ORDER BY 2 DESC;

SELECT pg_stat_statements_reset();
