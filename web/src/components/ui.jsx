// Small in-house component set (spec 2.2). Plain CSS classes live in styles/app.css.
import { createContext, useCallback, useContext, useEffect, useId, useRef, useState } from 'react';
import { t, label } from '../i18n/tr.js';
import { describeError } from '../lib/errors.js';
import { formatNumber } from '../lib/format.js';

const cx = (...a) => a.filter(Boolean).join(' ');

/** @param {{variant?: 'primary'|'secondary'|'danger'|'danger-solid'|'ghost'|'menu', small?: boolean, block?: boolean, busy?: boolean}} props */
export function Button({ variant = 'secondary', small, block, busy, busyText, className, children, type = 'button', disabled, ...rest }) {
  return (
    <button
      type={type}
      className={cx('btn', variant === 'menu' ? 'secondary menu' : variant, small && 'sm', block && 'block', className)}
      disabled={disabled || busy}
      {...rest}
    >
      {busy ? busyText || t.common.saving : children}
    </button>
  );
}

/**
 * Label above the control, hint and error below. Pass the control as children, or use `render` to receive ids.
 * The label is tied to the control with htmlFor/id.
 */
export function Field({ label: text, hint, error, children, render, className }) {
  const id = useId();
  const hintId = `${id}-h`;
  const errId = `${id}-e`;
  const describedBy = [hint ? hintId : null, error ? errId : null].filter(Boolean).join(' ') || undefined;
  return (
    <div className={cx('field', className)}>
      <label htmlFor={id}>{text}</label>
      {render ? render({ id, 'aria-describedby': describedBy, 'aria-invalid': error ? true : undefined }) : children}
      {hint && (
        <span className="hint" id={hintId}>
          {hint}
        </span>
      )}
      {error && (
        <span className="err" id={errId} role="alert">
          ! {error}
        </span>
      )}
    </div>
  );
}

export const TextInput = ({ error, ...p }) => <input className={cx('in', error && 'bad')} {...p} />;

export function Select({ options, value, onChange, placeholder, error, ...rest }) {
  return (
    <select className={cx('in', error && 'bad')} value={value ?? ''} onChange={(e) => onChange(e.target.value)} {...rest}>
      {placeholder !== undefined && <option value="">{placeholder}</option>}
      {options.map((o) => (
        <option key={o.value} value={o.value}>
          {o.label}
        </option>
      ))}
    </select>
  );
}

/** Single-select chips with arrow-key navigation (radiogroup). */
export function ChipGroup({ options, value, onChange, ariaLabel, big, scroll, className }) {
  const ref = useRef(null);
  const onKey = (e) => {
    if (!['ArrowRight', 'ArrowLeft', 'ArrowDown', 'ArrowUp'].includes(e.key)) return;
    e.preventDefault();
    const btns = [...ref.current.querySelectorAll('button')];
    const i = btns.indexOf(document.activeElement);
    const next = btns[(i + (e.key === 'ArrowRight' || e.key === 'ArrowDown' ? 1 : -1) + btns.length) % btns.length];
    next?.focus();
    next?.click();
  };
  return (
    <div className={cx('chips', scroll && 'scroll-chips', className)} role="radiogroup" aria-label={ariaLabel} ref={ref} onKeyDown={onKey}>
      {options.map((o) => (
        <button
          key={o.value}
          type="button"
          role="radio"
          aria-checked={value === o.value}
          tabIndex={value === o.value || (value === undefined || value === null || value === '') && o === options[0] ? 0 : -1}
          className={cx('chip', big && 'big', o.tone, value === o.value && 'on')}
          onClick={() => onChange(o.value)}
        >
          {o.label}
        </button>
      ))}
    </div>
  );
}

export function Card({ title, count, countTone = 'b', actions, children, className, as: Tag = 'section', anchor }) {
  const id = useId();
  return (
    <Tag id={anchor} className={cx('card', className)} aria-labelledby={title ? id : undefined}>
      {(title || actions) && (
        <div className="card-h">
          <h2 id={id}>{title}</h2>
          <span className="row-btns">
            {count !== undefined && count !== null && <span className={cx('count', countTone === 'r' ? 'r' : countTone === 'a' ? 'a' : undefined)}>{typeof count === 'number' ? formatNumber(count) : count}</span>}
            {actions}
          </span>
        </div>
      )}
      {children}
    </Tag>
  );
}

