import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { get } from '../lib/api.js';
import { useAuth, isManager } from '../lib/auth.jsx';
import { quoteDetailSchema, parse } from '../lib/schemas.js';
import { label, t } from '../i18n/tr.js';
import { countryName, formatContainers, formatDate, formatDateTime, formatMoney, formatQuoteNo, formatTons } from '../lib/format.js';
import { Button, ErrorState, Loading, StatusDot, useToast } from './ui.jsx';
import Drawer, { DrawerSection } from './Drawer.jsx';
import FollowUpSheet from './FollowUpSheet.jsx';
import { StageBar } from './StageBar.jsx';
import { lineTitle } from '../pages/QuoteDetail.jsx';
import { rememberRecent } from '../lib/recent.js';

/** Previous / next row handlers for the drawer header arrows (web-redesign 3.4). */
function neighbours(ids, id, onOpen) {
  const i = ids.indexOf(id);
  return {
    onPrev: i > 0 ? () => onOpen(ids[i - 1]) : undefined,
    onNext: i >= 0 && i < ids.length - 1 ? () => onOpen(ids[i + 1]) : undefined,
  };
}

const Dl = ({ rows }) => (
  <dl className="dkv">
    {rows.filter(([, v]) => v).map(([k, v]) => (
      <div key={k} style={{ display: 'contents' }}>
        <dt>{k}</dt>
        <dd>{v}</dd>
      </div>
    ))}
  </dl>
);

/** Side panel of a quote (web-redesign 3.4): numbers, stage bar, info, first 5 lines, last 3 activities. */
export function QuoteDrawer({ id, ids, onOpen, onClose }) {
  const { user } = useAuth();
  const navigate = useNavigate();
  const toast = useToast();
  const [sheet, setSheet] = useState(false);
  const query = useQuery({ queryKey: ['quote', id], queryFn: async () => parse(quoteDetailSchema, await get(`/quotes/${id}`)) });
  const q = query.data;
  const owner = q && q.owner.id === user.id;
  if (q) rememberRecent(user.id, { type: 'quote', id: q.id, label: `${formatQuoteNo(q.quoteNo, q.revisionNo)} · ${q.customer.name}`, sub: countryName(q.customer.countryCode) });
  const live = q && ['SENT', 'NEGOTIATING'].includes(q.status);
  const footer = q && (
    <>
      {owner && live && (
        <>
          <Button onClick={() => navigate(`/quotes/${q.id}/revise`)}>{t.today.revise}</Button>
          <Button variant="primary" onClick={() => setSheet(true)}>{t.today.logFollowUp}</Button>
        </>
      )}
      {owner && q.status === 'DRAFT' && <Button onClick={() => navigate(`/quotes/${q.id}/edit`)}>{t.common.edit}</Button>}
    </>
  );
  const err404 = query.isError && query.error?.status === 404;
  return (
    <Drawer
      key={id}
      title={q ? q.customer.name : t.common.loading}
      sub={q ? `${formatQuoteNo(q.quoteNo, q.revisionNo)} · ${countryName(q.customer.countryCode)}` : undefined}
      fullHref={`/quotes/${id}`}
      onClose={onClose}
      {...neighbours(ids, id, onOpen)}
      footer={footer || undefined}
    >
      {query.isPending && <Loading rows={6} />}
      {query.isError && (err404 ? <p className="state">{t.drawer.notFound}</p> : <ErrorState error={query.error} onRetry={() => query.refetch()} />)}
      {q && (
        <>
          <div className="dnums">
            <div><div className="l">{t.detail.kpiTotal}</div><div className="v">{formatMoney(q.quoteTotal, q.currency, 2)}</div></div>
            <div><div className="l">{t.detail.kpiTons}</div><div className="v">{formatTons(q.totalTons, { incomplete: q.tonsIncomplete })}</div></div>
            <div><div className="l">{t.detail.kpiContainers}</div><div className="v">{formatContainers(q.containerEstimate, q.tonsIncomplete)}</div></div>
          </div>
          <DrawerSection>
            <StageBar status={q.status} compact revisions={q.revisions} />
            <StatusDot status={q.status} />
          </DrawerSection>
          <DrawerSection title={t.drawer.info}>
            <Dl
              rows={[
                [t.form.incoterm, `${q.incoterm || ''} ${q.namedPlace || ''}`.trim()],
                [t.quotes.colValidity, q.validUntil && formatDate(q.validUntil)],
                [t.quotes.colNextFollowUp, q.nextFollowUpDate && live && formatDate(q.nextFollowUpDate)],
                [t.detail.payment, q.advancePercent != null && (Number(q.advancePercent) === 100 ? t.detail.advanceFull : t.detail.advanceOf(q.advancePercent, label('balanceMethod', q.balanceMethod)))],
                [t.detail.leadTime, q.leadTimeWeeksMin != null && t.detail.weeks(q.leadTimeWeeksMin)],
              ]}
            />
          </DrawerSection>
          <DrawerSection title={t.drawer.lineItems}>
            <ul className="dlines">
              {q.lines.slice(0, 5).map((l) => (
                <li key={l.id}>
                  <span>{lineTitle(l)}</span>
                  <span className="num">{formatMoney(l.lineTotal, q.currency, 2)}</span>
                </li>
              ))}
            </ul>
            {q.lines.length > 5 && <Link to={`/quotes/${q.id}`}>{t.drawer.lines(q.lines.length)}</Link>}
          </DrawerSection>
          {q.activities.length > 0 && (
            <DrawerSection title={t.drawer.recent}>
              <ul className="dlines">
                {q.activities.slice(0, 3).map((a) => (
                  <li key={a.id}>
                    <span>{label('activityType', a.type)}{a.note ? ` · ${a.note}` : ''}</span>
                    <span className="small num">{formatDateTime(a.createdAt)}</span>
                  </li>
                ))}
              </ul>
            </DrawerSection>
          )}
        </>
      )}
      {sheet && (
        <FollowUpSheet
          quoteId={id}
          onClose={() => setSheet(false)}
          onDone={(_r, msg) => {
            setSheet(false);
            toast(msg);
          }}
        />
      )}
    </Drawer>
  );
}

