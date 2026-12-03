-- Mon-Fri days in (start, finish]: the closed-form replacement for the per-row
--   (select count(*) from generate_series(start + 1, finish, interval '1 day') g where extract(isodow from g) < 6)
-- subquery used by the response-time, follow-up and draft-age reports. Returns 0 when finish <= start or when an
-- argument is null (the old expression counted zero generated rows in those cases). Not STRICT on purpose.
--
-- weekdays(d) = number of Mon-Fri days in [0001-01-01 (a Monday), d]
--             = 5 * (full weeks before the week of d) + min(isodow(d), 5)
-- and the answer is weekdays(finish) - weekdays(start).
create or replace function business_days_between(start_date date, finish_date date) returns integer
language sql immutable parallel safe
as $$
select case
    when start_date is null or finish_date is null or finish_date <= start_date then 0
    else (5 * ((finish_date - cast(extract(isodow from finish_date) as integer) + 1 - date '0001-01-01') / 7)
          + least(cast(extract(isodow from finish_date) as integer), 5))
       - (5 * ((start_date - cast(extract(isodow from start_date) as integer) + 1 - date '0001-01-01') / 7)
          + least(cast(extract(isodow from start_date) as integer), 5))
end
$$;
