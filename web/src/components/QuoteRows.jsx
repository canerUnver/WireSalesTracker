import { Link } from 'react-router-dom';
import { t, label } from '../i18n/tr.js';
import { countryName, daysLeftText, formatDate, formatMoney, formatQuoteNo, formatTons, overdueText } from '../lib/format.js';
import { Badge, StatusDot } from './ui.jsx';

/** Product line of a quote summary: "Galvaniz tel 2,50 mm +2 kalem". */
export function productText(ps) {
  if (!ps) return '';
  const base = [label('productCategory', ps.category), ps.specification].filter(Boolean).join(' ');
  return ps.moreLines > 0 ? `${base} ${t.quotes.moreLines(ps.moreLines)}` : base;
}

/**
 * One quote as a list row: customer + country, "no · status", total and tons on the right.
 * `actions` (buttons) are rendered outside the link so the row stays one tap target plus real buttons.
 * `compact`: on a phone the action sits on the amount line (right) instead of a full-width button (F03).
 */
export function QuoteRow({ quote, meta, actions, showOwner, compact, hideCustomer }) {
  const q = quote;
  return (
    <div className={compact ? 'row wrap compact' : 'row wrap'}>
      <Link to={`/quotes/${q.id}`} className="row grow" style={{ border: 0, padding: 0 }}>
        <div className="grow">
          {hideCustomer ? (
            // On the customer's own page the customer name is not repeated on every row (F08).
            <div className="t">
              {formatQuoteNo(q.quoteNo, q.revisionNo)} <StatusDot status={q.status} />
              {showOwner && q.owner && <span className="small">{` · ${q.owner.fullName}${q.owner.active === false ? ` ${t.common.inactiveSuffix}` : ''}`}</span>}
            </div>
          ) : (
            <>
              <div className="t">
                {q.customer.name} <span className="small">{countryName(q.customer.countryCode)}</span>
              </div>
              <div className="m">
                {formatQuoteNo(q.quoteNo, q.revisionNo)} · <StatusDot status={q.status} />
                {showOwner && q.owner && ` · ${q.owner.fullName}${q.owner.active === false ? ` ${t.common.inactiveSuffix}` : ''}`}
              </div>
            </>
          )}
          {hideCustomer && q.sentAt && <div className="m">{t.quotes.sentOn(formatDate(q.sentAt))}</div>}
          {productText(q.productSummary) && <div className="m">{productText(q.productSummary)}</div>}
          {meta}
        </div>
        <div className="r">
          <div className="big num">{formatMoney(q.quoteTotal, q.currency)}</div>
          <div className="m num">{formatTons(q.totalTons, { incomplete: q.tonsIncomplete })}</div>
        </div>
      </Link>
      {actions && <div className="act row-btns">{actions}</div>}
    </div>
  );
}

/** Second meta line of the "Aranacaklar" rows. */
export function DueMeta({ q }) {
  return (
    <div className="m">
      <span className={q.daysOverdue > 0 ? 'red' : undefined}>
        {q.daysOverdue > 0 && <span aria-hidden="true">▲ </span>}
        {overdueText(q.daysOverdue)}
      </span>
      {q.daysLeft !== null && q.daysLeft !== undefined && (q.daysLeft <= 3 ? (
        <>
          {' · '}
          <Badge tone="amber">{t.today.validity(daysLeftText(q.daysLeft))}</Badge>
        </>
      ) : ` · ${t.today.validity(daysLeftText(q.daysLeft))}`)}
      {q.freightExpired && (
        <>
          {' '}
          <Badge tone="amber">{t.common.freightExpired}</Badge>
        </>
      )}
    </div>
  );
}

