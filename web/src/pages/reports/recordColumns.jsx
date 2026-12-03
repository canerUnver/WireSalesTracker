import { label, t } from '../../i18n/tr.js';
import { countryName, formatDate, formatMoney, formatNumber, formatPricePerTon, formatTons } from '../../lib/format.js';
import { Badge, Signal, StatusDot } from '../../components/ui.jsx';
import { RepLink } from './common.jsx';

// Column sets of the report record tables on the list pattern (web-redesign 3.1 and V3). Every table's first column
// holds the row link; clicking a row opens the side panel (components/ReportTable.jsx).

const name = (customer, country) => (
  <>
    {customer}
    <span className="m"> · {countryName(country)}</span>
  </>
);
const nameTitle = (customer, country) => `${customer} · ${countryName(country)}`;
const dateCol = (key, header, field, sortKey) => ({ key, header, sortKey, width: 110, className: 'm num', render: (r) => formatDate(r[field]) });
const repCol = (sortKey) => ({ key: 'rep', header: t.reports.repCol, sortKey, priority: 2, width: 150, render: (r) => <RepLink repId={r.repId}>{r.rep}</RepLink> });

/** Kaçan satışlar. */
export function missedColumns({ manager }) {
  return [
    { key: 'customer', header: t.reports.customer, sortKey: 'customer', title: (r) => nameTitle(r.customer, r.country), render: (r) => name(r.customer, r.country) },
    dateCol('date', t.reports.date, 'missedAt', 'date'),
    ...(manager ? [repCol('rep')] : []),
    { key: 'status', header: t.reports.statusCol, sortKey: 'status', width: 130, render: (r) => <StatusDot status={r.status} /> },
    {
      key: 'reason',
      header: t.reports.reasonCol,
      sortKey: 'reason',
      priority: 2,
      width: 190,
      render: (r) => (
        <>
          {label('lostReason', r.reason)} {r.requoted && <Badge tone="grey">{t.reports.requoted}</Badge>}
        </>
      ),
    },
    {
      key: 'competitor',
      header: t.reports.competitor,
      sortKey: 'competitor',
      priority: 3,
      width: 170,
      className: 'm trunc',
      render: (r) => [label('competitorOrigin', r.competitorOrigin), r.competitorPrice && formatPricePerTon(r.competitorPrice, r.currency)].filter(Boolean).join(' '),
    },
    { key: 'tons', header: t.reports.tons, sortKey: 'tons', align: 'right', width: 90, render: (r) => formatTons(r.tons, { incomplete: r.tonsIncomplete }) },
    { key: 'value', header: t.reports.amount, sortKey: 'value', align: 'right', width: 130, render: (r) => formatMoney(r.value, r.currency) },
  ];
}

/** Phone card of a missed quote: customer + amount, status, reason, tons. */
export const missedCard = (r) => (
  <>
    <div className="l1"><span>{r.customer}</span><span className="num">{formatMoney(r.value, r.currency)}</span></div>
    <div className="l2">
      <StatusDot status={r.status} />
      <span>{label('lostReason', r.reason)}</span>
      <span className="num">{formatTons(r.tons, { incomplete: r.tonsIncomplete })}</span>
    </div>
  </>
);

/** Kazanılan satışlar. */
export function wonColumns({ manager }) {
  return [
    {
      key: 'customer',
      header: t.reports.customer,
      sortKey: 'customer',
      title: (r) => nameTitle(r.customer, r.country),
      render: (r) => (
        <>
          {name(r.customer, r.country)} {r.partial && <Badge tone="amber">{t.reports.partial}</Badge>}
        </>
      ),
    },
    dateCol('date', t.reports.date, 'wonAt', 'date'),
    ...(manager ? [repCol('rep')] : []),
    { key: 'tons', header: t.reports.tons, sortKey: 'tons', align: 'right', width: 90, render: (r) => formatTons(r.wonTons, { incomplete: r.wonTonsIncomplete }) },
    { key: 'value', header: t.reports.amount, sortKey: 'value', align: 'right', width: 130, render: (r) => formatMoney(r.wonValue, r.currency) },
    // Delivery and payment are free-length text: cut with a tooltip so the table fits 1440 px (ui-fixes A3).
    { key: 'incoterm', header: t.reports.delivery, sortKey: 'incoterm', priority: 2, width: 150, className: 'm trunc', title: (r) => deliveryText(r), render: (r) => deliveryText(r) },
    {
      key: 'payment',
      header: t.reports.payment,
      priority: 3,
      width: 150,
      className: 'm trunc',
      title: (r) => paymentText(r),
      render: (r) => paymentText(r),
    },
    {
      key: 'lead',
      header: t.reports.lead,
      priority: 3,
      width: 80,
      className: 'm',
      render: (r) => (r.leadTimeWeeksMin != null ? `${r.leadTimeWeeksMin}${r.leadTimeWeeksMax != null && r.leadTimeWeeksMax !== r.leadTimeWeeksMin ? `–${r.leadTimeWeeksMax}` : ''}` : ''),
    },
    { key: 'ref', header: t.reports.orderRef, priority: 3, width: 130, className: 'm', render: (r) => r.orderReference || '' },
  ];
}

export const wonCard = (r) => (
  <>
    <div className="l1"><span>{r.customer}</span><span className="num">{formatMoney(r.wonValue, r.currency)}</span></div>
    <div className="l2">
      <span>{formatDate(r.wonAt)}</span>
      {r.partial && <Badge tone="amber">{t.reports.partial}</Badge>}
      <span className="num">{formatTons(r.wonTons, { incomplete: r.wonTonsIncomplete })}</span>
    </div>
  </>
);

