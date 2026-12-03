import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { usePaging } from '../../lib/hooks.js';
import Pagination, { RangeLine } from '../../components/Pagination.jsx';
import { FilterPanel, ListBox, chipsFor } from '../../components/ListParts.jsx';
import { get } from '../../lib/api.js';
import { COUNTRY_OPTIONS } from '../../i18n/countries.js';
import { enums, label, t } from '../../i18n/tr.js';
import { countryName, formatDate, formatMoneyList, formatFollowUpPercent, formatFollowUpRatio, formatNumber, formatPercent, formatTons } from '../../lib/format.js';
import { Card, ChipGroup, EmptyState, ErrorState, Field, Loading, Select } from '../../components/ui.jsx';
import BarList from '../../components/charts/BarList.jsx';
import BigNumber, { BigNumbers } from '../../components/charts/BigNumber.jsx';
import ReportTable from '../../components/ReportTable.jsx';
import { radarCard, radarColumns } from './recordColumns.jsx';
import { CsvButton, PeriodPicker, RepLink, RepPicker, ReportPage, SortPhone, optsOf, useReportFilters, useSort } from './common.jsx';

const COUNTRIES = COUNTRY_OPTIONS.map((c) => ({ value: c.code, label: c.name }));
const sel = (filters, setValue, name, text, options) => (
  <Field label={text} key={name} render={(p) => <Select {...p} options={options} value={filters[name] || ''} onChange={(v) => setValue(name, v)} placeholder={t.reports.allOption} />} />
);

