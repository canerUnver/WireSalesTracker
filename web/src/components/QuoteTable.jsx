import { t } from '../i18n/tr.js';
import { countryName, daysLeftText, formatDate, formatMoney, formatQuoteNo, formatTons, overdueText } from '../lib/format.js';
import { Button, Signal, StatusDot } from './ui.jsx';
import { productText } from './QuoteRows.jsx';

/**
 * The one coloured signal a quote row may carry (web-redesign 1.2): overdue follow-up (red) > validity ends within
 * 3 days (amber) > freight expired (amber). The API supplies daysOverdue / daysLeft / freightExpired; nothing is computed.
 */
export function rowSignal(q) {
  if (q.daysOverdue > 0) return { kind: 'overdue', tone: 'bad', text: overdueText(q.daysOverdue) };
  if (q.daysLeft !== null && q.daysLeft !== undefined && q.daysLeft >= 0 && q.daysLeft <= 3 && ['SENT', 'NEGOTIATING'].includes(q.status)) {
    return { kind: 'expiring', tone: 'attention', text: t.today.validity(daysLeftText(q.daysLeft)) };
  }
  if (q.freightExpired && ['SENT', 'NEGOTIATING'].includes(q.status)) return { kind: 'freight', tone: 'attention', text: t.common.freightExpired };
  return null;
}

const ownerText = (q) => (q.owner ? `${q.owner.fullName}${q.owner.active === false ? ` ${t.common.inactiveSuffix}` : ''}` : '');

/**
 * Columns of the quote table (web-redesign 3.5). `hideCustomer` is for the customer page (the name is not repeated);
 * `manager` adds the rep column.
 */
export function quoteColumns({ manager, hideCustomer, extra } = {}) {
  const sig = (q) => rowSignal(q);
  return [
    hideCustomer
      ? { key: 'no', header: t.quotes.colNo, sortKey: 'sentAt', render: (q) => formatQuoteNo(q.quoteNo, q.revisionNo), width: 160 }
      : {
          key: 'customer',
          header: t.quotes.colCustomer,
          sortKey: 'customer',
          title: (q) => `${q.customer.name} · ${countryName(q.customer.countryCode)}`,
          render: (q) => (
            <>
              {q.customer.name}
              <span className="m"> · {countryName(q.customer.countryCode)}</span>
            </>
          ),
        },
    ...(hideCustomer
      ? []
      : [{ key: 'no', header: t.quotes.colNo, sortKey: 'sentAt', width: 150, className: 'm', render: (q) => formatQuoteNo(q.quoteNo, q.revisionNo) }]),
    ...(manager ? [{ key: 'owner', header: t.quotes.colOwner, priority: 2, width: 150, render: ownerText }] : []),
    { key: 'product', header: t.quotes.colProduct, priority: 3, width: 150, className: 'm trunc', title: (q) => productText(q.productSummary), render: (q) => productText(q.productSummary) },
    { key: 'status', header: t.quotes.colStatus, sortKey: 'status', width: 140, render: (q) => <StatusDot status={q.status} /> },
    {
      key: 'tons',
      header: t.quotes.colTons,
      sortKey: 'tons',
      align: 'right',
      width: 90,
      render: (q) => formatTons(q.totalTons, { incomplete: q.tonsIncomplete }),
    },
    { key: 'total', header: t.quotes.colTotal, align: 'right', width: 140, render: (q) => formatMoney(q.quoteTotal, q.currency) },
    {
      key: 'next',
      header: t.quotes.colNextFollowUp,
      sortKey: 'nextFollowUpDate',
      width: 160,
      title: (q) => (q.nextFollowUpDate ? formatDate(q.nextFollowUpDate) : ''),
      render: (q) => {
        if (!q.nextFollowUpDate) return t.common.dash;
        return sig(q)?.kind === 'overdue' ? <Signal tone="bad">{overdueText(q.daysOverdue)}</Signal> : formatDate(q.nextFollowUpDate);
      },
    },
    {
      key: 'validity',
      header: t.quotes.colValidity,
      sortKey: 'validUntil',
      priority: 2,
      width: 150,
      // The days left are shown only when they matter (expiring soon, or already expired); otherwise they sit in the
      // tooltip, so the column stays narrow enough for 1440 px (ui-fixes A3).
      title: (q) => (q.validUntil ? `${formatDate(q.validUntil)} · ${daysLeftText(q.daysLeft)}` : ''),
      render: (q) => {
        if (!q.validUntil) return t.common.dash;
        const s = sig(q);
        const left = q.daysLeft !== null && q.daysLeft !== undefined ? daysLeftText(q.daysLeft) : '';
        return (
          <>
            {formatDate(q.validUntil)}
            {s?.kind === 'expiring' ? (
              <>
                {' · '}
                <Signal tone="attention">{left}</Signal>
              </>
            ) : (
              q.daysLeft < 0 && <span className="m"> · {t.quotes.expiredShort}</span>
            )}
            {s?.kind === 'freight' && (
              <>
                {' · '}
                <Signal tone="attention">{s.text}</Signal>
              </>
            )}
          </>
        );
      },
    },
    ...(extra || []),
  ];
}

/** "Takip gir" row action for the owner's open quotes (web-redesign 3.5, column 10). */
export function followUpAction(user, onFollowUp) {
  return (q) =>
    q.owner?.id === user.id && ['SENT', 'NEGOTIATING'].includes(q.status) ? (
      <Button small variant="secondary" onClick={() => onFollowUp(q)}>
        {t.today.logFollowUp}
      </Button>
    ) : null;
}

/** Phone card body: line 1 customer + amount, line 2 "Q-… · status · tons", line 3 the single signal. */
export function QuotePhoneCard({ q, hideCustomer, manager }) {
  const s = rowSignal(q);
  return (
    <>
      <div className="l1">
        <span>{hideCustomer ? formatQuoteNo(q.quoteNo, q.revisionNo) : q.customer.name}</span>
        <span className="num">{formatMoney(q.quoteTotal, q.currency)}</span>
      </div>
      <div className="l2">
        {!hideCustomer && <span>{formatQuoteNo(q.quoteNo, q.revisionNo)}</span>}
        <StatusDot status={q.status} />
        <span className="num">{formatTons(q.totalTons, { incomplete: q.tonsIncomplete })}</span>
        {manager && q.owner && <span>{ownerText(q)}</span>}
      </div>
      {s && (
        <div className="l3">
          <Signal tone={s.tone}>{s.text}</Signal>
        </div>
      )}
    </>
  );
}
