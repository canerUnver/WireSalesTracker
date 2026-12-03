-- =====================================================================================================================
-- Sales backend: plant-sized DEMO DATA for the LOCAL DEV database. Never run this against anything else.
--
--   !!! THIS SCRIPT WIPES ALL BUSINESS DATA (customers, quotes, leads, approvals, targets, tokens, ALL users) !!!
--
-- Run it with load-demo-data.ps1 (see README.md). It refuses to run unless the database is named 'sales' and the psql
-- variable confirm_wipe=yes is passed. mock_data.sql stays the high-volume load-test dataset; this one is small and
-- believable, meant for showing the app and judging screens, and reloads in seconds.
--
-- Shared dev password of every user: MockPass!2026
--
-- Team: 1 manager, 6 export reps, 1 domestic rep (profiles in README.md):
--   rep1 Ayse Yilmaz   strong closer, repeat customers in Italy / Netherlands / Belgium / Germany
--   rep2 Mehmet Ozturk average, Germany / Poland / Central Europe
--   rep3 Cem Aydin     slow follow-up: many quotes expire without a call, most overdue follow-ups (France / Spain / Portugal)
--   rep4 Elif Sahin    average, UK + Balkans
--   rep5 Burak Celik   loses on price to Chinese offers: South America, Africa, MENA (no EU trade measures there)
--   rep6 Zeynep Dogan  average, mixed EU
--   rep7 Murat Koc     domestic rep (Turkiye, quotes in TRY)
--
-- Volume (about): 450 customers (~150 quoted in the last 12 months, ~75 with won orders), ~2,750 deals = ~3,000 quotes,
-- 18 months of history up to yesterday (Istanbul), ~4,500 t quoted and ~1,500 t won a month, ~25 pending price
-- approvals, 100 leads. All dates are relative to the load day. Deterministic shape via setseed(); only dates move.
-- Flyway-seeded tables (setting, price_base, price_extra, country_rule, trade_measure, flyway_schema_history) are not
-- touched. The whole load runs in ONE transaction: if anything fails nothing is changed.
-- The file must stay pure ASCII: Turkish letters are U&'...' escapes.
-- =====================================================================================================================

\set ON_ERROR_STOP on
\set mock_password 'MockPass!2026'
\set ndeals 2750
\timing on

-- ---- Safety guard ---------------------------------------------------------------------------------------------
\if :{?confirm_wipe}
\else
  \set confirm_wipe no
\endif
SELECT (current_database() = 'sales' AND :'confirm_wipe' = 'yes') AS safe \gset
\if :safe
\else
  SELECT 'ABORT: demo_data.sql only runs on database "sales" with -v confirm_wipe=yes (it wipes all business data).' AS message;
  \echo ABORT: refusing to run (database must be sales and confirm_wipe=yes).
  DO $$ BEGIN RAISE EXCEPTION 'demo_data.sql aborted by the safety guard'; END $$;
  \quit
\endif

-- Business "today" in Istanbul, the date the backend uses; history starts 18 months before the 1st of this month.
SELECT (now() AT TIME ZONE 'Europe/Istanbul')::date AS today \gset
SELECT (date_trunc('month', :'today'::date) - interval '18 months')::date AS hstart \gset

CREATE EXTENSION IF NOT EXISTS pgcrypto;

SELECT setseed(0.42);

BEGIN;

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
-- Random Istanbul timestamp on date d, between start_min and start_min + span_min minutes after midnight.
CREATE FUNCTION pg_temp.ts(d date, start_min int, span_min int) RETURNS timestamptz LANGUAGE sql VOLATILE AS $$
  SELECT (d + (start_min + floor(random() * span_min))::int * interval '1 minute') AT TIME ZONE 'Europe/Istanbul' $$;
-- List price in EUR per ton inside the plant's price bands (late 2026); p in 0..1 is the position inside the band.
CREATE FUNCTION pg_temp.band(cat text, coating text, dia numeric, zinc int, drift numeric) RETURNS numeric
LANGUAGE sql IMMUTABLE AS $$
  SELECT lo + (hi - lo) * greatest(0, least(1, p))
  FROM (
    SELECT b.lo, b.hi,
      CASE cat
        WHEN 'GALVANIZED_WIRE' THEN .65 * coalesce((zinc - 30) / 210.0, .5) + .25 * ((4.0 - dia) / 3.1) + .10 * drift
        WHEN 'BLACK_ANNEALED_WIRE' THEN .7 * ((3.0 - dia) / 2.0) + .3 * drift
        WHEN 'WELDED_MESH_PANEL' THEN CASE coating WHEN 'PVC' THEN .6 * ((dia - 3) / 5.0) + .4 * drift
                                      ELSE .5 * ((dia - 3) / 5.0) + .3 * coalesce((zinc - 30) / 210.0, .5) + .2 * drift END
        WHEN 'WELDED_FENCE_ROLL' THEN CASE coating WHEN 'PVC' THEN .6 * (dia - 2) + .4 * drift
                                      ELSE .5 * (dia - 2) + .3 * coalesce((zinc - 30) / 210.0, .5) + .2 * drift END
        ELSE drift END AS p
    FROM (SELECT CASE cat WHEN 'GALVANIZED_WIRE' THEN 850 WHEN 'BLACK_ANNEALED_WIRE' THEN 700
                          WHEN 'WELDED_MESH_PANEL' THEN CASE coating WHEN 'PVC' THEN 1350 WHEN 'GALVANIZED' THEN 950 ELSE 950 END
                          WHEN 'WELDED_FENCE_ROLL' THEN CASE coating WHEN 'PVC' THEN 1350 ELSE 1050 END ELSE 900 END AS lo,
                 CASE cat WHEN 'GALVANIZED_WIRE' THEN 1100 WHEN 'BLACK_ANNEALED_WIRE' THEN 850
                          WHEN 'WELDED_MESH_PANEL' THEN CASE coating WHEN 'PVC' THEN 1750 WHEN 'GALVANIZED' THEN 1250 ELSE 1100 END
                          WHEN 'WELDED_FENCE_ROLL' THEN CASE coating WHEN 'PVC' THEN 1750 ELSE 1350 END ELSE 1000 END AS hi) b
  ) x $$;

-- ---- Wipe business data (Flyway-seeded reference tables stay) -------------------------------------------------------
TRUNCATE quote_activity_line_price, quote_activity, price_approval_line, price_approval, quote_line, quote,
         lead, customer_contact, customer, sales_target, refresh_token, quote_number_counter, app_user
         RESTART IDENTITY CASCADE;

