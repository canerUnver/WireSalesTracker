import { useState } from 'react';
import { Link } from 'react-router-dom';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { get } from '../lib/api.js';
import { useAuth, isManager } from '../lib/auth.jsx';
import { useDebounced, useIsPhone, useOpenParam, usePaging, useRepOptions, useUrlFilters } from '../lib/hooks.js';
import { quotePageSchema, parse } from '../lib/schemas.js';
import { enums, t } from '../i18n/tr.js';
import { COUNTRY_OPTIONS } from '../i18n/countries.js';
import { countryName } from '../lib/format.js';
import { Button, EmptyState, ErrorState, Field, PageHeader, Select, useToast } from '../components/ui.jsx';
import Pagination, { rangeText } from '../components/Pagination.jsx';
import { ListBox } from '../components/ListParts.jsx';
import ListToolbar from '../components/ListToolbar.jsx';
import DataTable, { TableSkeleton } from '../components/DataTable.jsx';
import { QuotePhoneCard, followUpAction, quoteColumns } from '../components/QuoteTable.jsx';
import { QuoteDrawer } from '../components/RecordDrawers.jsx';
import FollowUpSheet from '../components/FollowUpSheet.jsx';
import { SortPhone, useSort } from './reports/common.jsx';
import { DateRangeField } from '../components/DateField.jsx';
import { boundsFor } from '../lib/dateRules.js';
import { HIDDEN_QUOTE_VIEWS, QUOTE_VIEWS, quoteViewOf, quoteViewRequest } from '../lib/views.js';

const OPEN_STATUS_OPTIONS = ['DRAFT', 'SENT', 'NEGOTIATING'];
const ALL_STATUS_OPTIONS = ['DRAFT', 'SENT', 'NEGOTIATING', 'WON', 'LOST', 'EXPIRED', 'NOT_QUOTED'];
// Server sort keys (BE-03). Dates sort newest first, tons biggest first, text and status A-Z.
const DESC_FIRST = ['sentAt', 'tons'];
const SORT_LABELS = { sentAt: t.quotes.colNo, customer: t.quotes.colCustomer, status: t.quotes.colStatus, tons: t.quotes.colTons, validUntil: t.quotes.colValidity, nextFollowUpDate: t.quotes.colNextFollowUp };

/**
 * S4. Teklifler (list pattern, docs/features/web-redesign.md 3). Views are presets (`view` in the URL): Açık, Takibi gelen,
 * Süresi bitiyor, Kazanılan, Kaçan, Tümü; the four Bugün views (overdue, today, week, old) have no tab and need BE-14.
 * Rep: own quotes; manager: /quotes/team with rep / country / sent-date filters. Everything lives in the URL.
 */