/** Side panel of a customer: numbers, contacts and the last five quotes. */
export function CustomerDrawer({ id, ids, onOpen, onClose }) {
  const { user } = useAuth();
  const manager = isManager(user);
  const cq = useQuery({ queryKey: ['customer', id], queryFn: () => get(`/customers/${id}`) });
  const contacts = useQuery({ queryKey: ['customer', id, 'contacts'], queryFn: () => get(`/customers/${id}/contacts`) });
  const quotes = useQuery({
    queryKey: ['quotes', 'drawer', manager, id],
    queryFn: () => get(manager ? '/quotes/team' : '/quotes/mine', { customerId: id, size: 5 }),
  });
  const c = cq.data;
  if (c) rememberRecent(user.id, { type: 'customer', id: c.id, label: c.name, sub: countryName(c.countryCode) });
  return (
    <Drawer
      key={id}
      title={c ? c.name : t.common.loading}
      sub={c ? [countryName(c.countryCode), c.segment ? label('segment', c.segment) : ''].filter(Boolean).join(' · ') : undefined}
      fullHref={`/customers/${id}`}
      onClose={onClose}
      {...neighbours(ids, id, onOpen)}
      footer={
        <>
          <Link className="btn secondary" to={`/customers/${id}/edit`}>{t.common.edit}</Link>
          <Link className="btn primary" to={`/quotes/new?customerId=${id}`}>{t.customers.newQuoteFor}</Link>
        </>
      }
    >
      {cq.isPending && <Loading rows={6} />}
      {cq.isError && (cq.error?.status === 404 ? <p className="state">{t.drawer.notFound}</p> : <ErrorState error={cq.error} onRetry={() => cq.refetch()} />)}
      {c && (
        <>
          <div className="dnums">
            <div><div className="l">{t.drawer.openQuotes}</div><div className="v">{c.openQuoteCount ?? t.common.dash}</div></div>
            <div><div className="l">{t.drawer.last12}</div><div className="v">{c.wonTons12m != null ? formatTons(c.wonTons12m, { incomplete: c.wonTons12mIncomplete }) : t.common.dash}</div></div>
            <div><div className="l">{t.drawer.lastQuote}</div><div className="v">{c.lastQuoteAt ? formatDate(c.lastQuoteAt) : t.common.dash}</div></div>
            <div><div className="l">{t.drawer.lastOrder}</div><div className="v">{c.lastWonAt ? formatDate(c.lastWonAt) : t.common.dash}</div></div>
          </div>
          <DrawerSection title={t.drawer.contacts}>
            {contacts.data?.length ? (
              <ul className="dlines">
                {[...contacts.data].sort((a, b) => Number(!!b.primary) - Number(!!a.primary)).map((p) => (
                  <li key={p.id}>
                    <span>{p.name}{p.primary ? ` · ${t.drawer.primary}` : ''}</span>
                    <span>
                      {p.phone && <a href={`tel:${p.phone}`}>{p.phone}</a>}
                      {p.email && <> <a href={`mailto:${p.email}`}>{p.email}</a></>}
                    </span>
                  </li>
                ))}
              </ul>
            ) : (
              !contacts.isPending && <p className="small mb0">{t.drawer.noContacts}</p>
            )}
          </DrawerSection>
          <DrawerSection title={t.drawer.lastQuotes}>
            {quotes.data?.items?.map((x) => (
              <Link key={x.id} className="dlist-row" to={`/quotes/${x.id}`}>
                <span>{formatQuoteNo(x.quoteNo, x.revisionNo)}</span>
                <StatusDot status={x.status} />
                <span className="num">{formatMoney(x.quoteTotal, x.currency)}</span>
              </Link>
            ))}
          </DrawerSection>
        </>
      )}
    </Drawer>
  );
}
