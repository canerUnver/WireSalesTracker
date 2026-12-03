import { Link, useParams } from 'react-router-dom';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { get } from '../lib/api.js';
import { useAuth, isManager } from '../lib/auth.jsx';
import { quotePageSchema, parse } from '../lib/schemas.js';
import { t } from '../i18n/tr.js';
import { formatTons } from '../lib/format.js';
import { Card, EmptyState, ErrorState, Kpi, Loading, PageHeader } from '../components/ui.jsx';
import { QuoteDrawer } from '../components/RecordDrawers.jsx';
import DataTable from '../components/DataTable.jsx';
import { QuotePhoneCard, quoteColumns } from '../components/QuoteTable.jsx';
import Pagination, { RangeLine } from '../components/Pagination.jsx';
import { ListBox } from '../components/ListParts.jsx';
import { useIsPhone, useOpenParam, usePaging } from '../lib/hooks.js';
import { MoneyLines, WinRate } from '../components/fmt.jsx';
import { PeriodPicker, useReportFilters } from './reports/common.jsx';

const OPEN_STATUSES = ['DRAFT', 'SENT', 'NEGOTIATING'];
const figTons = (f) => formatTons(f?.tons?.tons, { incomplete: f?.tons?.incomplete > 0 });

/**
 * Rep page `/reps/:repId`: the rep's figures for the chosen period, open quotes and links to the pre-filtered missed
 * and won reports. A rep may only open their own page; the backend answers 403 for others anyway.
 * Open quotes: own page -> /quotes/my-open; a manager looking at another rep -> /quotes/team?ownerId= and the open
 * statuses are asked for directly (the team endpoint takes a status list since BE-03). Paged, 20 per page (Q63).
 */
export default function RepPage() {
  const { repId } = useParams();
  const { user } = useAuth();
  const manager = isManager(user);
  const own = repId === user.id;
  const allowed = manager || own;
  const { filters, params, setMany } = useReportFilters();
  const apiParams = { ...params, granularity: 'MONTH', repId };
  const paging = usePaging(filters, setMany, 20);
  const phone = useIsPhone();
  const { openId, open: openRecord, close } = useOpenParam();

  const perf = useQuery({
    queryKey: ['report', 'rep-page', apiParams],
    queryFn: () => get('/reports/rep-performance', apiParams),
    enabled: allowed,
  });
  const open = useQuery({
    queryKey: ['rep-page', 'open-quotes', repId, own, paging.page, paging.size],
    placeholderData: keepPreviousData,
    queryFn: async () => {
      const common = { page: paging.apiPage, size: paging.size };
      if (own) return parse(quotePageSchema, await get('/quotes/my-open', common));
      return parse(quotePageSchema, await get('/quotes/team', { ...common, ownerId: repId, status: OPEN_STATUSES }));
    },
    enabled: allowed,
  });

  if (!allowed) {
    return (
      <div>
        <PageHeader title={t.repPage.sub} />
        <EmptyState>{t.errors.FORBIDDEN}</EmptyState>
      </div>
    );
  }

  const openList = open.data?.items;
  const row = perf.data?.reps?.find((r) => r.repId === repId) || perf.data?.reps?.[0];
  const name = row?.repName || (own ? user.fullName : '');
  const o = row?.overall;

  // Same period in the linked reports.
  const link = (path) => {
    const q = new URLSearchParams({ repId, period: filters.period });
    if (filters.period === 'custom') {
      if (filters.from) q.set('from', filters.from);
      if (filters.to) q.set('to', filters.to);
    }
    return `${path}?${q.toString()}`;
  };

  return (
    <div className={openId && !phone ? 'has-drawer' : undefined}>
      {openId && !phone && <QuoteDrawer id={openId} ids={(openList || []).map((x) => x.id)} onOpen={openRecord} onClose={() => close(openId)} />}
      <PageHeader title={name || t.repPage.sub} sub={name ? t.repPage.sub : undefined} />
      <PeriodPicker filters={filters} setMany={setMany} />
      <div className="row-btns" style={{ marginBottom: 12 }}>
        <Link className="btn secondary" to={link('/reports/missed')}>{t.repPage.missedLink}</Link>
        <Link className="btn secondary" to={link('/reports/won')}>{t.repPage.wonLink}</Link>
      </div>

      {perf.isPending && <Loading rows={3} tall />}
      {perf.isError && <ErrorState error={perf.error} onRetry={() => perf.refetch()} />}
      {perf.data && !o && <EmptyState>{t.states.emptyPeriod}</EmptyState>}
      {o && (
        <>
          <div className="kpis">
            <Kpi label={t.reports.repSent} value={o.sent.count} sub={figTons(o.sent)} />
            <Kpi tone="blue" label={t.reports.repWon} value={o.won.count} sub={figTons(o.won)} />
            <Kpi tone="red" label={t.reports.repMissed} value={o.missed.missed.count} sub={figTons(o.missed.missed)} />
            <Kpi label={t.reports.winRate} value={<WinRate value={o.rates.winRate} />} />
            <Kpi label={t.reports.repFollowUps} value={o.followUpsLogged} />
          </div>
          <Card title={t.reports.wonValue}>
            <MoneyLines list={o.won.value} />
            {o.won.value?.length > 1 && <p className="small">{t.common.currencyNote}</p>}
          </Card>
        </>
      )}

      <Card title={t.repPage.openQuotes} count={open.data?.totalItems}>
        {open.isPending && <Loading rows={3} />}
        {open.isError && <ErrorState error={open.error} onRetry={() => open.refetch()} />}
        {open.data && open.data.items.length === 0 && <p className="small">{t.repPage.noOpenQuotes}</p>}
        <RangeLine page={paging.page} size={paging.size} total={open.data?.totalItems ?? 0} />
        <ListBox id="rep-open-quotes" label={t.repPage.openQuotes} busy={open.isPlaceholderData}>
          {open.data && open.data.items.length > 0 && (
            <DataTable
              label={t.repPage.openQuotes}
              columns={quoteColumns({ manager: false })}
              rows={open.data.items}
              rowHref={(q) => `/quotes/${q.id}`}
              onRowOpen={(q) => openRecord(q.id)}
              selectedId={openId}
              phoneCard={(q) => <QuotePhoneCard q={q} />}
            />
          )}
        </ListBox>
        <Pagination page={paging.page} size={paging.size} total={open.data?.totalItems ?? 0} onPage={paging.setPage} label={t.repPage.openQuotes} listId="rep-open-quotes" />
      </Card>
    </div>
  );
}
