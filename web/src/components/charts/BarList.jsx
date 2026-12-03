import { useState } from 'react';
import { Link } from 'react-router-dom';
import { t } from '../../i18n/tr.js';
import { clampPct, maxOf, widthPct } from './scale.js';

/**
 * Horizontal bars (web-redesign 6.1). One row per item: label (+ muted `sub`), a track with a fill of value / max of the shown
 * rows, and `display` printed right after the fill. Values are printed on every bar (no legend, no hover-only data).
 * After `limit` rows a ghost row "Diğer {n} {noun} – göster" expands the rest; nothing is summed.
 * @param {{items: {key: string, label: string, sub?: string, value: string|number, display: string, href?: string, onClick?: () => void}[],
 *   tone?: 'neutral'|'won'|'missed', limit?: number, sort?: 'desc'|'none', noun?: string, ariaLabel: string}} props
 */
export default function BarList({ items, tone = 'neutral', limit = 7, sort = 'desc', noun = '', ariaLabel }) {
  const [all, setAll] = useState(false);
  const list = sort === 'desc' ? [...items].sort((a, b) => Number(b.value) - Number(a.value)) : items;
  if (list.length === 0) return <p className="small">{t.charts.noData}</p>;
  const shown = all ? list : list.slice(0, limit);
  const max = maxOf(shown.map((i) => i.value));
  const hidden = list.length - shown.length;
  return (
    <div className={`barlist ${tone}`}>
      <div role="img" aria-label={`${ariaLabel}: ${list.slice(0, 3).map((i) => `${i.label} ${i.display}`).join(', ')}`}>
        {shown.map((i) => {
          const body = (
            <>
              <span className="bl-label">
                {i.label}
                {i.sub && <span className="bl-sub">{i.sub}</span>}
              </span>
              <span className="bl-bar">
                <span className="bl-track">
                  <span className="bl-fill" style={{ width: `${clampPct(widthPct(i.value, max))}%` }} />
                </span>
                <span className="bl-val num">{i.display}</span>
              </span>
            </>
          );
          if (i.href) return <Link key={i.key} className="bl-row" to={i.href}>{body}</Link>;
          if (i.onClick) return <button key={i.key} type="button" className="bl-row" onClick={i.onClick}>{body}</button>;
          return <div key={i.key} className="bl-row">{body}</div>;
        })}
      </div>
      {hidden > 0 && (
        <button type="button" className="btn ghost sm" onClick={() => setAll(true)}>
          {t.charts.more(hidden, noun)}
        </button>
      )}
      <div className="sr-only">
      <table>
        <caption>{ariaLabel}</caption>
        <tbody>
          {list.map((i) => (
            <tr key={i.key}><th scope="row">{i.label}</th><td>{i.display}</td></tr>
          ))}
        </tbody>
      </table>
      </div>
    </div>
  );
}
