import { useState } from 'react';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { get } from '../../lib/api.js';
import { useAuth } from '../../lib/auth.jsx';
import { usePaging, useRepOptions } from '../../lib/hooks.js';
import { COUNTRY_OPTIONS } from '../../i18n/countries.js';
import { enums, label, t } from '../../i18n/tr.js';
import { countryName, formatNumber, formatMoney, formatMoneyList, formatPricePerTon, formatTons } from '../../lib/format.js';
import { Button, Card, Checkbox, EmptyState, ErrorState, Field, Loading, Select } from '../../components/ui.jsx';
import BarList from '../../components/charts/BarList.jsx';
import BigNumber, { BigNumbers } from '../../components/charts/BigNumber.jsx';
import MonthColumns from '../../components/charts/MonthColumns.jsx';
import { spansMonths, useMonthlyTons } from './monthly.js';
import Pagination, { RangeLine } from '../../components/Pagination.jsx';
import { FilterPanel, ListBox, chipsFor } from '../../components/ListParts.jsx';
import FollowUpSheet from '../../components/FollowUpSheet.jsx';
import ReportTable from '../../components/ReportTable.jsx';
import { missedCard, missedColumns, wonCard, wonColumns } from './recordColumns.jsx';
import { CsvButton, PeriodPicker, RepPicker, ReportPage, SortPhone, optsFromCodes, optsOf, useReportFilters, useSort } from './common.jsx';

const figTons = (f) => formatTons(f?.tons?.tons, { incomplete: f?.tons?.incomplete > 0 });
const MISSED_SORTS = ['date', 'customer', 'rep', 'status', 'reason', 'competitor', 'tons', 'value'];
const WON_SORTS = ['date', 'customer', 'rep', 'tons', 'value', 'incoterm'];
const MISSED_FILTER_KEYS = ['status', 'reason', 'competitor', 'repId', 'country', 'currency', 'category'];
const WON_FILTER_KEYS = ['repId', 'country', 'currency', 'category', 'incoterm', 'partialOnly'];
const MISSED_LABELS = { date: t.reports.date, customer: t.reports.customer, rep: t.reports.repCol, status: t.reports.statusCol, reason: t.reports.reasonCol, competitor: t.reports.competitor, tons: t.reports.tons, value: t.reports.amount };
const WON_LABELS = { date: t.reports.date, customer: t.reports.customer, rep: t.reports.repCol, tons: t.reports.tons, value: t.reports.amount, incoterm: t.reports.delivery };
const SELECT_COUNTRIES = COUNTRY_OPTIONS.map((c) => ({ value: c.code, label: c.name }));

function SelectFilter({ name, text, options, filters, setValue, placeholder = t.reports.allOption }) {
  return (
    <Field label={text} render={(p) => <Select {...p} options={options} value={filters[name] || ''} onChange={(v) => setValue(name, v)} placeholder={placeholder} />} />
  );
}

const clearKeys = (keys, setMany) => () => setMany(Object.fromEntries(keys.map((k) => [k, ''])));

/** Phone sort control plus the hint shown when sorting by value across currencies. */
function SortControls({ sortState, keys, labels, filters }) {
  return (
    <>
      <SortPhone sortState={sortState} options={keys.map((k) => ({ value: k, label: labels[k] }))} />
      {sortState.sort === 'value' && !filters.currency && <p className="sort-hint">{t.reports.sortValueHint}</p>}
    </>
  );
}

/**
 * Paged report query (numbered pages, Q63). One request returns the summary and one page of the list; the old page stays
 * on screen while the next loads. The summary tiles are re-read with every page (same numbers; BE-09 listOnly is not built).
 */
function usePagedReport(path, key, params, paging) {
  return useQuery({
    queryKey: ['report', key, params, paging.page, paging.size],
    placeholderData: keepPreviousData,
    queryFn: () => get(path, { ...params, page: paging.apiPage, size: paging.size }),
  });
}