/** S16. Açık teklifler (snapshot). Each tile opens the quotes list (the report has no list of its own, gap G9). */
export function Pipeline() {
  const { filters, setValue, manager } = useReportFilters({}, { period: false });
  const params = { ownerId: manager ? filters.repId : undefined, countryCode: filters.countryCode, productCategory: filters.productCategory, currency: filters.currency };
  const query = useQuery({ queryKey: ['report', 'pipeline', params], queryFn: () => get('/reports/open-pipeline', params) });
  const d = query.data;
  return (
    <ReportPage
      title={t.reports.cards.pipeline.title}
      question={d ? t.reports.asOf(formatDate(d.asOf)) : t.reports.cards.pipeline.q}
      filterArea={
        <div className="filters">
          {manager && <RepPicker value={filters.repId} onChange={(v) => setValue('repId', v)} />}
          {sel(filters, setValue, 'countryCode', t.reports.country, COUNTRIES)}
          {sel(filters, setValue, 'productCategory', t.reports.product, optsOf('productCategory'))}
          {sel(filters, setValue, 'currency', t.reports.currency, optsOf('currency'))}
        </div>
      }
    >
      {query.isPending && <Loading rows={4} tall />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {d && (
        <>
          <BigNumbers>
            <BigNumber to="/quotes" label={t.reports.openCountKpi} value={formatNumber(d.openCount)} sub={t.reports.openCountSub(d.countByStatus?.SENT ?? 0, d.countByStatus?.NEGOTIATING ?? 0)} />
            <BigNumber to="/quotes" label={t.reports.openTons} value={formatTons(d.openTons, { incomplete: d.tonsIncomplete })} sub={d.tonsIncomplete ? t.common.tonsIncomplete : undefined} />
            <BigNumber to="/quotes?view=due" label={t.reports.followUpOverdue} value={formatNumber(d.followUpOverdueCount)} signal={d.followUpOverdueCount > 0 ? 'bad' : undefined} />
            <BigNumber to="/quotes?view=expiring" label={t.reports.expiringSoon3} value={formatNumber(d.expiringSoonCount)} signal={d.expiringSoonCount > 0 ? 'attention' : undefined} />
            <BigNumber to="/quotes" label={t.reports.openValue} lines={formatMoneyList(d.openValue)} />
            <BigNumber to="/quotes" label={t.reports.freightExpiredKpi} value={formatNumber(d.freightExpiredCount)} />
          </BigNumbers>
          <Card title={t.charts.byProduct}>
            <BarList
              ariaLabel={t.charts.byProduct}
              items={d.tonsByCategory.map((c) => ({ key: c.productCategory, label: label('productCategory', c.productCategory), value: c.tons, display: formatTons(c.tons, { incomplete: c.tonsIncomplete }) }))}
            />
          </Card>
          <Card title={t.charts.age}>
            <BarList
              sort="none"
              ariaLabel={t.charts.age}
              items={Object.keys(t.reports.age).map((k) => ({ key: k, label: t.reports.age[k], value: d.ageBuckets[k] ?? 0, display: `${formatNumber(d.ageBuckets[k] ?? 0)} ${t.charts.teams}` }))}
            />
          </Card>
          <p className="foot">{t.reports.draftsNotCounted(d.draftCount)}</p>
        </>
      )}
    </ReportPage>
  );
}

/** S17. Takip disiplini. */
export function FollowUpDiscipline() {
  const { filters, params, setValue, setMany, manager } = useReportFilters();
  const apiParams = { ...params, granularity: 'DAY' };
  const query = useQuery({ queryKey: ['report', 'follow-up', apiParams], queryFn: () => get('/reports/follow-up', apiParams) });
  const d = query.data;
  return (
    <ReportPage
      title={t.reports.cards.followUp.title}
      question={t.reports.cards.followUp.q}
      filterArea={
        <div>
          <PeriodPicker filters={filters} setMany={setMany} />
          {manager && <RepPicker value={filters.repId} onChange={(v) => setValue('repId', v)} />}
        </div>
      }
    >
      {query.isPending && <Loading rows={4} tall />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {d && d.reps.length === 0 && <EmptyState>{t.states.emptyPeriod}</EmptyState>}
      {d && d.reps.length > 0 && manager && (
        <Card title={t.charts.overdueNow}>
          <BarList
            ariaLabel={t.charts.overdueNow}
            items={d.reps.map((r) => ({ key: r.repId, label: r.active ? r.repName : `${r.repName} ${t.common.inactiveSuffix}`, value: r.overdueNow.count, display: `${formatNumber(r.overdueNow.count)} ${t.charts.teams}`, href: `/reps/${r.repId}` }))}
          />
        </Card>
      )}
      {d && d.reps.length > 0 && (
        <Card as="div" className="tbl-wrap">
          <table className="tbl">
            <thead>
              <tr>
                <th>{t.reports.rep}</th><th>{t.reports.overdueNow}</th><th>{t.reports.loggedFollowUps}</th><th>{t.reports.firstFollowUp}</th>
                <th>{t.reports.expiredNoContact}</th><th>{t.reports.perDecided}</th>
              </tr>
            </thead>
            <tbody>
              {d.reps.map((r) => (
                <tr key={r.repId}>
                  <td className="c1"><RepLink repId={r.repId}>{r.active ? r.repName : `${r.repName} ${t.common.inactiveSuffix}`}</RepLink></td>
                  <td className="cm"><span className={r.overdueNow.count > 0 ? 'red' : undefined}>{formatNumber(r.overdueNow.count)}</span>{r.overdueNow.medianDaysOverdue != null && <span className="small"> ({t.reports.avgDays(formatNumber(r.overdueNow.medianDaysOverdue, 0))})</span>}</td>
                  <td className="cm">
                    {formatNumber(r.followUpsLogged.total)}
                    <div className="small">{Object.entries(r.followUpsLogged.byChannel || {}).map(([k, v]) => `${label('channel', k)} ${formatNumber(v)}`).join(' · ')}</div>
                  </td>
                  <td className="cm num">{r.medianBusinessDaysToFirstFollowUp.median != null ? `${formatNumber(r.medianBusinessDaysToFirstFollowUp.median, 1)} (${t.reports.n(r.medianBusinessDaysToFirstFollowUp.n)})` : '—'}</td>
                  <td className="cm">
                    <span className={r.expiredWithoutContact.count > 0 ? 'red' : undefined}>
                      {r.expiredWithoutContact.count > 0 && <span aria-hidden="true">▲ </span>}
                      {formatNumber(r.expiredWithoutContact.count)} / {formatNumber(r.expiredWithoutContact.expired)}
                    </span>
                    {/* BE-10: the ratio is preferred; the old percentage points stay as a fallback. */}
                    {r.expiredWithoutContact.ratio != null ? <span className="small"> {formatFollowUpRatio(r.expiredWithoutContact.ratio)}</span>
                      : r.expiredWithoutContact.percent != null && <span className="small"> {formatFollowUpPercent(r.expiredWithoutContact.percent)}</span>}
                  </td>
                  <td className="cm num">{r.followUpsPerDecidedQuote != null ? formatNumber(r.followUpsPerDecidedQuote, 1) : '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}
    </ReportPage>
  );
}

/** S18. Tekrar sipariş radarı (snapshot). The count chips also filter the list. */
export function Reorder() {
  const { filters, setValue, setMany, manager } = useReportFilters({}, { period: false });
  const status = filters.status || '';
  // Status chip, sort and paging are answered by the server (BE-07); the counts cover the whole scope.
  const sortState = useSort(filters, setMany, { sort: '', descFirst: ['lastWonAt', 'wonTons12m'] });
  const paging = usePaging(filters, setMany, 50);
  const params = { repId: manager ? filters.repId : undefined, country: filters.country, segment: filters.segment, category: filters.category, status: status || undefined, ...sortState.apiParams };
  const query = useQuery({
    queryKey: ['report', 'reorder', params, paging.page, paging.size],
    placeholderData: keepPreviousData,
    queryFn: () => get('/reports/reorder-radar', { ...params, page: paging.apiPage, size: paging.size }),
  });
  const d = query.data;
  const items = d?.items || [];
  const total = d?.totalItems ?? 0;
  const keys = ['country', 'segment', 'category', 'repId'];
  const chipsList = chipsFor([
    { key: 'repId', label: t.reports.rep },
    { key: 'country', label: t.reports.country, text: countryName },
    { key: 'segment', label: t.reports.segment, text: (v) => label('segment', v) },
    { key: 'category', label: t.reports.product, text: (v) => label('productCategory', v) },
  ], filters, setMany);
  const chips = [{ value: '', label: t.common.all }, ...Object.keys(enums.radarStatus).map((k) => ({ value: k, label: `${enums.radarStatus[k]} (${d?.counts?.[k] ?? 0})` }))];
  return (
    <ReportPage
      title={t.reports.cards.reorder.title}
      question={d ? t.reports.asOf(formatDate(d.asOf)) : t.reports.cards.reorder.q}
      actions={<CsvButton path="/reports/reorder-radar" params={params} fileName="reorder-radar.csv" />}
      filterArea={
        <div>
          <FilterPanel count={keys.filter((k) => filters[k]).length} chips={chipsList} onClear={() => setMany(Object.fromEntries(keys.map((k) => [k, ''])))} total={d ? total : null}>
            <div className="filters">
              {manager && <RepPicker value={filters.repId} onChange={(v) => setValue('repId', v)} />}
              {sel(filters, setValue, 'country', t.reports.country, COUNTRIES)}
              {sel(filters, setValue, 'segment', t.reports.segment, optsOf('segment'))}
              {sel(filters, setValue, 'category', t.reports.product, optsOf('productCategory'))}
            </div>
          </FilterPanel>
          <ChipGroup scroll ariaLabel={t.reports.status} options={chips} value={status} onChange={(v) => setValue('status', v)} />
        </div>
      }
    >
      {query.isPending && <Loading rows={5} />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {d && (
        <>
          <p>{t.reports.repeatRate(d.repeatRate.rate == null ? t.common.dash : formatPercent(d.repeatRate.rate), d.repeatRate.repeatCustomers, d.repeatRate.customersWithWin)}</p>
          {items.length === 0 ? (
            <Card as="div"><EmptyState>{t.reports.reorderEmpty}</EmptyState></Card>
          ) : (
            <>
            <SortPhone sortState={sortState} placeholder={t.reports.defaultOrder} options={[
              { value: 'customer', label: t.reports.customer }, { value: 'lastWonAt', label: t.reports.lastOrder },
              { value: 'expectedNextOrder', label: t.reports.expectedNext }, { value: 'wonTons12m', label: t.reports.last12 },
            ]} />
            <RangeLine page={paging.page} size={paging.size} total={total} />
            <ListBox id="reorder-list" label={t.reports.cards.reorder.title} busy={query.isPlaceholderData}>
            <ReportTable kind="customer" label={t.reports.cards.reorder.title} rows={items} idOf={(r) => r.customerId} columns={radarColumns({ manager })} sortState={sortState} phoneCard={radarCard} />
            
</ListBox>
            <Pagination page={paging.page} size={paging.size} total={total} onPage={paging.setPage} onSize={paging.setSize} label={t.reports.cards.reorder.title} listId="reorder-list" />
            </>
          )}
        </>
      )}
    </ReportPage>
  );
}
