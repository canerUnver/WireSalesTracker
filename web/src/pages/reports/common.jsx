import { useState } from 'react';
import { Link } from 'react-router-dom';
import { downloadFile } from '../../lib/api.js';
import { useAuth, isManager } from '../../lib/auth.jsx';
import { useRepOptions, useUrlFilters } from '../../lib/hooks.js';
import { periodRange } from '../../lib/period.js';
import { enums, label, t } from '../../i18n/tr.js';
import { Button, ChipGroup, Field, PageHeader, Select, useToast } from '../../components/ui.jsx';
import { DateRangeField } from '../../components/DateField.jsx';
import { boundsFor } from '../../lib/dateRules.js';

export const optsOf = (group, skip = []) =>
  Object.entries(enums[group]).filter(([k]) => !skip.includes(k)).map(([value, label]) => ({ value, label }));

/**
 * Period chips + a DateRangeField for "Tarih seç". "Tarih seç" starts from the range of the chip that was active, so the
 * user edits a range instead of starting empty. An invalid range (Bitiş before Başlangıç) is not written to the URL,
 * so the report is not reloaded.
 */
export function PeriodPicker({ filters, setMany }) {
  const period = filters.period || 'month';
  const chips = Object.entries(t.reports.periods).map(([value, label]) => ({ value, label }));
  const pick = (p) => {
    if (p !== 'custom') return setMany({ period: p, from: '', to: '' });
    const prefill = period === 'custom' ? { from: filters.from, to: filters.to } : periodRange(period);
    return setMany({ period: p, ...prefill });
  };
  const rules = boundsFor('reportRange');
  return (
    <div>
      <ChipGroup scroll ariaLabel={t.reports.periods.custom} options={chips} value={period} onChange={pick} />
      {period === 'custom' && (
        <DateRangeField requireBoth from={filters.from || ''} to={filters.to || ''} maxYears={rules.maxYears} onChange={(f, e) => setMany({ from: f, to: e })} />
      )}
    </div>
  );
}

/** Manager only. Inactive reps are listed as "Ad Soyad (ayrıldı)". */
export function RepPicker({ value, onChange }) {
  const reps = useRepOptions(true);
  return (
    <Field label={t.reports.rep} render={(p) => (
      <Select {...p} value={value || ''} onChange={onChange} placeholder={t.reports.allReps}
        options={(reps.data || []).map((r) => ({ value: r.id, label: r.active ? r.fullName : `${r.fullName} ${t.common.inactiveSuffix}` }))} />
    )} />
  );
}

/** Downloads the same URL with format=csv using the access token (fetch + blob). */
export function CsvButton({ path, params, fileName }) {
  const [busy, setBusy] = useState(false);
  const toast = useToast();
  const click = async () => {
    setBusy(true);
    try {
      await downloadFile(path, { ...params, format: 'csv' }, fileName);
    } catch {
      toast(t.reports.csvFailed);
    } finally {
      setBusy(false);
    }
  };
  return (
    <Button onClick={click} busy={busy} busyText={t.common.loading}>
      <span aria-hidden="true">⬇</span> {t.reports.csv}
    </Button>
  );
}

/**
 * Filters of a report page, kept in the URL query. Returns `filters` (raw URL values), `params` (API parameters:
 * from/to from the period, repId for a manager) and the setters.
 */
export function useReportFilters(defaults = {}, { period = true } = {}) {
  const { user } = useAuth();
  const [filters, setValue, setMany, clear] = useUrlFilters({ period: 'month', ...defaults });
  const params = {};
  if (period) {
    const range = filters.period === 'custom' ? { from: filters.from, to: filters.to } : periodRange(filters.period);
    params.from = range.from;
    params.to = range.to;
  }
  // A rep never sends a repId (the backend scopes to own data; another repId would be 403).
  if (isManager(user) && filters.repId) params.repId = filters.repId;
  return { filters, params, setValue, setMany, clear, manager: isManager(user) };
}

/** Shared report layout: title + question, filter area, content, footnote. */
export function ReportPage({ title, question, filterArea, actions, children, footnote = true }) {
  return (
    <div>
      <p className="small"><Link to="/reports">← {t.reports.back}</Link></p>
      <PageHeader title={title} sub={question}>
        {actions}
      </PageHeader>
      {filterArea}
      {children}
      {footnote && (
        <p className="foot">
          {t.reports.footnote1} {t.reports.footnote2}
        </p>
      )}
    </div>
  );
}

