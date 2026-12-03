import { t } from '../../i18n/tr.js';
import { formatNumber, formatTons } from '../../lib/format.js';
import { clampPct, widthPct } from './scale.js';

const TONE = { won: 'won', missed: 'missed', open: 'open', other: 'other' };

/**
 * "Where did the quoted tons go?" (web-redesign 6.1): one 28 px bar, segments Kazanıldı (green), Kaçtı (red), Açık (grey) and
 * Diğer (light grey). Each width is segment tons / quoted tons (display scaling). The label sits inside a segment from 14 % width,
 * otherwise under the bar. The backend guarantees the segments add up to `quoted` (BE-16); nothing is added up here.
 * @param {{quoted: {tons: string, incomplete?: boolean, count: number}, segments: {key: 'won'|'missed'|'open'|'other', label: string, tons: string, incomplete?: boolean}[], ariaLabel?: string}} props
 */
export default function OutcomeBar({ quoted, segments, ariaLabel }) {
  const title = t.charts.outcome(formatNumber(quoted.tons, 1), quoted.count);
  const shown = segments.filter((s) => Number(s.tons) > 0);
  if (!Number(quoted.tons) || shown.length === 0) {
    return (
      <div className="obar">
        <h3>{title}</h3>
        <p className="small">{t.charts.noData}</p>
      </div>
    );
  }
  const items = shown.map((s) => ({ ...s, pct: clampPct(widthPct(s.tons, quoted.tons)), text: `${s.label} ${formatTons(s.tons, { incomplete: s.incomplete })}` }));
  return (
    <div className="obar">
      <h3>{title}</h3>
      <div className="ob-bar" role="img" aria-label={ariaLabel || `${title} ${items.map((s) => s.text).join(', ')}`}>
        {items.map((s) => (
          <span key={s.key} className={`ob-seg ${TONE[s.key] || 'other'}`} style={{ width: `${s.pct}%` }}>
            {s.pct >= 14 && <span className="ob-in">{s.text}</span>}
          </span>
        ))}
      </div>
      <div className="ob-under">
        {items.filter((s) => s.pct < 14).map((s) => (
          <span key={s.key} className={`ob-out ${TONE[s.key] || 'other'}`}>{s.text}</span>
        ))}
      </div>
      <div className="sr-only">
      <table>
        <caption>{title}</caption>
        <tbody>
          {items.map((s) => (
            <tr key={s.key}><th scope="row">{s.label}</th><td>{formatTons(s.tons, { incomplete: s.incomplete })}</td></tr>
          ))}
        </tbody>
      </table>
      </div>
    </div>
  );
}
