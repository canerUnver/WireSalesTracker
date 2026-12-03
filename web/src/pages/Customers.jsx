import { useState } from 'react';
import { Link } from 'react-router-dom';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { apiWithHeaders, get } from '../lib/api.js';
import { useAuth, isManager } from '../lib/auth.jsx';
import { useDebounced, useIsPhone, useOpenParam, usePaging, useRepOptions, useUrlFilters } from '../lib/hooks.js';
import { label, t } from '../i18n/tr.js';
import { countryName, formatDate, formatTons } from '../lib/format.js';
import { Button, EmptyState, ErrorState, Field, PageHeader, Select } from '../components/ui.jsx';
import Pagination, { rangeText } from '../components/Pagination.jsx';
import { ListBox, chipsFor } from '../components/ListParts.jsx';
import ListToolbar from '../components/ListToolbar.jsx';
import DataTable, { TableSkeleton } from '../components/DataTable.jsx';
import { SortPhone, useSort } from './reports/common.jsx';
import { CustomerDrawer } from '../components/RecordDrawers.jsx';
import { CUSTOMER_VIEWS, customerViewRequest } from '../lib/views.js';

const FILTER_KEYS = ['countryCode', 'segment', 'ownerId', 'openQuotes', 'lastQuote'];
// Dates and amounts sort newest / biggest first; name and country A-Z (Turkish collation on the server).
const DESC_FIRST = ['lastQuoteAt', 'lastWonAt', 'openQuoteCount', 'wonTons12m'];
const SORT_LABELS = {
  name: t.customers.colName,
  country: t.customers.colCountry,
  lastQuoteAt: t.customers.colLastQuote,
  lastWonAt: t.customers.colLastWon,
  openQuoteCount: t.customers.colOpen,
  wonTons12m: t.customers.colWon12,
};

/**
 * S9. Müşteriler (list pattern): views Tümü / Açık teklifi olan / En çok alan / 6 aydır teklif yok / Hiç teklif yok, search
 * (2+ letters), filters (Ülke, Segment, Satış temsilcisi for a manager, Son teklif, Açık teklif), server-side sort and numbered
 * pages. Everything lives in the URL. A rep never sees the rep filter or column (the backend ignores `ownerId` for a rep too).
 */