export default function Quotes() {
  const { user } = useAuth();
  const manager = isManager(user);
  const toast = useToast();
  const [filters, setValue, setMany] = useUrlFilters({});
  const [text, setText] = useState(filters.q || '');
  const q = useDebounced(text.trim(), 300);
  const [followUp, setFollowUp] = useState(null);
  const reps = useRepOptions(manager);
  const phone = useIsPhone();
  const { openId, open, close } = useOpenParam();

  const view = quoteViewOf(filters);
  const hidden = HIDDEN_QUOTE_VIEWS.includes(view);
  const status = filters.status && filters.status !== 'OPEN' ? filters.status : '';
  const request = quoteViewRequest(view, manager, status);
  const viewSort = request.explicitSort || (manager || view !== 'open' ? { sort: 'sentAt', dir: 'desc' } : { sort: 'validUntil', dir: 'asc' });
  const sortState = useSort(filters, setMany, { ...viewSort, descFirst: DESC_FIRST });
  const paging = usePaging(filters, setMany, 50);
  const sentBounds = boundsFor('sentFilter');

  const query = useQuery({
    queryKey: ['quotes', 'list', manager, view, { ...filters, q }, paging.size],
    placeholderData: keepPreviousData,
    queryFn: async () => {
      const params = {
        page: paging.apiPage,
        size: paging.size,
        q: q || undefined,
        ...request.params,
        // The view's own default sort is sent only where it differs from the server default.
        ...(request.explicitSort && !filters.sort ? request.explicitSort : sortState.apiParams),
      };
      if (manager) {
        Object.assign(params, {
          ownerId: filters.ownerId === 'me' ? user.id : filters.ownerId,
          countryCode: filters.countryCode,
          sentFrom: filters.sentFrom,
          sentTo: filters.sentTo,
        });
      }
      return parse(quotePageSchema, await get(request.path, params));
    },
  });

  const items = query.data?.items || [];
  const total = query.data?.totalItems ?? 0;
  const count = (status ? 1 : 0) + (manager ? ['ownerId', 'countryCode'].filter((k) => filters[k]).length + (filters.sentFrom || filters.sentTo ? 1 : 0) : 0);

  const changeView = (v) => setMany({ view: v === 'open' ? '' : v, open: '', sort: '', dir: '', followUp: '', expiring: '', status: '' });
  const clearFilters = () => setMany({ status: '', ownerId: '', countryCode: '', sentFrom: '', sentTo: '' });

  const statusOptions = (view === 'all' ? ALL_STATUS_OPTIONS : OPEN_STATUS_OPTIONS).map((v) => ({ value: v, label: enums.quoteStatus[v] }));
  const chips = [
    ...(status ? [{ key: 'status', text: `${t.quotes.colStatus}: ${enums.quoteStatus[status] || status}`, onRemove: () => setValue('status', '') }] : []),
    ...(manager && filters.ownerId
      ? [{ key: 'ownerId', text: `${t.quotes.rep}: ${filters.ownerId === 'me' ? t.quotes.myQuotes : (reps.data || []).find((r) => r.id === filters.ownerId)?.fullName || filters.ownerId}`, onRemove: () => setValue('ownerId', '') }]
      : []),
    ...(manager && filters.countryCode ? [{ key: 'countryCode', text: `${t.quotes.country}: ${countryName(filters.countryCode)}`, onRemove: () => setValue('countryCode', '') }] : []),
    ...(manager && (filters.sentFrom || filters.sentTo)
      ? [{ key: 'sent', text: `${t.quotes.sentRange}: ${filters.sentFrom || '…'} – ${filters.sentTo || '…'}`, onRemove: () => setMany({ sentFrom: '', sentTo: '' }) }]
      : []),
  ];

  const fields = (
    <div className="filters">
      {(view === 'open' || view === 'all') && (
        <Field label={t.quotes.colStatus} render={(p) => (
          <Select {...p} value={status} onChange={(v) => setValue('status', v)} placeholder={t.reports.allOption} options={statusOptions} />
        )} />
      )}
      {manager && (
        <>
          <Field label={t.quotes.rep} render={(p) => (
            <Select {...p} value={filters.ownerId || ''} onChange={(v) => setValue('ownerId', v)} placeholder={t.quotes.allReps}
              options={[{ value: 'me', label: t.quotes.myQuotes }, ...(reps.data || []).filter((r) => r.id !== user.id).map((r) => ({ value: r.id, label: r.active ? r.fullName : `${r.fullName} ${t.common.inactiveSuffix}` }))]} />
          )} />
          <Field label={t.quotes.country} render={(p) => (
            <Select {...p} value={filters.countryCode || ''} onChange={(v) => setValue('countryCode', v)} placeholder={t.quotes.allCountries}
              options={COUNTRY_OPTIONS.map((c) => ({ value: c.code, label: c.name }))} />
          )} />
          <DateRangeField
            legend={t.quotes.sentRange}
            from={filters.sentFrom || ''}
            to={filters.sentTo || ''}
            max={sentBounds.max}
            maxReason={sentBounds.maxReason}
            onChange={(f, e) => setMany({ sentFrom: f, sentTo: e })}
          />
        </>
      )}
    </div>
  );

  const views = QUOTE_VIEWS.map((v) => ({ value: v, label: t.views.quotes[v] }));
  const emptyFresh = !manager && view === 'open' && !q && count === 0;

  return (
    <div className={openId && !phone ? 'has-drawer' : undefined}>
      <PageHeader title={t.titles.quotes} count={query.data ? total : undefined}>
        <Link className="btn primary" to="/quotes/new">{t.quotes.newQuote}</Link>
      </PageHeader>

      <ListToolbar
        views={views}
        view={hidden ? '' : view}
        onView={changeView}
        hiddenView={hidden ? { label: t.views.quotesHidden[view], onRemove: () => changeView('open') } : undefined}
        search={{ value: text, onChange: (v) => { setText(v); setValue('q', v.trim()); }, placeholder: t.listx.searchQuotes }}
        filter={{
          count,
          fields,
          chips,
          onClear: clearFilters,
          total: query.data ? total : null,
          phoneExtra: <SortPhone sortState={sortState} options={Object.keys(SORT_LABELS).map((k) => ({ value: k, label: SORT_LABELS[k] }))} />,
        }}
        range={total ? rangeText(paging.page, paging.size, total) : ''}
      />

      {query.isPending && <TableSkeleton />}
      {query.isError && !query.data && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {query.isSuccess && items.length === 0 && (
        emptyFresh ? (
          <EmptyState action={<Link className="btn secondary" to="/quotes/new">{t.quotes.newQuote}</Link>}>{t.quotes.repEmpty}</EmptyState>
        ) : (
          <EmptyState action={count > 0 || q ? <Button variant="ghost" onClick={() => { setText(''); setMany({ q: '', status: '', ownerId: '', countryCode: '', sentFrom: '', sentTo: '' }); }}>{t.common.clearFilters}</Button> : undefined}>{t.listx.emptyView}</EmptyState>
        )
      )}

      {items.length > 0 && (
        <ListBox id="quotes-list" label={t.titles.quotes} busy={query.isPlaceholderData}>
          <DataTable
            label={t.titles.quotes}
            columns={quoteColumns({ manager })}
            rows={items}
            rowHref={(x) => `/quotes/${x.id}`}
            sortState={sortState}
            onRowOpen={(x) => open(x.id)}
            selectedId={openId}
            rowActions={followUpAction(user, (x) => setFollowUp(x.id))}
            phoneCard={(x) => <QuotePhoneCard q={x} manager={manager} />}
          />
        </ListBox>
      )}
      <Pagination page={paging.page} size={paging.size} total={total} onPage={paging.setPage} onSize={paging.setSize} label={t.titles.quotes} listId="quotes-list" />

      {openId && !phone && <QuoteDrawer id={openId} ids={items.map((x) => x.id)} onOpen={open} onClose={() => close(openId)} />}

      {followUp && (
        <FollowUpSheet
          quoteId={followUp}
          onClose={() => setFollowUp(null)}
          onDone={(_res, msg) => {
            setFollowUp(null);
            toast(msg);
          }}
        />
      )}
    </div>
  );
}
