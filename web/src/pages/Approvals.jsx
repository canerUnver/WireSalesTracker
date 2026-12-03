import { useEffect, useState } from 'react';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { get } from '../lib/api.js';
import { approvalListSchema, parse } from '../lib/schemas.js';
import { t } from '../i18n/tr.js';
import { COUNTRY_OPTIONS } from '../i18n/countries.js';
import { countryName, currencyLabel, formatDateTime, formatMoney, formatNumber, formatPct, formatQuoteNo, formatTons, waitingText } from '../lib/format.js';
import { Button, EmptyState, ErrorState, Field, PageHeader, Select } from '../components/ui.jsx';
import Drawer from '../components/Drawer.jsx';
import { Sheet } from '../components/Sheet.jsx';
import { ApprovalActions, ApprovalBody } from '../components/ApprovalPreview.jsx';
import Pagination, { rangeText } from '../components/Pagination.jsx';
import { ListBox } from '../components/ListParts.jsx';
import ListToolbar from '../components/ListToolbar.jsx';
import DataTable, { TableSkeleton } from '../components/DataTable.jsx';
import { SortPhone, useSort } from './reports/common.jsx';
import { useDebounced, useIsPhone, useOpenParam, usePaging, useRepOptions, useUrlFilters } from '../lib/hooks.js';
import { APPROVAL_VIEWS } from '../lib/views.js';

const STATUS_TO_VIEW = { PENDING: 'pending', APPROVED: 'approved', REJECTED: 'rejected' };
// Server sort keys (BE-18). A queue starts with the oldest request; decided tabs with the newest decision.
const DESC_FIRST = ['total', 'tons', 'maxDiscount', 'decidedAt'];
const DEFAULT_SORT = { pending: { sort: 'createdAt', dir: 'asc' }, approved: { sort: 'decidedAt', dir: 'desc' }, rejected: { sort: 'decidedAt', dir: 'desc' } };

/** "32 EUR/t" (whole money per ton: managers think in money per ton). */
const perTon = (value, currency) => `${formatNumber(value, 0)} ${currencyLabel(currency)}/t`;

/** Second line of the customer cell: terms and the customer's won tons of the last 12 months (both optional for an older backend). */
function customerLine(a) {
  const terms = [a.paymentTerms, a.incoterm].filter(Boolean).join(' · ');
  const history = a.customerWonTons12m == null ? '' : Number(a.customerWonTons12m) > 0 ? t.approvals.history12(formatTons(a.customerWonTons12m, { decimals: 0 })) : t.approvals.newCustomer;
  return [terms, history].filter(Boolean).join(' · ');
}

/**
 * S19. Fiyat onayları (manager only: the route is guarded in App.jsx). List pattern with the views Bekleyen / Onaylanan /
 * Reddedilen, server-side sort, search, rep and country filters (BE-18); view, filters, sort and page live in the URL.
 * A row opens the approval in the side panel (a full-screen sheet on a phone), where it is approved or rejected with the
 * existing decision sheet. The old `?status=` link still works.
 * Assumption (spec C1/assumptions): "Ödeme · Teslim" sits under the customer name (second line) so the seven columns
 * fit at 1440 px; the decided tabs show the decider under the decision date.
 */
