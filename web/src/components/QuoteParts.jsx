import { Fragment, useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { get } from '../lib/api.js';
import { label, t } from '../i18n/tr.js';
import { formatDate, formatDateTime, formatMoney, formatNumber, formatPricePerTon, formatQuoteNo, formatTons, formatPct } from '../lib/format.js';
import { StatusDot } from './ui.jsx';
import { lineTitle } from '../pages/QuoteDetail.jsx';

const WARN_ICON = 'M12 3 2 20h20L12 3zM12 10v5M12 18h.01';

/**
 * One warnings line (web-redesign 5.1): a single item shows its text; several show "{n} uyarı: {first}…" and a "Göster"
 * button that expands the full list. `items`: [{ key, text, danger?, action? }]; a danger item (rejected approval) is listed first.
 */
export function WarningsLine({ items }) {
  const [open, setOpen] = useState(false);
  if (!items.length) return null;
  const sorted = [...items].sort((a, b) => Number(!!b.danger) - Number(!!a.danger));
  const danger = sorted[0].danger;
  const one = sorted.length === 1;
  return (
    <div className={`wline${danger ? ' danger' : ''}`} role="status">
      <svg className="i sm" viewBox="0 0 24 24" aria-hidden="true"><path d={WARN_ICON} /></svg>
      <div className="grow">
        {one || open ? (
          <ul>
            {sorted.map((w) => (
              <li key={w.key}>
                {w.text} {w.action}
              </li>
            ))}
          </ul>
        ) : (
          <span>{t.record.warnings(sorted.length, sorted.slice(0, 2).map((w) => w.text).join(' · '))}</span>
        )}
      </div>
      {!one && (
        <button type="button" className="btn ghost sm" aria-expanded={open} onClick={() => setOpen((v) => !v)}>
          {open ? t.record.hide : t.record.show}
        </button>
      )}
    </div>
  );
}

/** Label above value pairs of the "Bilgiler" column; empty values are left out. */
export function InfoList({ rows }) {
  const shown = rows.filter(([, v]) => v !== null && v !== undefined && v !== false && v !== '');
  return (
    <dl className="info-list">
      {shown.map(([k, v]) => (
        <div key={k}>
          <dt>{k}</dt>
          <dd>{v}</dd>
        </div>
      ))}
    </dl>
  );
}

/** "Kalemler": compact table, a click expands the details of a line; the footer shows API totals only. */
export function LinesTable({ q }) {
  const [openId, setOpenId] = useState(null);
  const cur = q.currency;
  const unit = (l) => `${formatNumber(l.unitPrice, 2)} ${cur === 'TRY' ? 'TL' : cur}/${label('unit', l.unit)}`;
  // One note for the whole table instead of a three-line note under every freight-included line (ui-fixes A4).
  const freightSkipped = q.lines.some((l) => l.listCheckSkipped === 'FREIGHT_INCLUDED');
  return (
    <>
    {freightSkipped && <p className="small lines-note">{t.record.noCheckNote}</p>}
    <div className="tbl-wrap">
      <table className="lines-tbl">
        <thead>
          <tr>
            <th>#</th>
            <th>{t.record.colProduct}</th>
            <th className="rt">{t.record.colQty}</th>
            <th className="rt">{t.detail.unitPrice}</th>
            <th className="rt">{t.detail.tons}</th>
            <th className="rt">{t.detail.amount}</th>
            <th className="rt">{t.record.colTonPrice}</th>
          </tr>
        </thead>
        <tbody>
          {q.lines.map((l) => {
            const expanded = openId === l.id;
            return (
              <Fragment key={l.id}>
                <tr className={expanded ? 'open' : undefined}>
                  <td>{l.lineNo}</td>
                  <td>
                    <button type="button" className="line-toggle" aria-expanded={expanded} aria-label={`${t.record.lineDetails}: ${lineTitle(l)}`} onClick={() => setOpenId(expanded ? null : l.id)}>
                      {lineTitle(l).replace(/^\d+\.\s*/, '')}
                    </button>
                    {l.specification && <div className="m">{l.specification}</div>}
                  </td>
                  <td className="rt num">{formatNumber(l.quantity, 3)} {label('unit', l.unit)}</td>
                  <td className="rt num">{unit(l)}</td>
                  <td className="rt num">{l.tonsUnknown ? <span className="m">{t.common.tonsUnknown}</span> : formatTons(l.estimatedTons, { decimals: 3 })}</td>
                  <td className="rt num">{formatMoney(l.lineTotal, cur, 2)}</td>
                  <td className="rt num">
                    {l.pricePerTon ? formatPricePerTon(l.pricePerTon, cur) : t.common.dash}
                    {l.belowFloor && <div className="signal bad"><span aria-hidden="true">▲</span> {t.record.belowFloor}</div>}
                  </td>
                </tr>
                {expanded && (
                  <tr className="detail-row">
                    <td />
                    <td colSpan={6}>
                      <InfoList
                        rows={[
                          [t.form.zinc, l.zincGsm],
                          [t.form.aperture, l.aperture],
                          [t.form.size, l.panelOrRollSize],
                          [t.form.meltCountry, l.meltCountry],
                          [t.record.colTonPrice, l.listPricePerTon && `${t.form.listPrice(formatPricePerTon(l.listPricePerTon, cur))}${l.floorPricePerTon ? ` · ${formatPricePerTon(l.floorPricePerTon, cur)}` : ''}${l.discountPct != null ? ` · ${t.form.discount(formatPct(l.discountPct))}` : ''}`],
                          [t.detail.wonQty, l.wonQuantity != null && `${formatNumber(l.wonQuantity, 3)} ${label('unit', l.unit)}`],
                          [t.detail.wonValue, l.wonValue != null && formatMoney(l.wonValue, cur, 2)],
                          [t.detail.finalPrice, l.finalUnitPrice != null && unit({ ...l, unitPrice: l.finalUnitPrice })],
                        ]}
                      />
                    </td>
                  </tr>
                )}
              </Fragment>
            );
          })}
        </tbody>
        <tfoot>
          <tr>
            <td colSpan={4}>{t.record.totalRow}</td>
            <td className="rt num">{formatTons(q.totalTons, { incomplete: q.tonsIncomplete })}</td>
            <td className="rt num">{formatMoney(q.quoteTotal, cur, 2)}</td>
            <td />
          </tr>
        </tfoot>
      </table>
    </div>
    </>
  );
}

function activityText(a) {
  switch (a.type) {
    case 'FOLLOW_UP':
      return t.detail.followUpText(label('channel', a.channel), label('outcome', a.outcome));
    case 'STATUS_CHANGE':
      return t.detail.statusChange(label('quoteStatus', a.fromStatus), label('quoteStatus', a.toStatus));
    case 'RESCHEDULE':
      return a.fromDate && a.toDate ? t.record.reschedule(formatDate(a.fromDate), formatDate(a.toDate)) : label('activityType', a.type);
    default:
      return label('activityType', a.type);
  }
}

/** "Geçmiş": one timeline, newest first, the first 10 shown. */
export function Timeline({ q }) {
  const [all, setAll] = useState(false);
  const acts = q.activities;
  const shown = all ? acts : acts.slice(0, 10);
  return (
    <>
      <ol className="tl">
        {shown.map((a) => (
          <li key={a.id} className={a.type === 'SYSTEM' ? 'sys' : a.type === 'FOLLOW_UP' ? undefined : 'st'}>
            <div>{activityText(a)}</div>
            {a.note && <div className="small">{a.note}</div>}
            {(a.targetPrices || []).map((tp) => {
              const line = q.lines.find((l) => l.id === tp.quoteLineId);
              return <div className="small" key={tp.quoteLineId}>{t.detail.targetPrice(line?.lineNo ?? '', formatNumber(tp.targetPrice, 2))}</div>;
            })}
            <div className="small">{a.userName || t.common.system} · {formatDateTime(a.createdAt)}</div>
          </li>
        ))}
      </ol>
      {!all && acts.length > 10 && (
        <button type="button" className="btn ghost sm" onClick={() => setAll(true)}>{t.record.olderActivities(acts.length - 10)}</button>
      )}
      <p className="small">{t.common.timezoneNote}</p>
    </>
  );
}

/** Collapsible section of the right column. */
export function Collapse({ title, children, defaultOpen = true }) {
  const [open, setOpen] = useState(defaultOpen);
  return (
    <section className="collapse">
      <button type="button" className="collapse-h" aria-expanded={open} onClick={() => setOpen((v) => !v)}>
        <span aria-hidden="true">{open ? '▾' : '▸'}</span> {title}
      </button>
      {open && <div className="collapse-b">{children}</div>}
    </section>
  );
}

/** Right column: customer, contacts, other quotes of the customer (web-redesign 5.1). */
export function RelatedColumn({ q, manager }) {
  const cid = q.customer.id;
  const contacts = useQuery({ queryKey: ['customer', cid, 'contacts'], queryFn: () => get(`/customers/${cid}/contacts`) });
  const others = useQuery({
    queryKey: ['quotes', 'others', manager, cid],
    queryFn: () => get(manager ? '/quotes/team' : '/quotes/mine', { customerId: cid, size: 6 }),
  });
  const list = [...(contacts.data || [])].sort((a, b) => Number(!!b.primary) - Number(!!a.primary));
  const rows = (others.data?.items || []).filter((x) => x.id !== q.id).slice(0, 5);
  return (
    <>
      <Collapse title={t.record.customer}>
        <p className="mb0"><Link to={`/customers/${cid}`}>{q.customer.name}</Link></p>
        {q.customer.segment && <p className="small mb0">{label('segment', q.customer.segment)}</p>}
      </Collapse>
      <Collapse title={t.record.contactsHeading}>
        {list.slice(0, 3).map((p) => (
          <div key={p.id} className="contact">
            <strong>{p.name}</strong> {p.role && <span className="small">{label('contactRole', p.role)}</span>}
            <div className="small">
              {p.phone && <a href={`tel:${p.phone}`}>{p.phone}</a>} {p.email && <a href={`mailto:${p.email}`}>{p.email}</a>}
            </div>
          </div>
        ))}
        {contacts.isSuccess && list.length === 0 && (
          <p className="small">{t.record.noContacts} <Link to={`/customers/${cid}`}>{t.record.addContact}</Link></p>
        )}
        {list.length > 3 && <Link to={`/customers/${cid}`}>{t.record.allContacts(list.length)}</Link>}
      </Collapse>
      <Collapse title={t.record.otherQuotes}>
        {rows.map((x) => (
          <Link key={x.id} className="dlist-row" to={`/quotes/${x.id}`}>
            <span>{formatQuoteNo(x.quoteNo, x.revisionNo)}</span>
            <StatusDot status={x.status} />
            <span className="num">{formatMoney(x.quoteTotal, x.currency)}</span>
          </Link>
        ))}
        {others.isSuccess && rows.length === 0 && <p className="small">{t.record.noOtherQuotes}</p>}
        {others.data?.totalItems > 6 && <Link to={`/customers/${cid}`}>{t.record.seeAll(others.data.totalItems)}</Link>}
      </Collapse>
    </>
  );
}
