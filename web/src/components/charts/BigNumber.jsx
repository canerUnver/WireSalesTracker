import { Link } from 'react-router-dom';
import { t } from '../../i18n/tr.js';

/**
 * A big number without a tile (web-redesign 6.1): label, value (nowrap, scales with its container), optional per-currency
 * `lines` (never summed) and a comparison line. The arrow follows Number(a) vs Number(b); no percentage is calculated.
 * `compare`: { label, value, a, b, good: 'up'|'down' }. `signal`: 'bad'|'attention' colours the value (a row-level signal).
 */
export default function BigNumber({ label, value, prefix, sub, lines, compare, href, signal, to }) {
  let cmp = null;
  if (compare) {
    const a = Number(compare.a);
    const b = Number(compare.b);
    const dir = a > b ? 'up' : a < b ? 'down' : 'same';
    const good = dir === 'same' ? 'grey' : dir === compare.good ? 'good' : 'bad';
    const arrow = dir === 'up' ? '▲' : dir === 'down' ? '▼' : '=';
    cmp = (
      <div className={`bn-cmp ${good}`}>
        <span aria-hidden="true">{arrow}</span> {compare.label}: {compare.value}
        <span className="sr-only"> ({t.charts[dir === 'up' ? 'up' : dir === 'down' ? 'down' : 'same']})</span>
        {dir !== 'same' && <span aria-hidden="true"> {t.charts[dir]}</span>}
      </div>
    );
  }
  const inner = (
    <>
      <div className="bn-label">{label}</div>
      {value !== undefined && (
        <div className={`bn-value num${signal ? ` ${signal}` : ''}`}>
          {prefix && <span className="bn-pre" aria-label={prefix === '≥' ? t.common.atLeast : undefined}>{prefix} </span>}
          {value}
        </div>
      )}
      {lines && (
        <div className="bn-lines">
          {/* A per-currency detail (count, tons) sits on its own line under the amount, never after it (ui-fixes A1). */}
          {lines.length ? lines.map((l) => (typeof l === 'string' ? <div key={l} className="bn-line num">{l}</div> : (
            <div key={l.main} className="bn-line-group">
              <div className="bn-line num">{l.main}</div>
              <div className="bn-sub">{l.sub}</div>
            </div>
          ))) : <div className="bn-line">{t.common.dash}</div>}
          {lines.length > 1 && <div className="bn-sub">{t.common.currencyNote}</div>}
        </div>
      )}
      {sub && <div className="bn-sub">{sub}</div>}
      {cmp}
    </>
  );
  const target = href || to;
  return target ? <Link to={target} className="bignum link">{inner}</Link> : <div className="bignum">{inner}</div>;
}

/** Several big numbers in a row, separated by vertical lines (desktop) or a 2-column grid (phone). */
export function BigNumbers({ children, cols }) {
  return <div className={`bignums${cols ? ` c${cols}` : ''}`}>{children}</div>;
}