const deliveryText = (r) => `${r.incoterm || ''} ${r.namedPlace || ''}`.trim();
const paymentText = (r) => `${r.advancePercent != null ? `%${r.advancePercent}` : ''} ${label('balanceMethod', r.balanceMethod)}`.trim();

/** "Proforma · Peşinat · Akreditif", plus the auto-close date when it is near. */
function missingText(r) {
  const parts = (r.missing || []).map((m) => t.reports.ordMissingShort[m] || t.today.missing[m] || m);
  if (r.autoClosingSoon && r.autoCloseOn) parts.push(t.reports.ordAutoClose(formatDate(r.autoCloseOn)));
  return parts.join(' · ');
}

/** Kesinleşmeyi bekleyen siparişler. */
export function orderColumns({ manager }) {
  return [
    {
      key: 'customer',
      header: t.reports.customer,
      sortKey: 'customer',
      title: (r) => nameTitle(r.customer, r.country),
      render: (r) => (
        <>
          {name(r.customer, r.country)}
          <span className="m"> · {r.quoteNo}</span>
        </>
      ),
    },
    dateCol('wonAt', t.reports.ordWon, 'wonAt', 'wonAt'),
    ...(manager ? [repCol('rep')] : []),
    {
      key: 'missing',
      header: t.reports.ordMissing,
      sortKey: 'missing',
      width: 190,
      className: 'trunc',
      // Plain text joined with " · " (ui-fixes A2); the only coloured signal of the row is "Gecikti" in the Gün column.
      title: (r) => missingText(r),
      render: (r) => missingText(r) || t.common.dash,
    },
    {
      key: 'days',
      header: t.reports.ordDays,
      sortKey: 'days',
      align: 'right',
      priority: 2,
      width: 130,
      render: (r) => (
        <>
          {formatNumber(r.daysSinceWon)}
          {r.overdue && <> <Signal tone="bad">{t.today.late}</Signal></>}
        </>
      ),
    },
    { key: 'tons', header: t.reports.tons, sortKey: 'tons', align: 'right', width: 90, render: (r) => formatTons(r.wonTons, { incomplete: r.wonTonsIncomplete }) },
    { key: 'value', header: t.reports.amount, sortKey: 'value', align: 'right', width: 130, render: (r) => formatMoney(r.wonValue, r.currency) },
    { key: 'pi', header: t.reports.ordPi, sortKey: 'piNo', priority: 3, width: 110, className: 'm', render: (r) => r.piNo || t.common.dash },
  ];
}

export const orderCard = (r) => (
  <>
    <div className="l1"><span>{r.customer}</span><span className="num">{formatMoney(r.wonValue, r.currency)}</span></div>
    <div className="l2">
      <span>{r.quoteNo}</span>
      {r.overdue ? <Signal tone="bad">{t.today.late}</Signal> : (r.missing || []).slice(0, 1).map((m) => <Signal key={m} tone="attention">{t.today.missing[m] || m}</Signal>)}
      <span className="num">{formatTons(r.wonTons, { incomplete: r.wonTonsIncomplete })}</span>
    </div>
  </>
);

/** Tekrar sipariş radarı: rows are customers. */
export function radarColumns({ manager }) {
  return [
    {
      key: 'customer',
      header: t.reports.customer,
      sortKey: 'customer',
      title: (r) => `${r.customer} · ${countryName(r.country)}${r.segment ? ` · ${label('segment', r.segment)}` : ''}`,
      render: (r) => (
        <>
          {r.customer}
          <span className="m"> · {countryName(r.country)}{r.segment ? ` · ${label('segment', r.segment)}` : ''}</span>
        </>
      ),
    },
    ...(manager ? [{ key: 'rep', header: t.reports.repCol, priority: 2, width: 150, render: (r) => <RepLink repId={r.repId}>{r.rep}</RepLink> }] : []),
    { key: 'status', header: t.reports.statusCol, width: 140, render: (r) => <StatusDot kind="radar" status={r.status} /> },
    { key: 'last', header: t.reports.lastOrder, sortKey: 'lastWonAt', width: 110, className: 'm num', render: (r) => formatDate(r.lastWonAt) },
    {
      key: 'next',
      header: t.reports.expectedNext,
      sortKey: 'expectedNextOrder',
      width: 200,
      render: (r) => (
        <>
          {formatDate(r.expectedNextOrder)}
          {r.daysLate > 0 && (
            <>
              {' · '}
              <Signal tone="bad">{t.reports.daysLateText(r.daysLate)}</Signal>
            </>
          )}
        </>
      ),
    },
    {
      key: 'last12',
      header: t.reports.last12,
      sortKey: 'wonTons12m',
      priority: 2,
      width: 190,
      className: 'm',
      render: (r) => t.reports.last12Value(r.winsLast12Months, formatTons(r.wonTonsLast12Months)),
    },
    { key: 'open', header: t.reports.hasOpenQuote, priority: 2, width: 130, render: (r) => r.hasOpenQuote && <Badge tone="blue">{t.reports.hasOpenQuote}</Badge> },
  ];
}

export const radarCard = (r) => (
  <>
    <div className="l1"><span>{r.customer}</span><StatusDot kind="radar" status={r.status} /></div>
    <div className="l2">
      <span>{formatDate(r.expectedNextOrder)}</span>
      {r.daysLate > 0 && <Signal tone="bad">{t.reports.daysLateText(r.daysLate)}</Signal>}
      {r.hasOpenQuote && <Badge tone="blue">{t.reports.hasOpenQuote}</Badge>}
    </div>
  </>
);
