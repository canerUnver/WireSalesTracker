import { Link } from 'react-router-dom';
import { t } from '../../i18n/tr.js';
import { formatNumber, formatTons } from '../../lib/format.js';
import { clampPct } from './scale.js';

/**
 * Progress against a target (web-redesign 6.1): bar with a 2 px marker at 100 %, "%{attainment}" at the right of the title and
 * "{actual} / {target} t" under it. `attainment` is the ratio string from the API (never calculated here); the bar width is
 * min(ratio, 1) as a drawing size. Without a target: "Hedef girilmemiş." and no bar.
 * @param {{label: string, actual: {tons: string, incomplete?: boolean}, target: {tons: string}|null, attainment?: string|number|null,
 *   projected?: {tons: string, attainment: string|number}|null, href?: string}} props
 */
export default function TargetProgress({ label, actual, target, attainment, projected, href }) {
  const ratio = attainment === null || attainment === undefined ? null : Number(attainment);
  const pct = ratio === null ? null : `%${formatNumber(Math.round(ratio * 100))}`;
  const title = href ? <Link to={href}>{label}</Link> : label;
  if (!target || ratio === null) {
    return (
      <div className="tprog">
        <div className="tp-title"><span>{title}</span></div>
        <p className="small mb0">{t.charts.noTarget}</p>
      </div>
    );
  }
  const exceeded = ratio > 1;
  return (
    <div className="tprog">
      <div className="tp-title">
        <span>{title}</span>
        <strong className="num">{pct}</strong>
      </div>
      <div className="tp-track" role="img" aria-label={`${label}: ${pct}, ${formatTons(actual.tons, { incomplete: actual.incomplete })} / ${formatTons(target.tons)}`}>
        <div className="tp-fill" style={{ width: `${clampPct(Math.min(ratio, 1) * 100)}%` }} />
        <div className="tp-marker" />
      </div>
      <div className="tp-line num">
        <span>{formatTons(actual.tons, { incomplete: actual.incomplete })} / {formatTons(target.tons)}</span>
        {exceeded && <span className="signal good">✓ {t.charts.targetExceeded}</span>}
        {projected && <span className="m">{t.today.projected(formatNumber(projected.tons, 1), formatNumber(Math.round(Number(projected.attainment) * 100)))}</span>}
      </div>
    </div>
  );
}
