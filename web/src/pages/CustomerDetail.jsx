import { useState } from 'react';
import { Link, useLocation, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { del, get, post, put } from '../lib/api.js';
import { useAuth, isManager } from '../lib/auth.jsx';
import { customerSchema, parse } from '../lib/schemas.js';
import { enums, label, t } from '../i18n/tr.js';
import { countryName, formatDate, formatTons } from '../lib/format.js';
import { Button, Card, Checkbox, EmptyState, ErrorBanner, ErrorState, Field, Loading, PageHeader, Select, TextInput, useToast } from '../components/ui.jsx';
import { Sheet, SheetFooter } from '../components/Sheet.jsx';
import CustomerForm from '../components/CustomerForm.jsx';
import PriceHistory from '../components/PriceHistory.jsx';
import DataTable from '../components/DataTable.jsx';
import { QuotePhoneCard, quoteColumns } from '../components/QuoteTable.jsx';
import { QuoteDrawer } from '../components/RecordDrawers.jsx';
import { InfoList } from '../components/QuoteParts.jsx';
import { rememberRecent } from '../lib/recent.js';
import Pagination, { RangeLine } from '../components/Pagination.jsx';
import { ListBox } from '../components/ListParts.jsx';
import { useIsPhone, useOpenParam, usePaging, useUrlFilters } from '../lib/hooks.js';
import { quotePageSchema } from '../lib/schemas.js';

const opts = (group) => Object.entries(enums[group]).map(([value, text]) => ({ value, label: text }));

/** S10 (new / edit): the customer form as a page. */
export function CustomerFormPage({ mode }) {
  const { id } = useParams();
  const [search] = useSearchParams();
  const navigate = useNavigate();
  const toast = useToast();
  const query = useQuery({
    queryKey: ['customer', id],
    queryFn: async () => parse(customerSchema, await get(`/customers/${id}`)),
    enabled: mode === 'edit',
  });
  if (mode === 'edit' && query.isPending) return <Loading rows={5} />;
  if (mode === 'edit' && query.isError) return <ErrorState error={query.error} onRetry={() => query.refetch()} onBack={() => navigate('/customers')} />;
  return (
    <div className="page-narrow">
      <PageHeader title={mode === 'edit' ? t.titles.editCustomer : t.titles.newCustomer} />
      <Card as="div">
        <CustomerForm
          initial={query.data}
          defaultName={search.get('name') || ''}
          onCancel={() => navigate(-1)}
          onSaved={(c) => {
            toast(mode === 'edit' ? t.customers.updated : t.customers.created);
            navigate(`/customers/${c.id}`, { replace: true });
          }}
        />
      </Card>
    </div>
  );
}

const digits = (s) => String(s || '').replace(/\D/g, '');

/**
 * S10 / 5.2. Customer page: the three-part record pattern. Left "Bilgiler", middle "Teklifler" (views Açık / Tümü, paged 20,
 * rows open the quote side panel) and "Son fiyatlar", right "Kişiler". On a phone: tabs Özet / Teklifler / Fiyatlar.
 * Assumption: the default quote view is "Tümü" (newest first) so nothing is hidden on arrival; "Açık" is one click away.
 */
export default function CustomerDetail() {
  const { id } = useParams();
  const { user } = useAuth();
  const manager = isManager(user);
  const navigate = useNavigate();
  const location = useLocation();
  const phone = useIsPhone();
  const [category, setCategory] = useState('GALVANIZED_WIRE');
  const [moreSheet, setMoreSheet] = useState(false);
  const customer = useQuery({ queryKey: ['customer', id], queryFn: async () => parse(customerSchema, await get(`/customers/${id}`)) });
  const contacts = useQuery({ queryKey: ['customer', id, 'contacts'], queryFn: () => get(`/customers/${id}/contacts`) });
  // Manager sees the team's quotes of this customer; a rep sees own quotes. Newest sent first, 20 per page, page in the URL (F08, B3).
  const [urlFilters, , setMany] = useUrlFilters();
  const paging = usePaging(urlFilters, setMany, 20);
  const { openId, open, close } = useOpenParam();
  const qview = urlFilters.qview === 'open' ? 'open' : 'all';
  const quotes = useQuery({
    queryKey: ['quotes', 'customer', id, manager, qview, paging.page, paging.size],
    placeholderData: keepPreviousData,
    queryFn: async () => {
      const params = { customerId: id, page: paging.apiPage, size: paging.size, sort: 'sentAt', dir: 'desc' };
      let path = manager ? '/quotes/team' : '/quotes/mine';
      if (qview === 'open') {
        if (manager) params.status = 'DRAFT,SENT,NEGOTIATING';
        else path = '/quotes/my-open';
      }
      return parse(quotePageSchema, await get(path, params));
    },
  });
  const [contactSheet, setContactSheet] = useState(null); // {} for new, contact for edit
  if (customer.data) rememberRecent(user.id, { type: 'customer', id: customer.data.id, label: customer.data.name, sub: countryName(customer.data.countryCode) });

  if (customer.isPending) return <Loading rows={6} />;
  if (customer.isError) return <ErrorState error={customer.error} onRetry={() => customer.refetch()} onBack={() => navigate('/customers')} />;
  const c = customer.data;
  const list = contacts.data || [];
  const legacy = list.length === 0 && (c.contactName || c.contactEmail || c.contactPhone);
  const quoteItems = quotes.data?.items || [];
  const quoteTotal = quotes.data?.totalItems ?? 0;
  const hash = location.hash;
  const tab = hash === '#teklifler' ? 'quotes' : hash === '#fiyatlar' ? 'prices' : 'summary';
  const pickTab = (k) => navigate({ hash: `#${k === 'quotes' ? 'teklifler' : k === 'prices' ? 'fiyatlar' : 'ozet'}` }, { replace: true });

  const info = [
    [t.customers.colCountry, countryName(c.countryCode)],
    [t.customers.colSegment, c.segment && label('segment', c.segment)],
    [t.record.group, c.groupName],
    [t.record.source, c.source && `${label('source', c.source)}${c.sourceDetail ? ` – ${c.sourceDetail}` : ''}`],
    [t.customers.colOwner, manager && c.ownerName],
    [t.customers.contacts, legacy && `${[c.contactName, c.contactPhone, c.contactEmail].filter(Boolean).join(' · ')} ${t.customers.legacy}`],
  ];

  const quotesBlock = (
    <section className="card first">
      <div className="card-h">
        <h2>{t.customers.quotesCard}</h2>
        <div className="vtabs" role="tablist" aria-label={t.customers.quotesCard}>
          {['open', 'all'].map((v) => (
            <button key={v} type="button" role="tab" aria-selected={qview === v} className="vtab" onClick={() => setMany({ qview: v === 'all' ? '' : v, open: '' })}>
              {t.views.customerQuotes[v]}
            </button>
          ))}
        </div>
      </div>
      {quotes.isPending && <Loading rows={3} />}
      {quotes.isError && <ErrorState error={quotes.error} onRetry={() => quotes.refetch()} />}
      {quotes.isSuccess && quoteItems.length === 0 && <EmptyState>{t.customers.noQuotes}</EmptyState>}
      <RangeLine page={paging.page} size={paging.size} total={quoteTotal} />
      <ListBox id="customer-quotes" label={t.customers.quotesCard} busy={quotes.isPlaceholderData}>
        {quoteItems.length > 0 && (
          <DataTable
            label={t.customers.quotesCard}
            columns={quoteColumns({ manager, hideCustomer: true })}
            rows={quoteItems}
            rowHref={(q) => `/quotes/${q.id}`}
            onRowOpen={(q) => open(q.id)}
            selectedId={openId}
            phoneCard={(q) => <QuotePhoneCard q={q} hideCustomer manager={manager} />}
          />
        )}
      </ListBox>
      <Pagination page={paging.page} size={paging.size} total={quoteTotal} onPage={paging.setPage} label={t.customers.quotesCard} listId="customer-quotes" />
    </section>
  );

  const pricesBlock = (
    <Card title={t.form.priceHistoryTitle}>
      <Field label={t.customers.priceCategory} render={(p) => (
        <Select {...p} options={opts('productCategory')} value={category} onChange={setCategory} />
      )} />
      <PriceHistory customerId={id} category={category} />
    </Card>
  );

  const contactsBlock = (
    <Card title={t.customers.contacts} actions={<Button small variant="ghost" onClick={() => setContactSheet({})}>{t.customers.addContact}</Button>}>
      {contacts.isPending && <Loading rows={2} />}
      {contacts.isError && <ErrorState error={contacts.error} onRetry={() => contacts.refetch()} />}
      {contacts.isSuccess && list.length === 0 && !legacy && <p className="small">{t.customers.noContacts}</p>}
      {list.map((p) => (
        <div key={p.id} className="contact-block">
          <div>
            <strong>{p.name}</strong>{p.primary && <span className="muted"> · {t.customers.primary}</span>}
            <div className="small">{label('contactRole', p.role)}{p.language ? ` · ${p.language.toUpperCase()}` : ''}</div>
          </div>
          <div className="contact-links">
            {p.phone && <a href={`tel:${p.phone}`}>{p.phone}</a>}
            {p.whatsApp && p.phone && <a href={`https://wa.me/${digits(p.phone)}`} target="_blank" rel="noreferrer">{t.customers.whatsAppLink}</a>}
            {p.email && <a href={`mailto:${p.email}`}>{p.email}</a>}
          </div>
          <div className="row-btns contact-act">
            <Button small variant="ghost" onClick={() => setContactSheet(p)}>{t.common.edit}</Button>
            <DeleteContactButton customerId={id} contact={p} />
          </div>
        </div>
      ))}
    </Card>
  );

  return (
    <div className={openId && !phone ? 'has-drawer qrec' : 'qrec'}>
      <p className="back"><Link className="btn ghost sm" to="/customers">{t.record.back(t.titles.customers)}</Link></p>
      <div className="qhead">
        <div className="qtitle">
          <h1>{c.name}</h1>
          <span className="muted">{countryName(c.countryCode)}</span>
        </div>
        {!phone && (
          <div className="qactions">
            <Link className="btn primary" to={`/quotes/new?customerId=${id}`}>{t.customers.newQuoteFor}</Link>
            <Link className="btn secondary" to={`/customers/${id}/edit`}>{t.common.edit}</Link>
          </div>
        )}
      </div>
      <div className="meta-line">
        {c.segment && <span>{label('segment', c.segment)}</span>}
        {c.groupName && <span>{t.record.group}: {c.groupName}</span>}
        {manager && c.ownerName && <span>{t.customers.colOwner}: {c.ownerName}</span>}
      </div>
      <div className="qnums">
        <div><div className="l">{t.record.custOpen}</div><div className="v">{c.openQuoteCount ?? t.common.dash}</div></div>
        <div><div className="l">{t.record.custLast12}</div><div className="v">{c.wonTons12m != null ? formatTons(c.wonTons12m, { incomplete: c.wonTons12mIncomplete }) : t.common.dash}</div></div>
        <div><div className="l">{t.record.custLastQuote}</div><div className="v">{c.lastQuoteAt ? formatDate(c.lastQuoteAt) : t.common.dash}</div></div>
        <div><div className="l">{t.record.custLastOrder}</div><div className="v">{c.lastWonAt ? formatDate(c.lastWonAt) : t.common.dash}</div></div>
      </div>

      {phone ? (
        <>
          <div className="qtabs" role="tablist" aria-label={t.record.tabsLabel}>
            {[['summary', t.customers.tabs.summary], ['quotes', t.customers.tabs.quotes(c.openQuoteCount ?? 0)], ['prices', t.customers.tabs.prices]].map(([k, text]) => (
              <button key={k} type="button" role="tab" aria-selected={tab === k} className="vtab" onClick={() => pickTab(k)}>{text}</button>
            ))}
          </div>
          {tab === 'summary' && (<><InfoList rows={info} />{contactsBlock}</>)}
          {tab === 'quotes' && quotesBlock}
          {tab === 'prices' && pricesBlock}
          <div className="sticky-act">
            <Link className="btn primary" to={`/quotes/new?customerId=${id}`}>{t.customers.newQuoteFor}</Link>
            <Button onClick={() => setMoreSheet(true)}>{t.record.more}</Button>
          </div>
        </>
      ) : (
        <div className="qcols cust-cols">
          <aside className="qinfo" aria-label={t.record.info}>
            <h2>{t.record.info}</h2>
            <InfoList rows={info} />
          </aside>
          <main className="qmain">
            {quotesBlock}
            {pricesBlock}
          </main>
          <aside className="qright">{contactsBlock}</aside>
        </div>
      )}

      {openId && !phone && <QuoteDrawer id={openId} ids={quoteItems.map((q) => q.id)} onOpen={open} onClose={() => close(openId)} />}
      {moreSheet && (
        <Sheet title={t.record.moreActions} onClose={() => setMoreSheet(false)}>
          <Link className="menu-item sheet-row" to={`/customers/${id}/edit`}>{t.common.edit}</Link>
          <button type="button" className="menu-item sheet-row" onClick={() => { setMoreSheet(false); setContactSheet({}); }}>{t.customers.addContact}</button>
        </Sheet>
      )}
      {contactSheet && <ContactSheet customerId={id} contact={contactSheet} onClose={() => setContactSheet(null)} />}
    </div>
  );
}

function DeleteContactButton({ customerId, contact }) {
  const qc = useQueryClient();
  const toast = useToast();
  const m = useMutation({
    mutationFn: () => del(`/customers/${customerId}/contacts/${contact.id}`),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['customer', customerId] });
      toast(t.customers.contactDeleted);
    },
  });
  return (
    <>
      <Button small variant="ghost" busy={m.isPending} onClick={() => { if (window.confirm(t.customers.deleteContactConfirm)) m.mutate(); }}>
        {t.customers.deleteContact}
      </Button>
      <ErrorBanner error={m.error} />
    </>
  );
}