-- ---- Word lists per naming group (market style) ----------------------------------------------------------------
CREATE TEMP TABLE lw (ng text, pre text[], sur text[], noun text[], fn text[], ln text[]);
INSERT INTO lw VALUES
 ('it', ARRAY['Nuova','Adriatica','Padana','Ligure','Veneta','Lombarda','Toscana','Italmetal'],
        ARRAY['Rossi','Ferrari','Russo','Bianchi','Romano','Conti','Greco','Marino','Costa'],
        ARRAY['Trafilati','Metalli','Reti Metalliche','Ferramenta','Recinzioni','Acciai','Edilizia'],
        ARRAY['Luca','Marco','Giulia','Paolo','Chiara','Matteo','Francesca','Davide'],
        ARRAY['Rossi','Ferrari','Esposito','Bruno','Gallo','Ricci','Moretti','Barbieri']),
 ('de', ARRAY['Nord','Rhein','Bayern','Hansa','Alpen','Ruhr','Elbe','Sued'],
        ARRAY['Mueller','Schmidt','Fischer','Weber','Wagner','Becker','Hoffmann','Koch','Richter'],
        ARRAY['Drahtwerke','Metallhandel','Zaunbau','Stahlhandel','Baustoffe','Eisenwaren','Industriebedarf'],
        ARRAY['Anna','Peter','Thomas','Stefan','Katrin','Jan','Sabine','Michael'],
        ARRAY['Schneider','Bauer','Schulz','Klein','Wolf','Neumann','Schwarz','Krueger']),
 ('nl', ARRAY['Noord','Delta','Maas','Hollandse','Zeeuwse','Rijn','Euro','Brabant'],
        ARRAY['Jansen','De Vries','Bakker','Visser','Smit','Meijer','De Jong','Mulder'],
        ARRAY['Draadhandel','Staalhandel','Hekwerk','Bouwmaterialen','Metaalhandel','Gaaswerken'],
        ARRAY['Jan','Pieter','Sanne','Daan','Femke','Bram','Eva','Joost'],
        ARRAY['Van Dijk','De Boer','Bos','Vos','Peters','Hendriks','Dekker','Kuipers']),
 ('fr', ARRAY['Nouvelle','Atlantique','Provence','Rhone','Normande','Aquitaine','Euro','Loire'],
        ARRAY['Dubois','Martin','Moreau','Leroy','Roux','Fontaine','Girard','Lambert'],
        ARRAY['Grillages','Clotures','Metaux','Treillis','Quincaillerie','Materiaux','Fils et Cables'],
        ARRAY['Pierre','Claire','Julien','Camille','Nicolas','Sophie','Antoine','Marie'],
        ARRAY['Bernard','Petit','Durand','Lefebvre','Mercier','Blanc','Guerin','Faure']),
 ('es', ARRAY['Iberica','Mediterranea','Andina','Pacifico','Atlantico','Nueva','Costa','Austral'],
        ARRAY['Garcia','Lopez','Fernandez','Sanchez','Ramirez','Torres','Navarro','Silva'],
        ARRAY['Alambres','Mallas','Cercados','Metales','Aceros','Suministros','Ferreteria'],
        ARRAY['Carlos','Lucia','Javier','Elena','Pablo','Marta','Diego','Sofia'],
        ARRAY['Martinez','Gomez','Diaz','Moreno','Alvarez','Romero','Castro','Ortega']),
 ('pl', ARRAY['Polska','Baltyk','Mazowsze','Silesia','Euro','Pomorska','Wielkopolska','Tatra'],
        ARRAY['Kowalski','Nowak','Wisniewski','Wojcik','Kaminski','Lewandowski','Zielinski','Szymanski'],
        ARRAY['Druty','Siatki','Ogrodzenia','Hurtownia Stali','Metal','Budmat'],
        ARRAY['Piotr','Katarzyna','Tomasz','Agnieszka','Marek','Anna','Jakub','Ewa'],
        ARRAY['Wozniak','Kozlowski','Jankowski','Mazur','Krawczyk','Piotrowski','Grabowski','Pawlak']),
 ('en', ARRAY['Atlantic','Premier','Northern','Coastal','Summit','Pioneer','Crown','Meridian'],
        ARRAY['Smith','Taylor','Murphy','Brown','Wilson','Clark','Cohen','Levi'],
        ARRAY['Wire Products','Fencing Supplies','Steel Stockholders','Builders Merchants','Mesh Direct','Metal Supplies'],
        ARRAY['John','Emily','David','Sarah','Daniel','Grace','Samuel','Ruth'],
        ARRAY['Johnson','Anderson','Walker','Hall','Young','Adams','Katz','Mensah']),
 ('ar', ARRAY['Gulf','Levant','Nile','Al Noor','Al Safa','Tigris','Atlas','Red Sea'],
        ARRAY['Al Farsi','Al Mansour','Khalil','Hassan','Mansour','Haddad','Benali','Cherif'],
        ARRAY['Building Materials Trading','Steel Trading','Iron and Metal Trading','Fencing Supplies','Wire Products'],
        ARRAY['Ahmed','Omar','Fatima','Yusuf','Layla','Karim','Samir','Nadia'],
        ARRAY['Rahman','Aziz','Farouk','Idris','Slimani','Bouzid','Saleh','Nasser']),
 ('bal', ARRAY['Balkan','Danube','Adriatic','Euro','Dunav','Morava','Sava','Pirin'],
        ARRAY['Petrovic','Horvat','Kovac','Novak','Dimitrov','Georgiev','Papadopoulos','Ionescu'],
        ARRAY['Metal','Komerc','Trade','Zica','Gradnja','Steel','Ograde'],
        ARRAY['Marko','Ivana','Nikola','Elena','Stefan','Maria','Dimitar','Ioana'],
        ARRAY['Jovanovic','Markovic','Popescu','Stoica','Ivanov','Stoyanov','Pappas','Kovacevic']),
 ('tr', ARRAY['Anadolu','Marmara','Ege','Akdeniz',U&'Karadeniz',U&'Trakya',U&'\0130stanbul',U&'Yeni \00C7ag'],
        ARRAY[U&'Y\0131ld\0131z',U&'\00C7elik',U&'\00D6zkan',U&'Ayd\0131n',U&'\015Eahin',U&'Do\011Fan',U&'Ko\00E7',U&'Kaya'],
        ARRAY[U&'Tel Sanayi',U&'\00C7it Sistemleri',U&'Has\0131r',U&'\0130n\015Faat Malzemeleri',U&'Demir \00C7elik',U&'Metal Tic.'],
        ARRAY['Ahmet',U&'Ay\015Fe','Mustafa','Fatma',U&'\0130brahim','Elif','Hasan','Zeynep'],
        ARRAY[U&'\00D6zdemir',U&'Arslan',U&'Kurt',U&'\00C7etin',U&'Polat',U&'Erdo\011Fan',U&'\015Eim\015Fek',U&'Aksoy']);

-- Markets: code, dial code, EUR share of the quotes, destination port, legal-form suffixes, language, naming group,
-- region (drives Incoterm and payment habits).
CREATE TEMP TABLE cw AS
SELECT * FROM (VALUES
 ('IT','+39',0.85,'Cenova',ARRAY['S.r.l.','S.p.A.'],'it','it','EU'),
 ('NL','+31',0.85,'Rotterdam',ARRAY['B.V.'],'nl','nl','EU'),
 ('BE','+32',0.85,'Anvers',ARRAY['NV','BVBA'],'nl','nl','EU'),
 ('DE','+49',0.85,'Hamburg',ARRAY['GmbH','GmbH & Co. KG'],'de','de','EU'),
 ('AT','+43',0.85,'Koper',ARRAY['GmbH'],'de','de','EU'),
 ('PL','+48',0.80,'Gdansk',ARRAY['Sp. z o.o.'],'pl','pl','EU'),
 ('CZ','+420',0.80,'Hamburg',ARRAY['s.r.o.'],'cs','pl','EU'),
 ('HU','+36',0.80,'Koper',ARRAY['Kft'],'hu','pl','EU'),
 ('FR','+33',0.85,'Marsilya',ARRAY['SARL','SAS'],'fr','fr','EU'),
 ('ES','+34',0.85,'Valencia',ARRAY['S.L.','S.A.'],'es','es','EU'),
 ('PT','+351',0.85,'Leixoes',ARRAY['Lda','S.A.'],'pt','es','EU'),
 ('GB','+44',0.50,'Felixstowe',ARRAY['Ltd','Limited'],'en','en','UK'),
 ('RS','+381',0.70,'Belgrad',ARRAY['d.o.o.'],'sr','bal','BAL'),
 ('HR','+385',0.80,'Rijeka',ARRAY['d.o.o.'],'hr','bal','BAL'),
 ('BA','+387',0.80,'Ploce',ARRAY['d.o.o.'],'bs','bal','BAL'),
 ('BG','+359',0.80,'Varna',ARRAY['EOOD','Ltd'],'bg','bal','BAL'),
 ('GR','+30',0.80,'Pire',ARRAY['S.A.','Ltd'],'el','bal','BAL'),
 ('RO','+40',0.80,U&'K\00F6stence',ARRAY['S.R.L.'],'ro','bal','BAL'),
 ('BR','+55',0.05,'Santos',ARRAY['Ltda'],'pt','es','SA'),
 ('CL','+56',0.05,'San Antonio',ARRAY['SpA','Ltda'],'es','es','SA'),
 ('CO','+57',0.05,'Cartagena',ARRAY['S.A.S.'],'es','es','SA'),
 ('PE','+51',0.05,'Callao',ARRAY['S.A.C.'],'es','es','SA'),
 ('AR','+54',0.05,'Buenos Aires',ARRAY['S.A.'],'es','es','SA'),
 ('SA','+966',0.05,'Cidde',ARRAY['Trading Co. Ltd','LLC'],'ar','ar','MENA'),
 ('AE','+971',0.05,'Jebel Ali',ARRAY['LLC','FZE'],'ar','ar','MENA'),
 ('IQ','+964',0.03,'Umm Qasr',ARRAY['Co. Ltd','Trading LLC'],'ar','ar','MENA'),
 ('JO','+962',0.05,'Akabe',ARRAY['Co. Ltd','LLC'],'ar','ar','MENA'),
 ('IL','+972',0.20,'Hayfa',ARRAY['Ltd'],'he','en','MENA'),
 ('EG','+20',0.10,U&'\0130skenderiye',ARRAY['S.A.E.','Co. Ltd'],'ar','ar','MENA'),
 ('MA','+212',0.20,'Kazablanka',ARRAY['SARL','S.A.'],'fr','ar','MENA'),
 ('NG','+234',0.05,'Lagos',ARRAY['Ltd'],'en','en','AF'),
 ('GH','+233',0.05,'Tema',ARRAY['Ltd'],'en','en','AF'),
 ('KE','+254',0.05,'Mombasa',ARRAY['Ltd'],'en','en','AF'),
 ('DZ','+213',0.10,'Cezayir',ARRAY['SARL','EURL'],'fr','ar','AF'),
 ('TR','+90',0.00,U&'\0130stanbul',ARRAY[U&'A.\015E.',U&'Ltd. \015Eti.'],'tr','tr','TR')
) AS t(code, dial, eur_pct, port, sfx, lang, ng, reg);