export default function Approvals() {
  const [filters, setValue, setMany] = useUrlFilters({});
  const [text, setText] = useState(filters.q || '');
  const q = useDebounced(text.trim(), 300);
  const phone = useIsPhone();
  const reps = useRepOptions(true);
  const { openId, open, close } = useOpenParam();
  const view = APPROVAL_VIEWS[filters.view] ? filters.view : STATUS_TO_VIEW[filters.status] || 'pending';
  const status = APPROVAL_VIEWS[view];
  const pending = status === 'PENDING';
  const sortState = useSort(filters, setMany, { ...DEFAULT_SORT[view], descFirst: DESC_FIRST });
  const paging = usePaging(filters, setMany, 20);
  const query = useQuery({
    queryKey: ['approvals', status, paging.page, paging.size, q, filters.repId || '', filters.country || '', sortState.sort, sortState.dir],
    placeholderData: keepPreviousData,
    queryFn: async () =>
      parse(
        approvalListSchema,
        await get('/price-approvals', {
          status,
          page: paging.apiPage,
          size: paging.size,
          q: q || undefined,
          repId: filters.repId || undefined,
          country: filters.country || undefined,
          sort: `${sortState.sort},${sortState.dir}`,
        }),
      ),
  });
  const items = query.data?.items || [];
  const total = query.data?.totalItems ?? 0;
  const index = items.findIndex((a) => a.id === openId);
  const current = index >= 0 ? items[index] : null;

  // A shared link may point at an approval that is not on this page (or was decided): close the panel.
  useEffect(() => {
    if (openId && query.isSuccess && !query.isPlaceholderData && !current) open('');
  }, [openId, query.isSuccess, query.isPlaceholderData, current]);

  const decided = () => {
    // The row leaves the list: show the next one, else the previous one, else close.
    const next = items[index + 1] || items[index - 1];
    open(next ? next.id : '');
  };

  const count = ['q', 'repId', 'country'].filter((k) => filters[k]).length;
  const clearFilters = () => {
    setText('');
    setMany({ q: '', repId: '', country: '' });
  };
  const changeView = (v) => setMany({ view: v === 'pending' ? '' : v, status: '', open: '', sort: '', dir: '' });
  const repName = (id) => (reps.data || []).find((r) => r.id === id)?.fullName || id;
  const chips = [
    ...(filters.q ? [{ key: 'q', text: t.approvals.searchChip(filters.q), onRemove: () => { setText(''); setValue('q', ''); } }] : []),
    ...(filters.repId ? [{ key: 'repId', text: `${t.quotes.rep}: ${repName(filters.repId)}`, onRemove: () => setValue('repId', '') }] : []),
    ...(filters.country ? [{ key: 'country', text: `${t.quotes.country}: ${countryName(filters.country)}`, onRemove: () => setValue('country', '') }] : []),
  ];
  const fields = (
    <div className="filters">
      <Field label={t.quotes.rep} render={(p) => (
        <Select {...p} value={filters.repId || ''} onChange={(v) => setValue('repId', v)} placeholder={t.quotes.allReps}
          options={(reps.data || []).map((r) => ({ value: r.id, label: r.active ? r.fullName : `${r.fullName} ${t.common.inactiveSuffix}` }))} />
      )} />
      <Field label={t.quotes.country} render={(p) => (
        <Select {...p} value={filters.country || ''} onChange={(v) => setValue('country', v)} placeholder={t.quotes.allCountries}
          options={COUNTRY_OPTIONS.map((c) => ({ value: c.code, label: c.name }))} />
      )} />
    </div>
  );
  const sortKeys = pending ? ['createdAt', 'total', 'tons', 'maxDiscount'] : ['decidedAt', 'total', 'tons', 'maxDiscount'];

  const columns = [
    {
      key: 'customer',
      header: t.quotes.colCustomer,
      className: 'trunc',
      render: (a) => (
        <>
          {a.customer.name}
          {customerLine(a) && <div className="small muted">{customerLine(a)}</div>}
        </>
      ),
    },
    { key: 'no', header: t.quotes.colNo, width: 130, className: 'm', render: (a) => formatQuoteNo(a.quoteNo, a.revisionNo) },
    { key: 'rep', header: t.quotes.colOwner, width: 130, className: 'trunc', render: (a) => a.requestedByName },
    { key: 'amount', header: t.approvals.colAmount, width: 120, align: 'right', sortKey: 'total', className: 'num', render: (a) => formatMoney(a.quoteTotal, a.currency) },
    { key: 'tons', header: t.approvals.colTons, width: 90, align: 'right', sortKey: 'tons', className: 'num', render: (a) => formatTons(a.totalTons, { incomplete: a.tonsIncomplete }) },
    {
      key: 'discount',
      header: t.approvals.colMaxDiscount,
      width: 150,
      sortKey: 'maxDiscount',
      render: (a) =>
        a.maxDiscountPct == null ? (
          t.common.dash
        ) : (
          <>
            {formatPct(a.maxDiscountPct)} · {perTon(a.maxDiscountPerTon, a.currency)}
            {a.belowFloor && <div className="small red">{t.approvals.belowFloor}</div>}
          </>
        ),
    },
    pending
      ? { key: 'waiting', header: t.approvals.colWaiting, width: 90, sortKey: 'createdAt', title: (a) => formatDateTime(a.createdAt), render: (a) => waitingText(a.createdAt) }
      : {
          key: 'decision',
          header: t.approvals.colDecision,
          width: 150,
          sortKey: 'decidedAt',
          render: (a) => (
            <>
              {a.decidedAt ? formatDateTime(a.decidedAt) : t.common.dash}
              {a.decidedByName && <div className="small muted">{a.decidedByName}</div>}
            </>
          ),
        },
  ];

  const body = current && <ApprovalBody a={current} />;
  const sub = current && `${formatQuoteNo(current.quoteNo, current.revisionNo)} · ${current.requestedByName} · ${formatDateTime(current.createdAt)}`;

  return (
    <div className={current && !phone ? 'has-drawer' : undefined}>
      <PageHeader title={t.listx.approvalsTitle} count={query.data ? total : undefined} />
      <ListToolbar
        views={Object.keys(APPROVAL_VIEWS).map((v) => ({ value: v, label: t.views.approvals[v] }))}
        view={view}
        onView={changeView}
        search={{ value: text, onChange: (v) => { setText(v); setValue('q', v.trim()); }, placeholder: t.approvals.search }}
        filter={{
          count,
          fields,
          chips,
          onClear: clearFilters,
          total: query.data ? total : null,
          phoneExtra: <SortPhone sortState={sortState} options={sortKeys.map((k) => ({ value: k, label: t.approvals.sortLabels[k] }))} />,
        }}
        range={total ? rangeText(paging.page, paging.size, total) : ''}
      />
      {query.isPending && <TableSkeleton />}
      {query.isError && !query.data && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {query.isSuccess && items.length === 0 && <EmptyState>{count > 0 || q ? t.approvals.emptyOther : pending ? t.approvals.empty : status === 'APPROVED' ? t.listx.emptyApproved : t.listx.emptyRejected}</EmptyState>}
      {items.length > 0 && (
        <ListBox id="approvals-list" label={t.titles.approvals} busy={query.isPlaceholderData}>
          <DataTable
            label={t.titles.approvals}
            columns={columns}
            rows={items}
            sortState={sortState}
            rowHref={(a) => `/approvals?open=${a.id}`}
            onRowOpen={(a) => open(a.id)}
            selectedId={openId}
            phoneOpen
            rowActions={(a) => <Button small onClick={() => open(a.id)}>{t.listx.review}</Button>}
            phoneCard={(a) => (
              <>
                <div className="l1">
                  <span>{a.customer.name}</span>
                  <span className="num small">{formatMoney(a.quoteTotal, a.currency)}</span>
                </div>
                <div className="l2">
                  <span>
                    {t.approvals.phoneMeta(a.requestedByName, a.maxDiscountPct == null ? t.common.dash : formatPct(a.maxDiscountPct), pending ? waitingText(a.createdAt) : formatDateTime(a.decidedAt))}
                    {a.belowFloor && <span className="red"> · {t.approvals.belowFloor}</span>}
                  </span>
                </div>
                <div className="l2 one-line">{formatQuoteNo(a.quoteNo, a.revisionNo)} · {formatTons(a.totalTons, { incomplete: a.tonsIncomplete })}</div>
              </>
            )}
          />
        </ListBox>
      )}
      <Pagination page={paging.page} size={paging.size} total={total} onPage={paging.setPage} onSize={paging.setSize} sizes={[10, 20, 50]} label={t.titles.approvals} listId="approvals-list" />

      {current && !phone && (
        <Drawer
          key={current.id}
          title={current.customer.name}
          sub={sub}
          fullHref={`/quotes/${current.quoteId}`}
          onClose={() => close(current.id)}
          onPrev={items[index - 1] ? () => open(items[index - 1].id) : undefined}
          onNext={items[index + 1] ? () => open(items[index + 1].id) : undefined}
          footer={<ApprovalActions a={current} onDecided={decided} />}
        >
          {body}
        </Drawer>
      )}
      {current && phone && (
        <Sheet title={current.customer.name} onClose={() => close(current.id)} footer={<ApprovalActions a={current} onDecided={decided} />}>
          <p className="small">{sub}</p>
          {body}
        </Sheet>
      )}
    </div>
  );
}