export { widthPct } from '../../components/charts/scale.js';

/** Link to the rep page; the name stays plain text when the id is missing. */
export function RepLink({ repId, children }) {
  if (!repId) return <>{children}</>;
  return <Link className="tlink" to={`/reps/${repId}`}>{children}</Link>;
}

/** Link to the customer page. */
export function CustomerLink({ customerId, children }) {
  if (!customerId) return <>{children}</>;
  return <Link className="tlink" to={`/customers/${customerId}`}>{children}</Link>;
}

/** "Teklife git" link of a report row. */
export function GoToQuote({ quoteId, customer }) {
  return <Link className="tlink" to={`/quotes/${quoteId}`} aria-label={t.reports.goToQuoteFor(customer)}>{t.reports.goToQuote}</Link>;
}

/** Sort keys that start descending (newest / biggest first); text keys start ascending. */
const DESC_FIRST = ['date', 'tons', 'value'];

/**
 * Sort state kept in the URL (`sort`, `dir`). The server default is date, newest first. Clicking the active column
 * flips the direction; clicking another column starts with its natural direction. A new sort starts a new query,
 * so the list restarts at page 0.
 */
export function useSort(filters, setMany, { sort: defaultSort = 'date', dir: defaultDir, descFirst = DESC_FIRST } = {}) {
  const sort = filters.sort || defaultSort;
  const natural = (k) => (descFirst.includes(k) ? 'desc' : 'asc');
  const dir = filters.dir || (filters.sort ? natural(sort) : defaultDir || natural(sort));
  const toggle = (key) => {
    if (key === sort) setMany({ sort, dir: dir === 'asc' ? 'desc' : 'asc' });
    else if (!key) setMany({ sort: '', dir: '' });
    else setMany({ sort: key, dir: natural(key) });
  };
  return { sort, dir, toggle, apiParams: { sort: filters.sort, dir: filters.dir } };
}

/** Label + chips for the bucket grouping (Gün / Hafta / Ay): only shown where a bucket list follows (F13). */
export function GroupChips({ options, value, onChange }) {
  return (
    <div className="group-chips">
      <span className="small" aria-hidden="true">{t.reports.grouping}</span>
      <ChipGroup ariaLabel={t.reports.grouping} options={options} value={value} onChange={onChange} />
    </div>
  );
}

/** "Tümünü gör (N)" when a capped list is longer than what is shown, else nothing. */
export function SeeAll({ count, shown, to }) {
  if (!(count > shown)) return null;
  return to ? <p><Link className="btn secondary" to={to}>{t.reports.seeAll(count)}</Link></p> : <p className="small">{t.reports.firstN(shown, count)}</p>;
}

/** Sortable `<th>` with aria-sort and an arrow. */
export function SortTh({ k, sortState, children, className }) {
  const active = sortState.sort === k;
  const aria = active ? (sortState.dir === 'asc' ? 'ascending' : 'descending') : 'none';
  return (
    <th className={className} aria-sort={aria}>
      <button type="button" className="th-sort" aria-pressed={active} onClick={() => sortState.toggle(k)}>
        {children}
        <span aria-hidden="true">{active ? (sortState.dir === 'asc' ? '▲' : '▼') : ''}</span>
      </button>
    </th>
  );
}

/** On a phone the table header is hidden, so the same sorting is offered as a drop-down and a direction button. */
export function SortPhone({ sortState, options, placeholder }) {
  return (
    <div className="sort-ph">
      <Field label={t.reports.sortBy} render={(p) => (
        <Select {...p} options={options} placeholder={placeholder} value={sortState.sort} onChange={(v) => sortState.toggle(v) /* picks the key's natural direction */} />
      )} />
      <Button onClick={() => sortState.toggle(sortState.sort)} aria-label={`${t.reports.sortDir}: ${sortState.dir === 'asc' ? t.reports.sortAsc : t.reports.sortDesc}`}>
        <span aria-hidden="true">{sortState.dir === 'asc' ? '▲' : '▼'}</span>
      </Button>
    </div>
  );
}

/** Drop-down options from backend codes, keeping the currently selected value even if it is not in the list. */
export function optsFromCodes(codes, group, current) {
  const list = [...(codes || [])];
  if (current && !list.includes(current)) list.push(current);
  return list.map((value) => ({ value, label: label(group, value) }));
}