-- Rep profiles: deal weight (about the share of the team's tons), closed-quote mix (won / lost / expired), share of the
-- rep's deals that go to repeat ("buyer") customers, number of buyer / active / all customers, slow follow-up flag.
CREATE TEMP TABLE rp (rn int, w numeric, pw numeric, pl numeric, pe numeric, bshare numeric, nb int, na int, nt int,
                      slow boolean, price_loser boolean);
INSERT INTO rp VALUES
 (1, 14, .42, .29, .29, .85, 16, 26, 66, false, false),
 (2, 13, .30, .35, .35, .70, 10, 21, 62, false, false),
 (3, 12, .22, .25, .53, .60,  9, 20, 58, true,  false),
 (4, 12, .31, .35, .34, .70, 10, 20, 52, false, false),
 (5, 20, .22, .48, .30, .55, 12, 24, 92, false, true),
 (6, 16, .31, .35, .34, .70, 10, 21, 62, false, false),
 (7, 13, .32, .33, .35, .75, 10, 20, 58, false, false);
CREATE TEMP TABLE rpc AS SELECT rn, sum(w) OVER (ORDER BY rn) AS cum, sum(w) OVER () AS tot FROM rp;

-- Markets per rep (weights).
CREATE TEMP TABLE rm AS
SELECT row_number() OVER () AS ord, t.* FROM (VALUES
 (1,'IT',45),(1,'NL',30),(1,'BE',10),(1,'DE',15),
 (2,'DE',45),(2,'PL',30),(2,'CZ',10),(2,'HU',5),(2,'AT',10),
 (3,'FR',45),(3,'ES',35),(3,'PT',20),
 (4,'GB',35),(4,'RS',20),(4,'HR',10),(4,'BA',10),(4,'BG',8),(4,'GR',9),(4,'RO',8),
 (5,'BR',12),(5,'CL',7),(5,'CO',5),(5,'PE',3),(5,'AR',3),(5,'SA',13),(5,'AE',11),(5,'IQ',7),(5,'JO',4),(5,'IL',8),
 (5,'EG',4),(5,'MA',3),(5,'NG',7),(5,'GH',5),(5,'KE',4),(5,'DZ',4),
 (6,'DE',20),(6,'FR',20),(6,'ES',20),(6,'IT',20),(6,'PL',10),(6,'NL',10),
 (7,'TR',100)
) AS t(rn, code, w);
CREATE TEMP TABLE rmc AS
SELECT rn, code, w, sum(w) OVER (PARTITION BY rn ORDER BY ord) AS cum, sum(w) OVER (PARTITION BY rn) AS tot FROM rm;
-- All markets together (for leads), weighted by the rep's share.
CREATE TEMP TABLE cwt AS
SELECT code, sum(wt) OVER (ORDER BY code) AS cum, sum(wt) OVER () AS tot
FROM (SELECT rm.code, sum(rm.w * rp.w / rt.tw) AS wt
      FROM rm JOIN rp ON rp.rn = rm.rn JOIN (SELECT rn, sum(w) AS tw FROM rm GROUP BY rn) rt ON rt.rn = rm.rn
      GROUP BY rm.code) x;

-- ---- Users ----------------------------------------------------------------------------------------------------
CREATE TEMP TABLE mock_pw AS SELECT crypt(:'mock_password', gen_salt('bf', 10)) AS h;

CREATE TEMP TABLE mu AS
SELECT md5('mock-user-' || email)::uuid AS id, email, full_name, role, rep_no
FROM (
  SELECT 'manager@example.test' AS email, U&'Hakan Y\0131ld\0131z' AS full_name, 'MANAGER' AS role, NULL::int AS rep_no
  UNION ALL SELECT 'rep1@example.test', U&'Ay\015Fe Y\0131lmaz', 'REP', 1
  UNION ALL SELECT 'rep2@example.test', U&'Mehmet \00D6zt\00FCrk', 'REP', 2
  UNION ALL SELECT 'rep03@mock.example.test', U&'Cem Ayd\0131n', 'REP', 3
  UNION ALL SELECT 'rep04@mock.example.test', U&'Elif \015Eahin', 'REP', 4
  UNION ALL SELECT 'rep05@mock.example.test', U&'Burak \00C7elik', 'REP', 5
  UNION ALL SELECT 'rep06@mock.example.test', U&'Zeynep Do\011Fan', 'REP', 6
  UNION ALL SELECT 'rep07@mock.example.test', U&'Murat Ko\00E7', 'REP', 7
) u;

INSERT INTO app_user (id, email, full_name, role, active, password_hash, must_change_password, password_changed_at,
                      last_login_at, created_at, updated_at, version)
SELECT mu.id, mu.email, mu.full_name, mu.role, true, mock_pw.h, false,
       :'hstart'::date - 30, now() - (random() * 3) * interval '1 day',
       :'hstart'::date - 30, :'hstart'::date - 30, 0
FROM mu CROSS JOIN mock_pw;

CREATE TEMP TABLE mr AS SELECT row_number() OVER (ORDER BY rep_no) AS rn, id FROM mu WHERE role = 'REP';
CREATE TEMP TABLE mm AS SELECT 1 AS rn, id FROM mu WHERE role = 'MANAGER';

-- ---- Customers (staging) --------------------------------------------------------------------------------------
CREATE TEMP TABLE mc_a AS
WITH g AS (
  SELECT row_number() OVER (ORDER BY rp.rn, k) AS i, rp.rn, k, rp.nb,
         ((k * 0.6180339887 + rp.rn * 0.37) - floor(k * 0.6180339887 + rp.rn * 0.37)) AS rc, random() r1, random() r2, random() r3, random() r4, random() r6, random() r7, random() r8,
         random() r9, random() r10, random() r11
  FROM rp CROSS JOIN LATERAL generate_series(1, rp.nt) k
), c AS (
  SELECT g.*, cw.code, cw.dial, cw.eur_pct, cw.port, cw.lang, cw.reg, cw.ng,
         cw.sfx[1 + floor(g.r4 * cardinality(cw.sfx))::int] AS suffix,
         (CASE WHEN g.r1 < 0.5 THEN lw.pre[1 + floor(g.r2 * cardinality(lw.pre))::int]
               ELSE lw.sur[1 + floor(g.r2 * cardinality(lw.sur))::int] END
          || ' ' || lw.noun[1 + floor(g.r3 * cardinality(lw.noun))::int]) AS base,
         lw.fn[1 + floor(g.r8 * cardinality(lw.fn))::int] AS c1_first,
         lw.ln[1 + floor(g.r9 * cardinality(lw.ln))::int] AS c1_last
  FROM g
  CROSS JOIN LATERAL (SELECT x.code FROM rmc x WHERE x.rn = g.rn AND x.cum >= g.rc * x.tot ORDER BY x.cum LIMIT 1) pick
  JOIN cw ON cw.code = pick.code
  JOIN lw ON lw.ng = cw.ng
)
SELECT c.*, row_number() OVER (PARTITION BY code, pg_temp.cust_norm(base || ' ' || suffix) ORDER BY i) AS dup
FROM c;

CREATE TEMP TABLE mc AS
SELECT x.*, pg_temp.cust_norm(x.name) AS norm
FROM (
  SELECT a.i, a.rn, a.k, (a.k <= a.nb) AS buyer, md5('cust-' || a.i)::uuid AS id,
         CASE WHEN a.dup > 1 THEN a.base || ' ' || (100 + a.dup) ELSE a.base END || ' ' || a.suffix AS name,
         CASE WHEN a.dup > 1 THEN a.base || ' ' || (100 + a.dup) ELSE a.base END AS base2,
         a.code, a.dial, a.eur_pct, a.port, a.lang, a.reg, a.ng, a.r6, a.c1_first, a.c1_last,
         mr.id AS owner_id,
         CASE WHEN a.r10 < 0.08 THEN NULL
              WHEN a.r7 < .30 THEN 'DISTRIBUTOR' WHEN a.r7 < .48 THEN 'FENCE_INSTALLER' WHEN a.r7 < .63 THEN 'CONTRACTOR_PROJECT'
              WHEN a.r7 < .71 THEN 'AGRICULTURE' WHEN a.r7 < .85 THEN 'MANUFACTURER' WHEN a.r7 < .95 THEN 'RETAIL'
              ELSE 'OTHER' END AS segment,
         CASE WHEN a.r11 < 0.08 THEN split_part(a.base, ' ', 1) || ' Group' END AS group_name,
         CASE WHEN a.k <= a.nb AND a.r11 < .5 THEN 'REPEAT' ELSE pg_temp.pick_source(a.r11) END AS source,
         random() AS r_crt
  FROM mc_a a JOIN mr ON mr.rn = a.rn
) x;
DROP TABLE mc_a;
CREATE UNIQUE INDEX ON mc (code, norm);
CREATE UNIQUE INDEX ON mc (i);
CREATE UNIQUE INDEX ON mc (rn, k);
ANALYZE mc;

-- ---- Deals (one row per quote number) -------------------------------------------------------------------------
-- b = date the (final) quote was sent, or the inquiry date for DRAFT / NOT_QUOTED. Roughly even over the history.
CREATE TEMP TABLE md0 AS
WITH g AS (
  SELECT d, random() u_rep, random() u_b, random() u_buy, random() u_k, random() u_nq, random() u_dr, random() u_open,
         random() u_st, random() u_rev, random() u_rev2, random() u_gap, random() u_lag, random() u_val, random() u_c,
         random() u_c2, random() u_d, random() u_x, random() u_neg, random() u_cur, random() u_bf, random() u_inc,
         random() u_adv, random() u_bal, random() u_src, random() u_lr, random() u_lr2, random() u_nr, random() u_cmp,
         random() u_ord, random() u_pi, random() u_fv, random() u_lt, random() u_misc, random() u_misc2, random() u_fx,
         random() u_tn, random() u_ct, random() u_sm, random() u_cat, random() u_nl, random() u_nfu, random() u_o1,
         random() u_o2, random() u_o3, random() u_apr, random() u_zero
  FROM generate_series(1, :ndeals) d
), r AS (
  SELECT g.*, rp.rn, rp.pw, rp.pl, rp.pe, rp.bshare, rp.nb, rp.na, rp.nt, rp.slow, rp.price_loser,
         (:'today'::date - 1) - floor(((:'today'::date - 1) - :'hstart'::date) * power(g.u_b, 1.1))::int AS b
  FROM g
  CROSS JOIN LATERAL (SELECT x.rn FROM rpc x WHERE x.cum >= g.u_rep * x.tot ORDER BY x.cum LIMIT 1) pick
  JOIN rp ON rp.rn = pick.rn
), k AS (
  SELECT r.*, :'today'::date - r.b AS a,
         CASE WHEN r.u_buy < r.bshare THEN 1 + floor(r.nb * power(r.u_k, 1.4))::int
              ELSE r.nb + 1 + floor(((CASE WHEN :'today'::date - r.b <= 370 THEN r.na ELSE r.nt END) - r.nb) * power(r.u_k, 1.2))::int
         END AS k_raw
  FROM r
)
SELECT k.*,
       -- some repeat customers have gone quiet recently, so the reorder segments are not all alike
       CASE WHEN k.k_raw <= k.nb AND k.k_raw >= 4 AND k.k_raw % 4 = 0 AND k.a < 40 + ((k.k_raw * 13) % 100)
            THEN k.k_raw - 1 ELSE k.k_raw END AS kk
FROM k;

-- Status by age of the deal. Live (SENT/NEGOTIATING) quotes can only be recent: the nightly expiry job would have
-- expired them otherwise (validity is at most 30 days).
CREATE TEMP TABLE md1 AS
SELECT m.*, c.id AS cust_id, c.owner_id, c.code AS ccode, c.reg, c.port, c.eur_pct, c.buyer, c.i AS ci,
 CASE
  WHEN m.u_nq < .03 THEN 'NOT_QUOTED'
  WHEN m.a <= 14 AND m.u_dr < .28 THEN 'DRAFT'
  WHEN m.a > 14 AND m.u_dr < .01 THEN 'DRAFT'
  WHEN m.a <= 25 AND m.u_open < (CASE WHEN m.a <= 3 THEN 1.0 WHEN m.a <= 7 THEN .75 WHEN m.a <= 14 THEN .5 ELSE .3 END)
       THEN CASE WHEN m.u_neg < .45 THEN 'NEGOTIATING' ELSE 'SENT' END
  WHEN m.u_st < CASE WHEN c.buyer THEN m.pw / m.bshare ELSE 0 END THEN 'WON'
  WHEN m.u_st < (CASE WHEN c.buyer THEN m.pw / m.bshare ELSE 0 END)
                + (1 - (CASE WHEN c.buyer THEN m.pw / m.bshare ELSE 0 END)) * m.pl / (m.pl + m.pe) THEN 'LOST'
  WHEN m.a >= 9 THEN 'EXPIRED'
  ELSE 'SENT'
 END AS status
FROM md0 m JOIN mc c ON c.rn = m.rn AND c.k = m.kk;
DROP TABLE md0;

-- Dates and validity.
CREATE TEMP TABLE md2 AS
WITH s AS (
  SELECT m.*,
         (m.status IN ('SENT','NEGOTIATING','WON','LOST','EXPIRED')) AS sentlike,
         CASE WHEN m.status IN ('SENT','NEGOTIATING','WON','LOST','EXPIRED') AND m.u_rev < 0.08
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

-- Commercial terms, tons, loss data, order confirmation.
CREATE TEMP TABLE md3 AS
WITH t1 AS (
  SELECT m.*,
         -- a price approval is asked for: a draft of the last two weeks (pending), or a few sent quotes
         ((m.status = 'DRAFT' AND m.a <= 14 AND m.u_bf < .85) OR (m.sentlike AND m.u_bf < .04)) AS bf,
         (m.sentlike AND m.u_bf < .04 AND m.status IN ('LOST','EXPIRED') AND m.u_apr < .35) AS rej,
         CASE WHEN m.u_cat < .36 THEN 'GALVANIZED_WIRE' WHEN m.u_cat < .50 THEN 'BLACK_ANNEALED_WIRE'
              WHEN m.u_cat < .76 THEN 'WELDED_MESH_PANEL' ELSE 'WELDED_FENCE_ROLL' END AS cat1,
         (m.u_sm < .15) AS small,
         CASE WHEN m.u_ct < .70 THEN 1 WHEN m.u_ct < .92 THEN 2 WHEN m.u_ct < .98 THEN 3 ELSE 4 END AS ncont,
         row_number() OVER (PARTITION BY (m.status = 'WON' AND :'today'::date - m.won_at > 60) ORDER BY m.u_ord) AS old_rk
  FROM md2 m
), t2 AS (
  SELECT t1.*,
         (t1.sentlike OR t1.bf OR t1.u_zero < 0.7) AS complete,
         CASE WHEN t1.reg = 'TR' THEN 'TRY' WHEN t1.u_cur < t1.eur_pct THEN 'EUR' ELSE 'USD' END AS currency,
         CASE WHEN t1.reg = 'TR' THEN (ARRAY['EXW','FCA'])[1 + floor(t1.u_inc * 2)::int]
              WHEN t1.bf THEN (ARRAY['FOB','FCA','EXW'])[1 + floor(t1.u_inc * 3)::int]
              WHEN t1.reg = 'EU' THEN (ARRAY['FCA','EXW','FOB','DAP','DAP','CPT','CFR','CIF'])[1 + floor(t1.u_inc * 8)::int]
              WHEN t1.reg = 'BAL' THEN (ARRAY['FCA','EXW','DAP','CPT','FOB'])[1 + floor(t1.u_inc * 5)::int]
              WHEN t1.reg = 'UK' THEN (ARRAY['FOB','CFR','CIF','DAP'])[1 + floor(t1.u_inc * 4)::int]
              ELSE (ARRAY['CIF','CIF','CFR','CFR','FOB','CIP'])[1 + floor(t1.u_inc * 6)::int] END AS incoterm_raw,
         CASE WHEN t1.reg = 'EU' THEN (ARRAY[0,0,0,10,20,30,30,50])[1 + floor(t1.u_adv * 8)::int]
              WHEN t1.reg = 'TR' THEN (ARRAY[0,0,30,50,100])[1 + floor(t1.u_adv * 5)::int]
              ELSE (ARRAY[20,30,30,30,50])[1 + floor(t1.u_adv * 5)::int] END AS adv_raw,
         pg_temp.pick_source(t1.u_src) AS source,
         round((t1.ncont * (CASE WHEN t1.cat1 IN ('GALVANIZED_WIRE','BLACK_ANNEALED_WIRE') THEN 24 + 2 * t1.u_tn
                                 ELSE 14 + 6 * t1.u_tn END) * (0.92 + 0.08 * t1.u_misc))::numeric, 1) AS full_tons
  FROM t1
), t3 AS (
  SELECT t2.*,
         CASE WHEN t2.complete THEN t2.incoterm_raw END AS incoterm,
         (t2.complete AND t2.incoterm_raw IN ('CFR','CIF','CPT','CIP','DAP','DPU','DDP')) AS freight_included,
         CASE WHEN t2.complete THEN t2.adv_raw END AS advance_percent,
         round(((CASE WHEN t2.small THEN 5 + 10 * t2.u_tn ELSE t2.full_tons END)
                * (CASE WHEN t2.buyer THEN 1.3 ELSE 1 END) * (CASE WHEN t2.status = 'WON' THEN 1.2 ELSE 1 END))::numeric, 1) AS deal_tons,
         CASE WHEN t2.small THEN 1 + floor(t2.u_nl * 1.8)::int ELSE 1 + floor(5.5 * power(t2.u_nl, 2.2))::int END AS nl,
         -- loss reason: about 85 percent are filled in; price (incl. competitor) 55 percent, 75 for the rep who loses to China
         CASE WHEN t2.status = 'LOST' AND t2.u_nr >= 0.15 THEN
           CASE WHEN t2.u_lr < CASE WHEN t2.price_loser THEN .75 ELSE .55 END
                  THEN CASE WHEN t2.u_lr2 < .27 THEN 'COMPETITOR' ELSE 'PRICE' END
                ELSE (ARRAY['LEAD_TIME','LEAD_TIME','LEAD_TIME','PAYMENT_TERMS','PAYMENT_TERMS',
                            CASE WHEN t2.u_lr2 < .5 THEN 'SPEC_NOT_AVAILABLE' ELSE 'COMPLIANCE' END,
                            CASE WHEN t2.u_lr2 < .5 THEN 'SPEC_NOT_AVAILABLE' ELSE 'COMPLIANCE' END,
                            'FREIGHT_LOGISTICS','TRADE_MEASURE'])
                     [1 + least(8, floor(((t2.u_lr - CASE WHEN t2.price_loser THEN .75 ELSE .55 END)
                                 / (1 - CASE WHEN t2.price_loser THEN .75 ELSE .55 END)) * 9)::int)]
           END END AS lost_reason,
         CASE WHEN t2.status = 'WON' THEN
           CASE WHEN t2.old_rk <= 2 AND :'today'::date - t2.won_at > 60 THEN 'AWAITING_CONFIRMATION'
                WHEN :'today'::date - t2.won_at <= 7 THEN CASE WHEN t2.u_ord < .8 THEN 'AWAITING_CONFIRMATION' ELSE 'CONFIRMED' END
                WHEN :'today'::date - t2.won_at >= 50 AND t2.u_ord < .03 THEN 'CANCELLED'
                ELSE 'CONFIRMED' END END AS order_status,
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
              WHEN t3.reg = 'EU' THEN CASE WHEN t3.u_bal < .35 THEN 'CAD_DP' WHEN t3.u_bal < .65 THEN 'DA' ELSE 'OPEN_ACCOUNT_INSURED' END
              WHEN t3.reg = 'TR' THEN CASE WHEN t3.u_bal < .6 THEN 'DA' WHEN t3.u_bal < .8 THEN 'OPEN_ACCOUNT_INSURED' ELSE 'CAD_DP' END
              ELSE CASE WHEN t3.u_bal < .40 THEN 'CAD_DP' WHEN t3.u_bal < .70 THEN 'LC_AT_SIGHT' WHEN t3.u_bal < .85 THEN 'LC_DEFERRED'
                        ELSE 'DA' END END AS balance_method,
         CASE WHEN t3.complete THEN 2 + floor(t3.u_lt * 7)::int END AS lead_min,
         -- competitor origin: Chinese offers where the EU measures do not reach; Indian, Vietnamese/Malaysian,
         -- other Turkish and local EU mills in the EU
         CASE WHEN t3.lost_reason IN ('PRICE','COMPETITOR') THEN
           CASE WHEN t3.price_loser THEN
                  CASE WHEN t3.u_cmp < .68 THEN 'CN' WHEN t3.u_cmp < .78 THEN 'IN' WHEN t3.u_cmp < .86 THEN 'EG'
                       WHEN t3.u_cmp < .94 THEN 'TR_DOMESTIC' ELSE 'OTHER' END
                WHEN t3.reg = 'EU' THEN
                  CASE WHEN t3.u_cmp < .22 THEN 'IN' WHEN t3.u_cmp < .42 THEN 'OTHER' WHEN t3.u_cmp < .67 THEN 'TR_DOMESTIC' ELSE 'EU' END
                ELSE CASE WHEN t3.u_cmp < .12 THEN 'CN' WHEN t3.u_cmp < .37 THEN 'IN' WHEN t3.u_cmp < .55 THEN 'TR_DOMESTIC'
                          WHEN t3.u_cmp < .67 THEN 'EG' WHEN t3.u_cmp < .82 THEN 'OTHER' ELSE 'EU' END END END AS competitor_origin,
         CASE WHEN t3.status = 'LOST' AND t3.lost_reason IS NOT NULL AND t3.u_misc2 < 0.2
              THEN (ARRAY[U&'M\00FC\015Fteri yerel stoktan sat\0131n ald\0131',U&'Proje gelecek y\0131la ertelendi',U&'M\00FC\015Fteri daha k\0131sa termin istiyor'])[1 + floor(t3.u_misc * 3)::int]
         END AS lost_note,
         CASE WHEN t3.nq_reason = 'OTHER' THEN U&'Mevcut \00FCr\00FCn gam\0131m\0131z\0131n d\0131\015F\0131nda'
              WHEN t3.nq_reason IS NOT NULL AND t3.u_misc2 < 0.3 THEN U&'Fabrika m\00FCd\00FCr\00FC ile g\00F6r\00FC\015Fk\00FCld\00FC' END AS nq_note,
         CASE t3.source WHEN 'FAIR' THEN (ARRAY['Big 5 Dubai','Bauma Munich','Eurobuild Paris','Batimat Paris','Construma Budapest','Intermat Paris'])[1 + floor(t3.u_misc2 * 6)::int]
                        WHEN 'B2B_PLATFORM' THEN (ARRAY['Alibaba','Europages','TradeKey'])[1 + floor(t3.u_misc2 * 3)::int] END AS source_detail,
         CASE WHEN t3.order_status IN ('CONFIRMED','CANCELLED') THEN least(t3.won_at + 1 + floor(t3.u_pi * 4)::int, :'today'::date - 1) END AS pi_date,
         CASE WHEN t3.status = 'WON' AND t3.u_misc < 0.5 THEN 'SO-' || t3.qyear || '-' || lpad(t3.qn::text, 5, '0') END AS order_reference
  FROM t3
), t5 AS (
  SELECT t4.*,
         CASE WHEN t4.complete THEN t4.lead_min + 1 + floor(t4.u_misc2 * 4)::int END AS lead_max,
         CASE WHEN t4.competitor_origin IS NOT NULL
              THEN round(((760 + 240 * t4.u_misc) * (CASE WHEN t4.competitor_origin = 'CN' THEN .88 ELSE 1 END)
                          * CASE t4.currency WHEN 'EUR' THEN 1 WHEN 'USD' THEN 1.07 ELSE 51 END)::numeric, 2) END AS competitor_price,
         CASE WHEN t4.pi_date IS NOT NULL THEN 'PI-' || extract(year FROM t4.pi_date)::int || '-' || lpad((t4.d % 100000)::text, 5, '0') END AS pi_no,
         CASE WHEN t4.order_status = 'CONFIRMED' THEN least(t4.pi_date + 3 + floor(t4.u_misc2 * 12)::int, :'today'::date - 1) END AS confirmed_at,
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
  SELECT m.d, m.b, m.currency, m.bf, m.rej, m.cat1, m.deal_tons, m.u_fx, n AS line_no,
         random() u1, random() u2, random() u3, random() u4, random() u5, random() u6, random() u7, random() u8, random() u9,
         random() u10, random() u11, random() u12, (0.4 + random()) AS uwt
  FROM md3 m CROSS JOIN LATERAL generate_series(1, m.nl) n
), c AS (
  SELECT g.*,
         g.deal_tons * g.uwt / sum(g.uwt) OVER (PARTITION BY g.d) AS line_tons,
         CASE WHEN g.line_no = 1 THEN g.cat1
              WHEN g.u1 < .30 THEN 'GALVANIZED_WIRE' WHEN g.u1 < .45 THEN 'BLACK_ANNEALED_WIRE'
              WHEN g.u1 < .70 THEN 'WELDED_MESH_PANEL' WHEN g.u1 < .92 THEN 'WELDED_FENCE_ROLL' ELSE 'OTHER' END AS cat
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
              WHEN 'WELDED_MESH_PANEL' THEN CASE WHEN c.u3 < .55 THEN 'GALVANIZED' WHEN c.u3 < .85 THEN 'PVC' ELSE 'NONE' END
              WHEN 'WELDED_FENCE_ROLL' THEN CASE WHEN c.u3 < .5 THEN 'PVC' ELSE 'GALVANIZED' END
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
         (d.unit IN ('ROLL','PIECE','M2') AND d.u9 < 0.06) AS w_hidden
  FROM d
), q AS (
  -- quantity from the tons of the line
  SELECT e.*,
         CASE e.unit WHEN 'TON' THEN greatest(0.5, round(e.line_tons::numeric, 1))
                     WHEN 'KG' THEN greatest(50, round(e.line_tons * 1000 / 50)::numeric * 50)
                     ELSE greatest(1, round(e.line_tons::numeric * 1000 / e.w_true)) END AS qty
  FROM e
)
SELECT q.d, q.line_no, q.cat, q.coating, q.dia, q.zinc_gsm, q.aperture, q.unit, q.qty, q.w_true,
       CASE WHEN q.unit IN ('TON','KG') OR q.w_hidden THEN NULL ELSE q.w_true END AS w_vis,
       CASE q.cat WHEN 'WELDED_MESH_PANEL' THEN (ARRAY['2.0x3.0 m','2.5x3.0 m','1.5x2.5 m'])[1 + floor(q.u10 * 3)::int]
                  WHEN 'WELDED_FENCE_ROLL' THEN (ARRAY['1.5x25 m','1.8x25 m','2.0x25 m'])[1 + floor(q.u10 * 3)::int]
                  WHEN 'GALVANIZED_WIRE' THEN CASE WHEN q.unit = 'ROLL' THEN q.w_true::int || ' kg coil' END
                  WHEN 'BLACK_ANNEALED_WIRE' THEN CASE WHEN q.unit = 'ROLL' THEN q.w_true::int || ' kg coil' END END AS size_txt,
       CASE WHEN q.cat = 'OTHER' THEN (ARRAY[U&'Ba\011Flama teli 1,0 mm, 5 kg bobin','Dikenli tel 2,0x2,0 mm, 250 m rulo',
              'Jilet tel BTO-22, 10 m bobin',U&'\00C7ivi 3 in\00E7, 25 kg koli'])[1 + floor(q.u10 * 4)::int] END AS spec_txt,
       CASE WHEN q.u11 < .55 THEN 'TR' WHEN q.u11 < .63 THEN 'UA' WHEN q.u11 < .68 THEN 'IN' END AS melt_country,
       -- list price per ton in the deal currency, inside the plant's price bands
       round((pg_temp.band(q.cat, q.coating, q.dia, q.zinc_gsm, (0.5 + 0.5 * sin(((q.b - DATE '2025-01-01') / 70.0)::float8))::numeric)
             * CASE q.currency WHEN 'EUR' THEN 1 WHEN 'USD' THEN 1.05 + 0.05 * q.u_fx ELSE 51 END)::numeric, 2) AS list_ppt,
       -- discount versus list in percent (the floor is 5 percent): normal lines -1..2; the line a price approval is asked
       -- for: mostly 1..5, a few 5.5..8, almost none above 10 (req_disc; applied unless the request is rejected)
       CASE WHEN q.bf AND q.line_no = 1 AND NOT q.rej THEN
              CASE WHEN q.u12 < .78 THEN 1.0 + 4.0 * (q.u12 / .78)
                   WHEN q.u12 < .97 THEN 5.5 + 2.5 * ((q.u12 - .78) / .19)
                   ELSE 8.5 + 3.0 * ((q.u12 - .97) / .03) END
            ELSE -1 + 3 * q.u12 END::numeric(7,2) AS disc,
       CASE WHEN q.bf AND q.line_no = 1 THEN
              CASE WHEN q.u12 < .78 THEN 1.0 + 4.0 * (q.u12 / .78)
                   WHEN q.u12 < .97 THEN 5.5 + 2.5 * ((q.u12 - .78) / .19)
                   ELSE 8.5 + 3.0 * ((q.u12 - .97) / .03) END END::numeric(7,2) AS req_disc
FROM q;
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
  -- follow-ups: 1-4 per closed quote; the slow rep calls rarely, so her quotes expire in silence
  SELECT e.*, CASE WHEN NOT e.sentlike OR e.end_d - e.sent_at < 1 THEN 0
                   ELSE least(e.end_d - e.sent_at,
                              CASE WHEN e.slow THEN CASE WHEN e.u_nfu < .55 THEN 0 ELSE 1 END
                                   WHEN e.is_final AND e.row_status IN ('SENT','NEGOTIATING') THEN floor(e.u_nfu * 3)::int
                                   ELSE 1 + floor(e.u_nfu * 4)::int END) END AS nfu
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
         t.spec_txt, t.melt_country, t.list_ppt, t.req_disc,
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
         CASE WHEN c2.chk_list IS NOT NULL THEN round(c2.chk_list * 0.95, 2) END AS chk_floor,
         CASE WHEN c2.chk_list IS NOT NULL THEN round((c2.chk_list - c2.price_per_ton) * 100 / c2.chk_list, 2) END AS chk_disc
  FROM c2
), w AS (
  SELECT c3.*,
         (c3.chk_floor IS NOT NULL AND c3.price_per_ton < c3.chk_floor) AS chk_below,
         CASE WHEN c3.row_status = 'WON' THEN
           CASE WHEN c3.line_no = 1 AND c3.uw < 0.08 THEN c3.qty
                WHEN c3.uw < 0.08 THEN 0::numeric
                WHEN c3.uw < 0.80 THEN c3.qty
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
         CASE WHEN q.m IS NOT NULL THEN q.m - 1 - floor(mc.r_crt * 30)::int
              ELSE (:'today'::date - 1) - floor(((:'today'::date - 1) - :'hstart'::date) * power(mc.r_crt, 1.3))::int END,
         4 * 60, 60) AS created_at
FROM mc LEFT JOIN (SELECT ci, min(inq) AS m FROM mq GROUP BY ci) q ON q.ci = mc.i;

INSERT INTO customer (id, name, normalized_name, country_code, contact_name, contact_email, contact_phone, owner_id,
                      created_at, updated_at, updated_by, version, segment, group_name, source, source_detail)
SELECT mc.id, mc.name, mc.norm, mc.code, mc.c1_first || ' ' || mc.c1_last,
       lower(regexp_replace(mc.c1_first || '.' || mc.c1_last, '[^A-Za-z.]', '', 'g')) || '@' || regexp_replace(lower(mc.base2), '[^a-z0-9]', '', 'g') || '.example',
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
       lower(regexp_replace(s.fname || '.' || s.lname, '[^A-Za-z.]', '', 'g')) || '@' || s.slug || '.example',
       s.dial || ' ' || (100 + floor(random() * 900))::int || ' ' || (1000000 + floor(random() * 9000000))::int,
       random() < 0.4, s.lang, s.k = 1, s.created_at, s.created_at, 0
FROM (
  SELECT mc.i, mc.id, cn AS k, mc.dial, mc.lang, d.created_at, random() AS u,
         regexp_replace(lower(mc.base2), '[^a-z0-9]', '', 'g') AS slug,
         CASE WHEN cn = 1 THEN mc.c1_first ELSE lw.fn[1 + floor(random() * cardinality(lw.fn))::int] END AS fname,
         CASE WHEN cn = 1 THEN mc.c1_last ELSE lw.ln[1 + floor(random() * cardinality(lw.ln))::int] END AS lname
  FROM mc JOIN mcd d ON d.i = mc.i JOIN lw ON lw.ng = mc.ng
  CROSS JOIN LATERAL generate_series(1, CASE WHEN mc.r6 < 0.08 THEN 3 WHEN mc.r6 < 0.30 THEN 2 ELSE 1 END) cn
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
       -- open quotes: follow-up dates from about 10 days ago to 3 weeks ahead; few overdue (the slow rep has most)
       CASE WHEN q.row_status IN ('SENT','NEGOTIATING') THEN
         least(q.valid_until_row,
               CASE WHEN q.u_o1 < CASE WHEN q.slow THEN .42 ELSE .08 END
                    THEN greatest(coalesce(lf.last_fu, q.sent_at), :'today'::date - 1 - floor(q.u_o2 * 10)::int)
                    ELSE :'today'::date + floor(q.u_o3 * 22)::int END) END,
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

-- ---- Price approvals --------------------------------------------------------------------------------------------
-- A request exists for every quote a rep asked a discount for (bf) and for every revision with a below-floor line.
-- PENDING: the drafts of the last two weeks; REJECTED: a few lost / expired quotes (then quoted without the discount);
-- the rest APPROVED. The floor is 5 percent below the list price.
INSERT INTO price_approval (id, quote_id, requested_by, status, reason, competitor_info, decided_by, decided_at,
                            decision_note, created_at, updated_at, version)
SELECT s.id, s.quote_id, s.owner_id, s.status, s.reason, s.competitor_info,
       CASE WHEN s.status <> 'PENDING' THEN (SELECT id FROM mm WHERE rn = 1) END,
       CASE WHEN s.status <> 'PENDING' THEN s.decided END,
       CASE s.status WHEN 'APPROVED' THEN U&'\0130stenen fiyata kadar onayland\0131'
                     WHEN 'REJECTED' THEN U&'Bu m\00FC\015Fteri i\00E7in taban fiyat korunmal\0131' END,
       s.created, CASE WHEN s.status <> 'PENDING' THEN s.decided ELSE s.created END,
       CASE WHEN s.status = 'PENDING' THEN 0 ELSE 1 END
FROM (
  SELECT md5('pa-' || q.qi)::uuid AS id, q.qid AS quote_id, q.owner_id,
         CASE WHEN q.row_status = 'DRAFT' THEN 'PENDING' WHEN q.rej AND q.is_final THEN 'REJECTED' ELSE 'APPROVED' END AS status,
         (ARRAY[U&'M\00FC\015Fterinin \00C7in men\015Feli daha d\00FC\015F\00FCk fiyatl\0131 rakip teklifi var',
                U&'B\00FCy\00FCk hacimli sipari\015F, m\00FC\015Fteri daha iyi fiyat istiyor',
                U&'Uzun s\00FCreli i\015F ili\015Fkisi olan stratejik m\00FC\015Fteri',U&'Fuarda fiyat taahh\00FCd\00FC verildi',
                U&'Proje ihalesi, k\00E2r marj\0131 dar',U&'Tekrar sipari\015F veren m\00FC\015Fteri, y\0131ll\0131k anla\015Fma g\00F6r\00FC\015F\00FCl\00FCyor'])[1 + (q.qi % 6)] AS reason,
         CASE WHEN q.qi % 2 = 0 THEN
           CASE WHEN q.price_loser THEN U&'\00C7inli \00FCretici yakla\015F\0131k y\00FCzde 8 daha d\00FC\015F\00FCk fiyat veriyor, CIF'
                ELSE U&'Hint men\015Feli teklif y\00FCzde 4-5 daha d\00FC\015F\00FCk' END END AS competitor_info,
         CASE WHEN q.row_status = 'DRAFT' THEN
                least(now() - interval '30 minutes',
                      greatest(q.created_at + interval '5 minutes',
                               ((q.b + 1)::timestamp + time '08:00' + random() * interval '9 hours') AT TIME ZONE 'Europe/Istanbul'))
              ELSE q.created_at + interval '5 minutes' END AS created,
         least(now() - interval '1 minute', q.created_at + interval '1 hour' * (2 + q.qi % 30)) AS decided
  FROM mq q
  JOIN mla a ON a.qi = q.qi
  WHERE (q.bf AND q.is_final) OR a.any_below
) s;

-- The request lines: the below-floor lines, plus the line asked about (line 1 of a requested quote).
INSERT INTO price_approval_line (id, approval_id, line_no, price_per_ton, list_price_per_ton, floor_price_per_ton, discount_pct)
SELECT md5('pal-' || l.qi || '-' || l.line_no)::uuid, md5('pa-' || l.qi)::uuid, l.line_no,
       r.price, l.chk_list, l.chk_floor, round((l.chk_list - r.price) * 100 / l.chk_list, 2)
FROM ml l
JOIN mq q ON q.qi = l.qi
CROSS JOIN LATERAL (SELECT CASE WHEN q.rej AND q.is_final AND l.line_no = 1 AND l.req_disc IS NOT NULL
                                THEN round(l.chk_list * (1 - l.req_disc / 100), 2) ELSE l.price_per_ton END AS price) r
WHERE l.chk_list IS NOT NULL
  AND (l.chk_below OR (q.bf AND q.is_final AND l.line_no = 1));

-- ---- Leads ----------------------------------------------------------------------------------------------------
INSERT INTO lead (id, company_name, country_code, contact_name, contact_email, contact_phone, product_interest, source,
                  source_detail, note, owner_id, next_follow_up_date, status, converted_customer_id, converted_at,
                  discard_reason, created_at, updated_at, version)
WITH g AS (
  SELECT n, (:'today'::date - 1) - floor(((:'today'::date - 1) - :'hstart'::date) * power(random(), 1.4))::int AS c,
         random() u1, random() u2, random() u3, random() u4, random() u5, random() u6, random() u7, random() u8, random() u9
  FROM generate_series(1, 100) n
), s AS (
  SELECT g.*, :'today'::date - g.c AS age,
         CASE WHEN :'today'::date - g.c <= 90 THEN CASE WHEN g.u1 < .6 THEN 'OPEN' WHEN g.u1 < .8 THEN 'CONVERTED' ELSE 'DISCARDED' END
              ELSE CASE WHEN g.u1 < .08 THEN 'OPEN' WHEN g.u1 < .38 THEN 'CONVERTED' ELSE 'DISCARDED' END END AS status,
         cw.code, cw.dial,
         (CASE WHEN g.u3 < .5 THEN lw.pre[1 + floor(g.u4 * cardinality(lw.pre))::int]
               ELSE lw.sur[1 + floor(g.u4 * cardinality(lw.sur))::int] END
          || ' ' || lw.noun[1 + floor(g.u5 * cardinality(lw.noun))::int]) AS base,
         cw.sfx[1 + floor(g.u8 * cardinality(cw.sfx))::int] AS suffix,
         lw.fn[1 + floor(g.u6 * cardinality(lw.fn))::int] AS fname, lw.ln[1 + floor(g.u7 * cardinality(lw.ln))::int] AS lname
  FROM g
  CROSS JOIN LATERAL (SELECT x.code FROM cwt x WHERE x.cum >= g.u2 * x.tot ORDER BY x.cum LIMIT 1) pick
  JOIN cw ON cw.code = pick.code
  JOIN lw ON lw.ng = cw.ng
)
SELECT md5('lead-' || s.n)::uuid, s.base || ' ' || s.suffix,
       s.code, s.fname || ' ' || s.lname,
       lower(regexp_replace(s.fname || '.' || s.lname, '[^A-Za-z.]', '', 'g')) || '@' || regexp_replace(lower(s.base), '[^a-z0-9]', '', 'g') || '.example',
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
JOIN mr ON mr.rn = 1 + floor((SELECT count(*) FROM mr) * s.u3)::int
JOIN mc cu ON cu.i = 1 + floor((SELECT count(*) FROM mc) * s.u4)::int;

-- ---- Sales targets: every rep, every month (month = 1st) --------------------------------------------------------
-- Past months: the month's won tons and values divided by a ratio between 0.8 and 1.2 (stable per rep and month).
-- Last month: the rep's profile ratio, so last month's achievement is 130 / 100 / 62 / 95 / 70 / 105 / 90 percent for
-- rep 1..7 (the team lands near 90-100 percent). This month: the average of the last 6 full months, so the run-rate
-- projection of the month lands near 100 percent.
CREATE TEMP TABLE wm AS
SELECT q.owner_id AS rep, date_trunc('month', q.won_at)::date AS m, sum(q.won_total_tons) AS tons,
       sum(q.won_total) FILTER (WHERE q.currency = 'USD') AS usd,
       sum(q.won_total) FILTER (WHERE q.currency = 'EUR') AS eur,
       sum(q.won_total) FILTER (WHERE q.currency = 'TRY') AS try
FROM quote q WHERE q.status = 'WON' GROUP BY 1, 2;
CREATE TEMP TABLE wavg AS
SELECT rep, sum(tons) / 6 AS tons, sum(usd) / 6 AS usd, sum(eur) / 6 AS eur, sum(try) / 6 AS try
FROM wm WHERE m >= date_trunc('month', :'today'::date - interval '6 months')::date AND m < date_trunc('month', :'today'::date)::date
GROUP BY rep;

INSERT INTO sales_target (id, rep_id, month, tons, value_usd, value_eur, value_try, created_at, updated_at, version)
SELECT md5('target-' || mr.rn || '-' || m.m)::uuid, mr.id, m.m,
       round(coalesce(src.tons, wavg.tons, 100) / r.ratio, 0),
       CASE WHEN coalesce(src.usd, wavg.usd) > 0 THEN round(coalesce(src.usd, wavg.usd) / r.ratio, 2) END,
       CASE WHEN coalesce(src.eur, wavg.eur) > 0 THEN round(coalesce(src.eur, wavg.eur) / r.ratio, 2) END,
       CASE WHEN coalesce(src.try, wavg.try) > 0 THEN round(coalesce(src.try, wavg.try) / r.ratio, 2) END,
       (m.m - interval '10 days') AT TIME ZONE 'Europe/Istanbul', (m.m - interval '10 days') AT TIME ZONE 'Europe/Istanbul', 0
FROM mr
CROSS JOIN (SELECT g::date AS m FROM generate_series(date_trunc('month', :'hstart'::date)::timestamp,
                                                    date_trunc('month', :'today'::date)::timestamp, interval '1 month') g) m
LEFT JOIN wavg ON wavg.rep = mr.id
LEFT JOIN wm src ON src.rep = mr.id AND src.m = m.m AND m.m < date_trunc('month', :'today'::date)::date
CROSS JOIN LATERAL (SELECT CASE WHEN m.m = date_trunc('month', :'today'::date)::date THEN .95
                                WHEN m.m = date_trunc('month', :'today'::date - interval '1 month')::date
                                  THEN (ARRAY[1.30, 1.00, .62, .95, .70, 1.05, .90])[mr.rn]
                                ELSE .8 + .4 * ((abs(hashtext(mr.rn || '-' || m.m)) % 1000) / 1000.0) END AS ratio) r;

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
UNION ALL SELECT 'price_approval', count(*) FROM price_approval
UNION ALL SELECT 'price_approval_line', count(*) FROM price_approval_line
UNION ALL SELECT 'lead', count(*) FROM lead
UNION ALL SELECT 'sales_target', count(*) FROM sales_target;

SELECT status, count(*), round(100.0 * count(*) / sum(count(*)) OVER (), 1) AS pct FROM quote GROUP BY status ORDER BY 2 DESC;