/** S12. Kaçan satışlar. */
export function Missed() {
  const { user } = useAuth();
  const { filters, params, setValue, setMany, manager } = useReportFilters();
  const [closing, setClosing] = useState(null);
  const sortState = useSort(filters, setMany);
  const apiParams = { ...params, status: filters.status, reason: filters.reason, competitor: filters.competitor, currency: filters.currency, country: filters.country, category: filters.category, ...sortState.apiParams };
  const paging = usePaging(filters, setMany, 50);
  const query = usePagedReport('/reports/missed', 'missed', apiParams, paging);
  const months = useMonthlyTons({ ...params, country: filters.country, category: filters.category }, spansMonths(params));
  const first = query.data;
  const rows = first?.list.items || [];
  const total = first?.list.totalItems ?? 0;
  const noReason = (first?.reasons || []).find((r) => r.reason === 'NO_REASON_YET');
  const reasonRows = (first?.reasons || []).filter((r) => r.reason !== 'NO_REASON_YET');
  const s = first?.summary;
  const fo = first?.filterOptions;
  // One row per currency from the API; quotes in different currencies are separate and never added together.
  const missedLines = (s?.missedByCurrency || []).map((c) => ({ main: formatMoney(c.value, c.currency), sub: t.reports.missedCurrencyRow(c.count, formatTons(c.tons, { incomplete: c.tonsIncomplete > 0 })) }));

  const filterCount = MISSED_FILTER_KEYS.filter((k) => filters[k]).length;
  const chips = chipsFor([
    { key: 'status', label: t.reports.status, text: (v) => enums.quoteStatus[v] || v },
    { key: 'reason', label: t.reports.reason, text: (v) => label('lostReason', v) },
    { key: 'competitor', label: t.reports.competitorFilter, text: (v) => label('competitorOrigin', v) },
    { key: 'repId', label: t.reports.rep, text: (v) => (fo?.reps || []).find((r) => r.repId === v)?.repName || v },
    { key: 'country', label: t.reports.country, text: countryName },
    { key: 'currency', label: t.reports.currency },
    { key: 'category', label: t.reports.product, text: (v) => label('productCategory', v) },
  ], filters, setMany);

  const filterArea = (
    <div>
      <PeriodPicker filters={filters} setMany={setMany} />
      <FilterPanel count={filterCount} chips={chips} onClear={clearKeys(MISSED_FILTER_KEYS, setMany)} total={first ? total : null}>
      <div className="filters">
        <SelectFilter name="status" text={t.reports.status} filters={filters} setValue={setValue}
          options={[{ value: 'LOST', label: enums.quoteStatus.LOST }, { value: 'EXPIRED', label: enums.quoteStatus.EXPIRED }]} />
        <SelectFilter name="reason" text={t.reports.reason} filters={filters} setValue={setValue} options={optsFromCodes(fo?.reasons, 'lostReason', filters.reason)} />
        <SelectFilter name="competitor" text={t.reports.competitorFilter} filters={filters} setValue={setValue} options={optsFromCodes(fo?.competitorOrigins, 'competitorOrigin', filters.competitor)} />
        {manager && (
          <SelectFilter name="repId" text={t.reports.rep} filters={filters} setValue={setValue}
            options={(fo?.reps || []).map((r) => ({ value: r.repId, label: r.repName }))} placeholder={t.reports.allReps} />
        )}
        <SelectFilter name="country" text={t.reports.country} filters={filters} setValue={setValue}
          options={(fo?.countries || (filters.country ? [filters.country] : [])).map((c) => ({ value: c, label: countryName(c) }))} />
        <SelectFilter name="currency" text={t.reports.currency} filters={filters} setValue={setValue} options={optsOf('currency')} />
        <SelectFilter name="category" text={t.reports.product} filters={filters} setValue={setValue} options={optsOf('productCategory')} />
      </div>
      </FilterPanel>
    </div>
  );

  return (
    <ReportPage
      title={t.reports.cards.missed.title}
      question={t.reports.cards.missed.q}
      filterArea={filterArea}
      actions={<CsvButton path="/reports/missed" params={apiParams} fileName="missed.csv" />}
    >
      {query.isPending && <Loading rows={5} tall />}
      {query.isError && !first && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {s && (
        <>
          <BigNumbers>
            <BigNumber label={t.reports.missedCount} value={formatNumber(s.missed.count)} sub={t.reports.missedSub(s.lost.count, s.expired.count)} />
            <BigNumber label={t.reports.missedTons} value={figTons(s.missed)} />
            <BigNumber label={t.reports.missedValue} lines={missedLines.length ? missedLines : formatMoneyList(s.missed.value)} />
            <BigNumber label={t.reports.recoverable} value={formatNumber(s.recoverable)} sub={t.reports.recoverableSub} />
          </BigNumbers>
          <p className="small">{t.reports.missedLine(s.withoutFollowUp, s.expiredNotClosed, s.requoted)}</p>
          {rows.length === 0 ? (
            <Card as="div"><EmptyState>{t.states.emptyPeriod}</EmptyState></Card>
          ) : (
            <>
              <Card title={t.reports.whyLost}>
                {noReason && (
                  // "Neden girilmedi" is a data-entry gap, not a loss reason (F15): an amber call to action, not a bar.
                  <div className="banner warn" role="note">
                    <div className="grow">
                      <strong>{t.reports.noReasonCta(noReason.count)}</strong>
                      <div className="small">{t.reports.noReasonHint}</div>
                    </div>
                  </div>
                )}
                <BarList
                  tone="missed"
                  limit={7}
                  noun={t.charts.reasonNoun}
                  ariaLabel={t.charts.reasons}
                  items={reasonRows.map((r) => ({
                    key: r.reason,
                    label: label('lostReason', r.reason),
                    sub: r.ourSide ? t.reports.ourSide : undefined,
                    value: r.tons?.tons ?? '0',
                    display: `${figTons(r)} · ${formatNumber(r.count)} ${t.charts.teams}`,
                  }))}
                />
              </Card>
              {months.months && months.months.length > 0 && (
                <Card title={t.charts.wonVsMissed}>
                  <MonthColumns months={months.months} ariaLabel={t.charts.wonVsMissed} />
                </Card>
              )}
              <SortControls sortState={sortState} keys={MISSED_SORTS} labels={MISSED_LABELS} filters={filters} />
              <RangeLine page={paging.page} size={paging.size} total={total} />
              <ListBox id="missed-list" label={t.reports.cards.missed.title} busy={query.isPlaceholderData}>
              <ReportTable
                kind="quote"
                label={t.reports.cards.missed.title}
                rows={rows}
                idOf={(r) => r.quoteId}
                columns={missedColumns({ manager })}
                sortState={sortState}
                phoneCard={missedCard}
                rowActions={(r) => (r.status === 'EXPIRED' && r.repId === user.id ? <Button small variant="danger" onClick={() => setClosing(r.quoteId)}>{t.reports.closeLost}</Button> : null)}
              />
              </ListBox>
              <Pagination page={paging.page} size={paging.size} total={total} onPage={paging.setPage} onSize={paging.setSize} label={t.reports.cards.missed.title} listId="missed-list" />
            </>
          )}
        </>
      )}
      {closing && <FollowUpSheet quoteId={closing} mode="closeLost" onClose={() => setClosing(null)} onDone={() => { setClosing(null); query.refetch(); }} />}
    </ReportPage>
  );
}

/** S13. Kazanılan satışlar. */
export function Won() {
  const { filters, params, setValue, setMany, manager } = useReportFilters();
  const sortState = useSort(filters, setMany);
  const apiParams = {
    ...params,
    granularity: 'MONTH',
    country: filters.country,
    category: filters.category,
    currency: filters.currency,
    incoterm: filters.incoterm,
    partialOnly: filters.partialOnly === '1' ? true : undefined,
    ...sortState.apiParams,
  };
  const reps = useRepOptions(manager);
  const paging = usePaging(filters, setMany, 50);
  const query = usePagedReport('/reports/won', 'won', apiParams, paging);
  const first = query.data;
  const rows = first?.list.items || [];
  const total = first?.list.totalItems ?? 0;
  const s = first?.summary;
  const months = useMonthlyTons({ ...params, country: filters.country, category: filters.category }, spansMonths(params));

  const wonCount = WON_FILTER_KEYS.filter((k) => filters[k]).length;
  const wonChips = chipsFor([
    { key: 'repId', label: t.reports.rep, text: (v) => (reps.data || []).find((r) => r.id === v)?.fullName || v },
    { key: 'country', label: t.reports.country, text: countryName },
    { key: 'currency', label: t.reports.currency },
    { key: 'incoterm', label: t.reports.incoterm },
    { key: 'category', label: t.reports.product, text: (v) => label('productCategory', v) },
    { key: 'partialOnly', label: t.reports.partialOnly, text: () => t.common.yes },
  ], filters, setMany);

  const filterArea = (
    <div>
      <PeriodPicker filters={filters} setMany={setMany} />
      <FilterPanel count={wonCount} chips={wonChips} onClear={clearKeys(WON_FILTER_KEYS, setMany)} total={first ? total : null}>
      <div className="filters">
        {manager && <RepPicker value={filters.repId} onChange={(v) => setValue('repId', v)} />}
        <SelectFilter name="country" text={t.reports.country} filters={filters} setValue={setValue} options={SELECT_COUNTRIES} />
        <SelectFilter name="currency" text={t.reports.currency} filters={filters} setValue={setValue} options={optsOf('currency')} />
        <SelectFilter name="incoterm" text={t.reports.incoterm} filters={filters} setValue={setValue}
          options={['EXW', 'FCA', 'FOB', 'CFR', 'CIF', 'CPT', 'CIP', 'DAP', 'DPU', 'DDP'].map((x) => ({ value: x, label: x }))} />
        <SelectFilter name="category" text={t.reports.product} filters={filters} setValue={setValue} options={optsOf('productCategory')} />
      </div>
      <Checkbox label={t.reports.partialOnly} checked={filters.partialOnly === '1'} onChange={(v) => setValue('partialOnly', v ? '1' : '')} />
      </FilterPanel>
    </div>
  );

  return (
    <ReportPage
      title={t.reports.cards.won.title}
      question={t.reports.cards.won.q}
      filterArea={filterArea}
      actions={<CsvButton path="/reports/won" params={apiParams} fileName="won.csv" />}
    >
      {query.isPending && <Loading rows={5} tall />}
      {query.isError && !first && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {s && (
        <>
          <BigNumbers>
            <BigNumber label={t.reports.wonCount} value={formatNumber(s.won.count)} />
            <BigNumber label={t.reports.wonTons} value={figTons(s.won)} />
            <BigNumber label={t.reports.wonValue} lines={formatMoneyList(s.won.value)} />
            <BigNumber label={t.reports.confirmed} value={figTons(s.confirmed)} sub={t.reports.n(s.confirmed.count)} />
          </BigNumbers>
          {s.autoClosed?.count > 0 && <p className="small">{t.reports.autoClosedLine(s.autoClosed.count, figTons(s.autoClosed))}</p>}
          <p className="small">{t.reports.wonLine(s.partialWinCount, figTons(s.partialShortfall), s.cancelled.count)}</p>
          {rows.length === 0 ? (
            <Card as="div"><EmptyState>{t.states.emptyPeriod}</EmptyState></Card>
          ) : (
            <>
              {months.months && months.months.length > 0 && (
                <Card title={t.charts.wonVsMissed}>
                  <MonthColumns months={months.months} ariaLabel={t.charts.wonVsMissed} />
                </Card>
              )}
              <Card title={t.charts.byCountry}>
                <BarList
                  tone="won"
                  limit={7}
                  noun={t.charts.countryNoun}
                  ariaLabel={t.charts.byCountry}
                  items={first.countries.map((c) => ({ key: c.country, label: countryName(c.country), value: c.figures.tons.tons, display: figTons(c.figures) }))}
                />
              </Card>
              <Card title={t.reports.avgPrice}>
                <table className="tbl"><tbody>
                  {first.pricePerTon.map((p) => (
                    <tr key={`${p.productCategory}-${p.currency}`}>
                      <td className="c1">{label('productCategory', p.productCategory)}</td>
                      <td className="c2 rt num">{formatPricePerTon(p.pricePerTon, p.currency)}</td>
                      <td className="cm small">{t.reports.n(p.n)}</td>
                    </tr>
                  ))}
                </tbody></table>
              </Card>
              <SortControls sortState={sortState} keys={WON_SORTS} labels={WON_LABELS} filters={filters} />
              <RangeLine page={paging.page} size={paging.size} total={total} />
              <ListBox id="won-list" label={t.reports.cards.won.title} busy={query.isPlaceholderData}>
              <ReportTable kind="quote" label={t.reports.cards.won.title} rows={rows} idOf={(r) => r.quoteId} columns={wonColumns({ manager })} sortState={sortState} phoneCard={wonCard} />
              </ListBox>
              <Pagination page={paging.page} size={paging.size} total={total} onPage={paging.setPage} onSize={paging.setSize} label={t.reports.cards.won.title} listId="won-list" />
            </>
          )}
        </>
      )}
    </ReportPage>
  );
}
