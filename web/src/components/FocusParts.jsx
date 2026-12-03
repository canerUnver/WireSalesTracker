import { Link, useNavigate } from 'react-router-dom';
import { t } from '../i18n/tr.js';
import { countryName, daysUntil, formatDate, formatMoney, formatQuoteNo, formatTons } from '../lib/format.js';
import { describeError } from '../lib/errors.js';
import { postponeChoices, reasonOf } from '../lib/focus.js';
import { Button, Signal, useToast } from './ui.jsx';
import { MenuButton } from './Popover.jsx';
import { Sheet } from './Sheet.jsx';
import { needsPostponeNote, postponedText, usePostpone } from './PostponeSheet.jsx';

const interactive = (el) => !!el.closest('a,button,input,select,textarea,[role="menu"],[role="dialog"]');

/** The one reason text of an item, in its signal style (red / amber / ink / muted). */
export function Reason({ reason }) {
  const r = reasonOf(reason);
  if (!r.text) return null;
  if (r.tone === 'bad') return <Signal tone="bad">{r.text}</Signal>;
  if (r.tone === 'attention') return <Signal tone="attention">{r.text}</Signal>;
  return <span className={r.tone === 'ink' ? 'fi-ink' : 'm'}>{r.text}</span>;
}

/**
 * Quick postpone choices + "Tarih seç…" of one item, shared by the desktop menu and the phone sheet.
 * A quick choice calls BE-13 directly; from the 2nd postponement in a row (Q87) it opens the note sheet instead.
 * Returns the menu items, empty when validity ends today (D8) .
 */
function usePostponeItems(q, { onPostponeSheet, onPostponed }) {
  const toast = useToast();
  const mutation = usePostpone(q);
  const choices = postponeChoices(q.validUntil, undefined, formatDate);
  if (choices.length === 0) return [];
  const quick = (c) => {
    if (needsPostponeNote(q)) return onPostponeSheet(q, c.date);
    return mutation.mutate(
      { date: c.date },
      {
        onSuccess: (res) => onPostponed(res, postponedText(c.date)),
        onError: (e) => toast(describeError(e).fields.nextFollowUpDate || describeError(e).message),
      },
    );
  };
  return [
    ...choices.map((c) => ({ key: c.key, label: c.label, onClick: () => quick(c) })),
    { key: 'pick', label: t.today.postponePick, onClick: () => onPostponeSheet(q, '') },
  ];
}

/**
 * One line of a work group (Gecikmiş, Bugün, Bu hafta). Desktop: a 48 px line, whole line opens the drawer; phone: a card
 * linking to the full page with "Takip gir" and "Diğer". `readOnly` (another rep's list) hides every action (4.5).
 * `handlers`: onOpen(q), onFollow(q), onOutcome(q, 'ACCEPTED'|'REJECTED'), onPostponeSheet(q, date), onPostponed(res, msg).
 */
export function FocusItem({ q, phone, readOnly, handlers, selected }) {
  const postponeItems = usePostponeItems(q, handlers);
  const name = q.customer.name;
  const country = countryName(q.customer.countryCode);
  const amount = formatMoney(q.quoteTotal, q.currency);
  const tons = formatTons(q.totalTons, { incomplete: q.tonsIncomplete });

  if (phone) {
    return (
      <li className="fi-card">
        <Link to={`/quotes/${q.id}`} className="fi-card-link" data-row-link={q.id}>
          <span className="fi-l1"><span className="fi-name">{name}</span><span className="num">{amount}</span></span>
          <span className="fi-l2"><span><Reason reason={q.reason} /> <span className="m">· {formatQuoteNo(q.quoteNo, q.revisionNo)}</span></span><span className="m num">{tons}</span></span>
        </Link>
        {!readOnly && (
          <div className="fi-l3">
            <Button variant="secondary" onClick={() => handlers.onFollow(q)}>{t.today.logFollowUp}</Button>
            <Button variant="ghost" onClick={() => handlers.onMore(q)}>{t.today.more}</Button>
          </div>
        )}
      </li>
    );
  }
  return (
    <li
      className={`fi${selected ? ' sel' : ''}`}
      onClick={(e) => {
        if (!interactive(e.target)) handlers.onOpen(q);
      }}
    >
      <Link
        to={`/quotes/${q.id}`}
        className="fi-name row-link"
        data-row-link={q.id}
        onClick={(e) => {
          if (e.metaKey || e.ctrlKey || e.shiftKey || e.button !== 0) return;
          e.preventDefault();
          handlers.onOpen(q);
        }}
      >
        {name} <span className="m">· {country}</span>
      </Link>
      <span className="fi-no m">{formatQuoteNo(q.quoteNo, q.revisionNo)}</span>
      <span className="fi-reason"><Reason reason={q.reason} /></span>
      <span className="fi-amt num">{amount}</span>
      <span className="fi-tons num m">{tons}</span>
      <span className="fi-act">
        {!readOnly && (
          <>
            <Button small variant="secondary" onClick={() => handlers.onFollow(q)}>{t.today.logFollowUp}</Button>
            <span className="fi-hover">
              <MenuButton label={t.today.postpone} variant="ghost" items={postponeItems} />
              <MenuButton
                label={t.today.close}
                variant="ghost"
                items={[
                  { key: 'won', label: t.today.won, onClick: () => handlers.onOutcome(q, 'ACCEPTED') },
                  { key: 'lost', label: t.today.lost, onClick: () => handlers.onOutcome(q, 'REJECTED') },
                ]}
              />
            </span>
          </>
        )}
      </span>
    </li>
  );
}

