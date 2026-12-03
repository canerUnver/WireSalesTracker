import { Link } from 'react-router-dom';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { get } from '../../lib/api.js';
import { usePaging } from '../../lib/hooks.js';
import { t } from '../../i18n/tr.js';
import { formatNumber, formatPercent } from '../../lib/format.js';
import { Card, EmptyState, ErrorState, Loading } from '../../components/ui.jsx';
import BigNumber, { BigNumbers } from '../../components/charts/BigNumber.jsx';
import Pagination, { RangeLine } from '../../components/Pagination.jsx';
import { ListBox } from '../../components/ListParts.jsx';
import ReportTable from '../../components/ReportTable.jsx';
import { orderCard, orderColumns } from './recordColumns.jsx';
import { CsvButton, PeriodPicker, RepPicker, ReportPage, SortPhone, useReportFilters, useSort } from './common.jsx';

const SORTS = ['wonAt', 'customer', 'rep', 'missing', 'days', 'tons', 'value', 'piNo'];
const LABELS = {
  wonAt: t.reports.ordWon, customer: t.reports.customer, rep: t.reports.repCol, missing: t.reports.ordMissing,
  days: t.reports.ordDays, tons: t.reports.tons, value: t.reports.amount, piNo: t.reports.ordPi,
};

/**
 * "Kesinleşmeyi bekleyen siparişler" (R23, BE-11): the full list behind Bugün's "Tümünü gör". Table with server sort and
 * numbered pages on desktop, cards on a phone, CSV of the whole sorted list. Period on the win date (default: this year).
 */
export default function Orders() {
  const { filters, params, setValue, setMany, manager } = useReportFilters({ period: 'year' });
  const sortState = useSort(filters, setMany, { sort: 'wonAt', dir: 'asc', descFirst: ['days', 'tons', 'value'] });
  const paging = usePaging(filters, setMany, 50);
  const apiParams = { ...params, granularity: 'MONTH', ...sortState.apiParams };
  const query = useQuery({
    queryKey: ['report', 'orders', apiParams, paging.page, paging.size],
    placeholderData: keepPreviousData,
    queryFn: () => get('/reports/order-confirmation', { ...apiParams, page: paging.apiPage, size: paging.size }),
  });
  const d = query.data;
  const rows = d?.awaiting || [];
  const total = d?.awaitingTotalItems ?? 0;
  const o = d?.overall;

  const filterArea = (
    <div>
      <PeriodPicker filters={filters} setMany={setMany} />
      {manager && (
        <div className="filters">
          <RepPicker value={filters.repId} onChange={(v) => setValue('repId', v)} />
        </div>
      )}
    </div>
  );

  return (
    <ReportPage
      title={t.reports.cards.orders.title}
      question={t.reports.cards.orders.q}
      filterArea={filterArea}
      actions={<CsvButton path="/reports/order-confirmation" params={apiParams} fileName="awaiting-confirmation.csv" />}
    >
      {query.isPending && <Loading rows={5} tall />}
      {query.isError && !d && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {d && (
        <>
          <BigNumbers>
            <BigNumber label={t.reports.ordAwaiting} value={formatNumber(total)} signal={total > 0 ? 'attention' : undefined} />
            <BigNumber label={t.reports.wonCount} value={formatNumber(o ? o.won.count : 0)} />
            <BigNumber label={t.reports.confirmed} value={formatNumber(o ? o.confirmed.count : 0)} />
            {o?.confirmedShare != null && <BigNumber label={t.charts.confirmShare} value={formatPercent(o.confirmedShare)} />}
            <BigNumber label={t.reports.ordCancelled} value={formatNumber(o ? o.cancelled.count : 0)} />
          </BigNumbers>
          {rows.length === 0 ? (
            <Card as="div"><EmptyState>{t.reports.ordEmpty}</EmptyState></Card>
          ) : (
            <>
              <SortPhone sortState={sortState} options={SORTS.map((k) => ({ value: k, label: LABELS[k] }))} />
              <RangeLine page={paging.page} size={paging.size} total={total} />
              <ListBox id="orders-list" label={t.reports.cards.orders.title} busy={query.isPlaceholderData}>
                <ReportTable
                  kind="quote"
                  label={t.reports.cards.orders.title}
                  rows={rows}
                  idOf={(r) => r.quoteId}
                  columns={orderColumns({ manager })}
                  sortState={sortState}
                  phoneCard={orderCard}
                  rowActions={(r) => <Link className="btn sm secondary" to={`/quotes/${r.quoteId}#siparis`}>{t.today.enterOrder}</Link>}
                />
              
</ListBox>
              <Pagination page={paging.page} size={paging.size} total={total} onPage={paging.setPage} onSize={paging.setSize} label={t.reports.cards.orders.title} listId="orders-list" />
            </>
          )}
        </>
      )}
    </ReportPage>
  );
}