export function PageHeader({ title, sub, count, children }) {
  return (
    <div className="ph">
      <div>
        <h1>
          {title}
          {count !== undefined && count !== null && <span className="ph-count">{typeof count === 'number' ? formatNumber(count) : count}</span>}
        </h1>
        {sub && <p className="sub">{sub}</p>}
      </div>
      {children && <div className="ph-actions">{children}</div>}
    </div>
  );
}

export function Badge({ tone = 'grey', children, icon }) {
  return (
    <span className={cx('b', tone)}>
      {icon}
      {children}
    </span>
  );
}

// [dot colour, ring?] per status (spec 1.2). Open statuses are grey on purpose (Q75).
const STATUS_DOT = {
  DRAFT: ['grey', true], SENT: ['grey'], NEGOTIATING: ['grey'], WON: ['green'], LOST: ['red'], EXPIRED: ['red', true],
  NOT_QUOTED: ['grey', true], SUPERSEDED: ['grey', true],
  AWAITING_CONFIRMATION: ['amber'], CONFIRMED: ['green'], CANCELLED: ['grey', true],
  PENDING: ['amber'], APPROVED: ['green'], REJECTED: ['red'],
  LATE: ['red'], SEASONAL_LATE: ['amber'], DORMANT: ['grey'], ON_TRACK: ['green'], IRREGULAR: ['grey', true],
};
const STATUS_GROUP = {
  quote: 'quoteStatus', order: 'orderStatus', approval: 'approvalStatus', radar: 'radarStatus',
};
/** Status as a dot + Turkish label (never colour alone; the dot is decoration). One style everywhere. */
export function StatusDot({ kind = 'quote', status }) {
  if (!status) return null;
  const [tone, ring] = STATUS_DOT[status] || ['grey'];
  return (
    <span className="sdot">
      <i className={cx(tone, ring && 'ring')} aria-hidden="true" />
      {label(STATUS_GROUP[kind], status)}
    </span>
  );
}
/** Old name, kept so call sites keep working. */
export const StatusBadge = StatusDot;

const CLOCK = 'M12 7v5l3 2M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z';
/** The single coloured text signal of a row: tone 'bad' (red, ▲), 'attention' (amber, clock), 'good' (green, ✓). */
export function Signal({ tone = 'bad', children }) {
  return (
    <span className={cx('signal', tone)}>
      {tone === 'bad' && <span aria-hidden="true">▲</span>}
      {tone === 'attention' && (
        <svg className="i" viewBox="0 0 24 24" aria-hidden="true"><path d={CLOCK} /></svg>
      )}
      {tone === 'good' && <span aria-hidden="true">✓</span>}
      {children}
    </span>
  );
}

export function Banner({ tone = 'info', children, action, role }) {
  return (
    <div className={cx('banner', tone === 'error' ? 'err' : tone === 'warning' ? 'warn' : 'info')} role={role || (tone === 'error' ? 'alert' : undefined)}>
      <div className="grow">
        {tone === 'error' && <span aria-hidden="true">! </span>}
        {children}
      </div>
      {action}
    </div>
  );
}

/** Amber note for the soft warnings of a save (lib/warnings.js). Not blocking; shown after the save. */
export function WarningsNote({ warnings }) {
  if (!warnings || warnings.length === 0) return null;
  return (
    <Banner tone="warning" role="status">
      <span className="sr-only">{t.warnings.title}: </span>
      {warnings.length === 1 ? (
        warnings[0].message
      ) : (
        <ul className="warn-list">
          {warnings.map((w) => (
            <li key={w.message}>{w.message}</li>
          ))}
        </ul>
      )}
    </Banner>
  );
}

/** Big number tile. `lines` renders one line per currency (never summed). */
export function Kpi({ label: text, value, prefix, lines, sub, tone, small, className }) {
  return (
    <div className={cx('kpi', tone && `k-${tone}`, className)}>
      <div className="l">{text}</div>
      <div className={cx('n', small && 's')}>
        {lines ? (lines.length ? lines.map((l) => (typeof l === 'string'
          ? <span className="l2" key={l}>{l}</span>
          // {main, sub}: the amount on its own line, the count and tons small beneath it.
          : <span className="l2" key={l.main}>{l.main}<span className="l2-sub">{l.sub}</span></span>)) : t.common.dash) : (
          <>
            {prefix && <span className="pre" aria-label={prefix === '≥' ? t.common.atLeast : undefined}>{prefix}</span>}
            {typeof value === 'number' ? formatNumber(value) : value}
          </>
        )}
      </div>
      {sub && <div className="d">{sub}</div>}
      {lines && lines.length > 1 && <div className="d">{t.common.currencyNote}</div>}
    </div>
  );
}