/** Phone "Diğer" action sheet: Ertele choices, Kazanıldı, Kaybedildi, Teklifi aç. */
export function MoreSheet({ q, handlers, onClose }) {
  const navigate = useNavigate();
  const items = usePostponeItems(q, handlers);
  const run = (fn) => () => {
    onClose();
    fn();
  };
  return (
    <Sheet title={q.customer.name} onClose={onClose}>
      <div className="action-list">
        {items.length > 0 && <p className="small">{t.today.postpone}</p>}
        {items.map((i) => <Button key={i.key} block onClick={run(i.onClick)}>{i.label}</Button>)}
        <Button block onClick={run(() => handlers.onOutcome(q, 'ACCEPTED'))}>{t.today.won}</Button>
        <Button block onClick={run(() => handlers.onOutcome(q, 'REJECTED'))}>{t.today.lost}</Button>
        <Button block variant="ghost" onClick={run(() => navigate(`/quotes/${q.id}`))}>{t.today.openQuote}</Button>
      </div>
    </Sheet>
  );
}

/** First missing code of an order + " +n" for more; red with "▲" when the order is late, else amber. */
function OrderReason({ o }) {
  const missing = o.missing || [];
  const first = missing[0];
  const text = `${first ? t.today.missing[first] || first : ''}${missing.length > 1 ? ` +${missing.length - 1}` : ''}`;
  if (!text) return null;
  return <Signal tone={o.overdue ? 'bad' : 'attention'}>{text}</Signal>;
}

/** A won order that waits for confirmation (spec 4.2: one line, "Sipariş bilgisi gir"). */
export function OrderItem({ o, phone, readOnly }) {
  // Order auto-close: the hint only exists while the API sends these fields.
  const auto = o.autoClosingSoon && o.autoCloseOn ? (daysUntil(o.autoCloseOn) > 0 ? t.today.autoClose(daysUntil(o.autoCloseOn)) : t.today.autoCloseToday) : '';
  const amount = formatMoney(o.wonTotal, o.currency);
  const tons = formatTons(o.wonTotalTons, { incomplete: o.wonTonsIncomplete });
  const no = formatQuoteNo(o.quoteNo, o.revisionNo);
  if (phone) {
    return (
      <li className="fi-card">
        <Link to={`/quotes/${o.id}`} className="fi-card-link">
          <span className="fi-l1"><span className="fi-name">{o.customer.name}</span><span className="num">{amount}</span></span>
          <span className="fi-l2"><span><OrderReason o={o} /> <span className="m">· {no}</span>{auto && <span className="m"> · {auto}</span>}</span><span className="m num">{tons}</span></span>
        </Link>
        {!readOnly && (
          <div className="fi-l3">
            <Link className="btn secondary" to={`/quotes/${o.id}#siparis`}>{t.today.enterOrder}</Link>
          </div>
        )}
      </li>
    );
  }
  return (
    <li className="fi">
      <Link to={`/quotes/${o.id}`} className="fi-name row-link">
        {o.customer.name} <span className="m">· {countryName(o.customer.countryCode)}</span>
      </Link>
      <span className="fi-no m">{no}</span>
      <span className="fi-reason" title={auto || undefined}><OrderReason o={o} />{auto && <span className="m"> · {auto}</span>}</span>
      <span className="fi-amt num">{amount}</span>
      <span className="fi-tons num m">{tons}</span>
      <span className="fi-act">
        {!readOnly && <Link className="btn sm secondary" to={`/quotes/${o.id}#siparis`}>{t.today.enterOrder}</Link>}
      </span>
    </li>
  );
}

/** A recently expired quote: "Revize et" and "Kaybedildi olarak kapat". */
export function ExpiredItem({ q, phone, readOnly, onCloseLost }) {
  const navigate = useNavigate();
  const amount = formatMoney(q.quoteTotal, q.currency);
  const tons = formatTons(q.totalTons, { incomplete: q.tonsIncomplete });
  const no = formatQuoteNo(q.quoteNo, q.revisionNo);
  const actions = (
    <>
      <Button small={!phone} variant="secondary" onClick={() => navigate(`/quotes/${q.id}/revise`)}>{t.today.revise}</Button>
      <Button small={!phone} variant="ghost" onClick={() => onCloseLost(q)}>{t.today.closeLost}</Button>
    </>
  );
  if (phone) {
    return (
      <li className="fi-card">
        <Link to={`/quotes/${q.id}`} className="fi-card-link">
          <span className="fi-l1"><span className="fi-name">{q.customer.name}</span><span className="num">{amount}</span></span>
          <span className="fi-l2"><span><Reason reason={q.reason} /> <span className="m">· {no}</span></span><span className="m num">{tons}</span></span>
        </Link>
        {!readOnly && <div className="fi-l3">{actions}</div>}
      </li>
    );
  }
  return (
    <li className="fi">
      <Link to={`/quotes/${q.id}`} className="fi-name row-link">
        {q.customer.name} <span className="m">· {countryName(q.customer.countryCode)}</span>
      </Link>
      <span className="fi-no m">{no}</span>
      <span className="fi-reason"><Reason reason={q.reason} /></span>
      <span className="fi-amt num">{amount}</span>
      <span className="fi-tons num m">{tons}</span>
      <span className="fi-act">{!readOnly && actions}</span>
    </li>
  );
}