function ContactSheet({ customerId, contact, onClose }) {
  const qc = useQueryClient();
  const toast = useToast();
  const editing = !!contact.id;
  const [f, setF] = useState({
    name: contact.name || '', role: contact.role || 'PURCHASING', email: contact.email || '', phone: contact.phone || '',
    whatsApp: !!contact.whatsApp, language: contact.language || '', primary: !!contact.primary,
  });
  const [err, setErr] = useState('');
  const set = (k, v) => setF((s) => ({ ...s, [k]: v }));
  const m = useMutation({
    mutationFn: () => {
      const body = { ...f, name: f.name.trim(), email: f.email.trim() || undefined, phone: f.phone.trim() || undefined, language: f.language.trim() || undefined };
      return editing ? put(`/customers/${customerId}/contacts/${contact.id}`, { ...body, version: contact.version }) : post(`/customers/${customerId}/contacts`, body);
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['customer', customerId] });
      toast(t.customers.contactSaved);
      onClose();
    },
  });
  const submit = () => {
    if (!f.name.trim()) {
      setErr(t.common.fieldCheck);
      return;
    }
    setErr('');
    m.mutate();
  };
  return (
    <Sheet title={editing ? t.customers.editContact : t.customers.addContact} onClose={onClose} dirty={!!f.name && !editing} footer={<SheetFooter onCancel={onClose} busy={m.isPending} onSubmit={submit} />}>
      <ErrorBanner error={m.error} onRefresh={() => qc.invalidateQueries({ queryKey: ['customer', customerId] })} />
      <Field label={t.customers.contactName} error={err} render={(p) => <TextInput {...p} maxLength={120} value={f.name} onChange={(e) => set('name', e.target.value)} error={err} />} />
      <Field label={t.customers.contactRole} render={(p) => <Select {...p} options={opts('contactRole')} value={f.role} onChange={(v) => set('role', v)} />} />
      <Field label={t.customers.contactEmail} render={(p) => <TextInput {...p} type="email" maxLength={200} value={f.email} onChange={(e) => set('email', e.target.value)} />} />
      <Field label={t.customers.contactPhone} render={(p) => <TextInput {...p} type="tel" maxLength={40} value={f.phone} onChange={(e) => set('phone', e.target.value)} />} />
      <Checkbox label={t.customers.contactWhatsApp} checked={f.whatsApp} onChange={(v) => set('whatsApp', v)} />
      <Field label={t.customers.contactLanguage} render={(p) => <TextInput {...p} maxLength={10} placeholder={t.customers.contactLanguagePh} value={f.language} onChange={(e) => set('language', e.target.value)} />} />
      <Checkbox label={t.customers.contactPrimary} checked={f.primary} onChange={(v) => set('primary', v)} />
    </Sheet>
  );
}