export default function Customers() {
  const { user } = useAuth();
  const manager = isManager(user);
  const [filters, setValue, setMany] = useUrlFilters({ q: '' });
  const [text, setText] = useState(filters.q || '');
  const term = useDebounced(text.trim(), 300);
  const searching = term.length >= 2;
  const view = CUSTOMER_VIEWS.includes(filters.view) ? filters.view : 'all';
  const viewReq = customerViewRequest(view);
  const sortState = useSort(filters, setMany, { ...viewReq.defaultSort, descFirst: DESC_FIRST });
  const paging = usePaging(filters, setMany, 50);
  const reps = useRepOptions(manager);
  const phone = useIsPhone();
  const { openId, open, close } = useOpenParam();
  const options = useQuery({ queryKey: ['customers', 'filter-options'], queryFn: () => get('/customers/filter-options'), staleTime: 10 * 60 * 1000 });

  const apiFilters = {
    ...viewReq.params,
    countryCode: filters.countryCode,
    segment: filters.segment,
    ownerId: manager ? filters.ownerId : undefined,
    openQuotes: filters.openQuotes || viewReq.params.openQuotes,
    lastQuote: filters.lastQuote || viewReq.params.lastQuote,
  };
  // Only a default sort that differs from the server's (name A-Z) is sent.
  const defaultIsServer = viewReq.defaultSort.sort === 'name' && viewReq.defaultSort.dir === 'asc';
  const sortParams = filters.sort || defaultIsServer ? sortState.apiParams : viewReq.defaultSort;
  const query = useQuery({
    queryKey: ['customers', 'list', searching ? term : '', view, apiFilters, sortParams, paging.page, paging.size],
    placeholderData: keepPreviousData,
    queryFn: () =>
      apiWithHeaders('/customers', {
        params: { q: searching ? term : undefined, ...apiFilters, ...sortParams, page: paging.apiPage, size: paging.size },
      }),
  });
  const items = query.data?.data || [];
  const total = query.data?.total ?? 0;
  // Filters that are fixed by the view are not shown in the Filtre popover (3.5).
  const showLast = view === 'all' || view === 'open';
  const showOpen = view === 'all';
  const activeKeys = FILTER_KEYS.filter((k) => {
    if (k === 'ownerId') return manager && filters[k];
    if (k === 'lastQuote') return showLast && filters[k];
    if (k === 'openQuotes') return showOpen && filters[k];
    return filters[k];
  });
  const count = activeKeys.length;

  const chips = chipsFor([
    { key: 'countryCode', label: t.customers.colCountry, text: countryName },
    { key: 'segment', label: t.customers.colSegment, text: (v) => label('segment', v) },
    ...(manager ? [{ key: 'ownerId', label: t.customers.colOwner, text: (v) => (reps.data || []).find((r) => r.id === v)?.fullName || v }] : []),
    ...(showLast ? [{ key: 'lastQuote', label: t.customers.lastQuoteFilter, text: (v) => t.customers.lastQuoteOptions[v] || v }] : []),
    ...(showOpen ? [{ key: 'openQuotes', label: t.customers.openFilter, text: (v) => (v === 'true' ? t.customers.openYes : t.customers.openNo) }] : []),
  ], filters, setMany);

  const fields = (
    <div className="filters">
      <Field label={t.customers.colCountry} render={(p) => (
        <Select {...p} value={filters.countryCode || ''} onChange={(v) => setValue('countryCode', v)} placeholder={t.customers.allCountries}
          options={(options.data?.countries || (filters.countryCode ? [filters.countryCode] : [])).map((c) => ({ value: c, label: countryName(c) }))} />
      )} />
      <Field label={t.customers.colSegment} render={(p) => (
        <Select {...p} value={filters.segment || ''} onChange={(v) => setValue('segment', v)} placeholder={t.customers.allSegments}
          options={(options.data?.segments || (filters.segment ? [filters.segment] : [])).map((c) => ({ value: c, label: label('segment', c) }))} />
      )} />
      {manager && (
        <Field label={t.customers.colOwner} render={(p) => (
          <Select {...p} value={filters.ownerId || ''} onChange={(v) => setValue('ownerId', v)} placeholder={t.quotes.allReps}
            options={(reps.data || []).map((r) => ({ value: r.id, label: r.active ? r.fullName : `${r.fullName} ${t.common.inactiveSuffix}` }))} />
        )} />
      )}
      {showLast && (
        <Field label={t.customers.lastQuoteFilter} render={(p) => (
          <Select {...p} value={filters.lastQuote || ''} onChange={(v) => setValue('lastQuote', v)} placeholder={t.reports.allOption}
            options={Object.entries(t.customers.lastQuoteOptions).map(([value, text2]) => ({ value, label: text2 }))} />
        )} />
      )}
      {showOpen && (
        <Field label={t.customers.openFilter} render={(p) => (
          <Select {...p} value={filters.openQuotes || ''} onChange={(v) => setValue('openQuotes', v)} placeholder={t.reports.allOption}
            options={[{ value: 'true', label: t.customers.openYes }, { value: 'false', label: t.customers.openNo }]} />
        )} />
      )}
    </div>
  );

  const clearFilters = () => setMany(Object.fromEntries(FILTER_KEYS.map((k) => [k, ''])));
  const changeView = (v) => setMany({ view: v === 'all' ? '' : v, sort: '', dir: '' });
  const emptyAction = count > 0
    ? <Button variant="ghost" onClick={clearFilters}>{t.common.clearFilters}</Button>
    : searching && <Link className="btn secondary" to={`/customers/new?name=${encodeURIComponent(term)}`}>{t.customers.addByName}</Link>;

  const columns = [
    {
      key: 'name',
      header: t.customers.colName,
      sortKey: 'name',
      title: (c) => `${c.name}${c.segment ? ` · ${label('segment', c.segment)}` : ''}`,
      render: (c) => (
        <>
          {c.name}
          {c.segment && <span className="m"> · {label('segment', c.segment)}</span>}
        </>
      ),
    },
    { key: 'country', header: t.customers.colCountry, sortKey: 'country', width: 150, render: (c) => countryName(c.countryCode) },
    ...(manager ? [{ key: 'owner', header: t.customers.colOwner, priority: 2, width: 150, render: (c) => c.ownerName || '' }] : []),
    { key: 'open', header: t.customers.colOpen, sortKey: 'openQuoteCount', align: 'right', width: 110, render: (c) => c.openQuoteCount ?? t.common.dash },
    { key: 'lastQuote', header: t.customers.colLastQuote, sortKey: 'lastQuoteAt', priority: 2, width: 120, render: (c) => (c.lastQuoteAt ? formatDate(c.lastQuoteAt) : t.common.dash) },
    { key: 'lastWon', header: t.customers.colLastWon, sortKey: 'lastWonAt', priority: 2, width: 120, render: (c) => (c.lastWonAt ? formatDate(c.lastWonAt) : t.common.dash) },
    { key: 'won12', header: t.customers.colWon12, sortKey: 'wonTons12m', align: 'right', width: 120, render: (c) => (c.wonTons12m != null ? formatTons(c.wonTons12m, { incomplete: c.wonTons12mIncomplete }) : t.common.dash) },
  ];

  return (
    <div className={openId && !phone ? 'has-drawer' : undefined}>
      <PageHeader title={t.titles.customers} count={query.data ? total : undefined}>
        <Link className="btn primary" to={`/customers/new${text.trim() ? `?name=${encodeURIComponent(text.trim())}` : ''}`}>
          {t.customers.newCustomer}
        </Link>
      </PageHeader>

      <ListToolbar
        views={CUSTOMER_VIEWS.map((v) => ({ value: v, label: t.views.customers[v] }))}
        view={view}
        onView={changeView}
        search={{ value: text, onChange: (v) => { setText(v); setValue('q', v.trim()); }, placeholder: t.listx.searchCustomers, label: t.customers.searchLabel }}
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
        <EmptyState action={emptyAction || undefined}>
          {count > 0 ? t.customers.filteredEmpty : searching ? t.customers.noMatch(term) : t.customers.browseEmpty}
        </EmptyState>
      )}
      {items.length > 0 && (
        <ListBox id="customers-list" label={t.titles.customers} busy={query.isPlaceholderData}>
          <DataTable
            label={t.titles.customers}
            columns={columns}
            rows={items}
            rowHref={(c) => `/customers/${c.id}`}
            sortState={sortState}
            onRowOpen={(c) => open(c.id)}
            selectedId={openId}
            rowActions={(c) => (
              <Link className="btn secondary sm" to={`/quotes/new?customerId=${c.id}`}>{t.customers.newQuoteFor}</Link>
            )}
            phoneCard={(c) => (
              <>
                <div className="l1">
                  <span>{c.name}</span>
                  <span className="num">{c.wonTons12m != null && Number(c.wonTons12m) > 0 ? formatTons(c.wonTons12m, { incomplete: c.wonTons12mIncomplete }) : ''}</span>
                </div>
                <div className="l2">
                  <span>{[countryName(c.countryCode), c.segment ? label('segment', c.segment) : '', c.openQuoteCount ? t.customers.openN(c.openQuoteCount) : ''].filter(Boolean).join(' · ')}</span>
                  {manager && c.ownerName && <span>· {c.ownerName}</span>}
                </div>
              </>
            )}
          />
        </ListBox>
      )}
      {openId && !phone && <CustomerDrawer id={openId} ids={items.map((c) => c.id)} onOpen={open} onClose={() => close(openId)} />}
      <Pagination page={paging.page} size={paging.size} total={total} onPage={paging.setPage} onSize={paging.setSize} label={t.titles.customers} listId="customers-list" />
    </div>
  );
}