/** In-house horizontal bar. `pct` is only a drawing width (0-100), computed by the caller from API numbers. */
export function Bar({ label: text, sub, pct, value, tone = 'blue' }) {
  const width = Math.max(0, Math.min(100, pct || 0));
  return (
    <div className="bar">
      <div className="lab">
        {text}
        {sub && <span className="small">{sub}</span>}
      </div>
      <div>
        <div className="track" role="img" aria-label={`${text}: ${value}`}>
          <div className={cx('fill', tone)} style={{ width: `${width}%` }} />
        </div>
        <div className="val">{value}</div>
      </div>
    </div>
  );
}

export function EmptyState({ children, action }) {
  return (
    <div className="state" role="status">
      <p>{children}</p>
      {action}
    </div>
  );
}

/** Skeleton rows; adds "Hâlâ yükleniyor…" after 10 s. */
export function Loading({ rows = 4, tall }) {
  const [slow, setSlow] = useState(false);
  useEffect(() => {
    const id = setTimeout(() => setSlow(true), 10000);
    return () => clearTimeout(id);
  }, []);
  return (
    <div aria-busy="true" aria-label={t.common.loading}>
      {Array.from({ length: rows }, (_, i) => (
        <div key={i} className={cx('skel', tall && 'tall')} />
      ))}
      {slow && <p className="small">{t.common.stillLoading}</p>}
    </div>
  );
}

/** Error of a read. Network/5xx -> "Bağlantı kurulamadı." + retry; 404 -> not found + back button. */
export function ErrorState({ error, onRetry, onBack }) {
  const d = describeError(error);
  if (error?.status === 404) {
    return (
      <EmptyState action={onBack && <Button onClick={onBack}>{t.states.backToList}</Button>}>{t.states.notFound}</EmptyState>
    );
  }
  return (
    <div className="state" role="alert">
      <p>{d.network ? t.states.networkError : d.message}</p>
      {onRetry && <Button onClick={onRetry}>{t.common.retry}</Button>}
    </div>
  );
}

/** Convenience wrapper for a react-query result. */
export function QueryBoundary({ query, rows, children, onBack, tall }) {
  if (query.isPending) return <Loading rows={rows} tall={tall} />;
  if (query.isError && !query.data) return <ErrorState error={query.error} onRetry={() => query.refetch()} onBack={onBack} />;
  return children(query.data);
}

// ---------------------------------------------------------------- Toast
const ToastContext = createContext(() => {});
export const useToast = () => useContext(ToastContext);

export function ToastProvider({ children }) {
  const [msg, setMsg] = useState('');
  const timer = useRef(null);
  const show = useCallback((m) => {
    setMsg(m);
    clearTimeout(timer.current);
    timer.current = setTimeout(() => setMsg(''), 4000);
  }, []);
  useEffect(() => () => clearTimeout(timer.current), []);
  return (
    <ToastContext.Provider value={show}>
      {children}
      <div aria-live="polite" role="status">
        {msg && <div className="toast show">{msg}</div>}
      </div>
    </ToastContext.Provider>
  );
}

export const Checkbox = ({ label: text, checked, onChange, ...rest }) => (
  <label className="checkbox">
    <input type="checkbox" checked={!!checked} onChange={(e) => onChange(e.target.checked)} {...rest} />
    <span>{text}</span>
  </label>
);

/** Banner built from describeError() for a failed write. */
export function ErrorBanner({ error, onRefresh, extra }) {
  if (!error) return null;
  const d = describeError(error);
  return (
    <Banner
      tone="error"
      action={
        d.action === 'refresh' && onRefresh ? (
          <Button small onClick={onRefresh}>
            {t.common.refresh}
          </Button>
        ) : d.network && extra ? (
          extra
        ) : null
      }
    >
      {d.message}
    </Banner>
  );
}
