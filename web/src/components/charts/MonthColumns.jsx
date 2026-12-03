import { useIsPhone } from '../../lib/hooks.js';
import { t } from '../../i18n/tr.js';
import { formatTons } from '../../lib/format.js';
import { clampPct, maxOf, widthPct } from './scale.js';

const tonsText = (f) => formatTons(f.tons, { incomplete: f.incomplete > 0 || f.incomplete === true });
const monthName = (m) => t.dates.monthsShort[Number(m.slice(5, 7)) - 1];

/**
 * Won and missed tons per month (web-redesign 6.1, Q84). Desktop: a pair of columns per month (green / red), the value printed
 * above each column, the month under the pair; the last month's columns carry the words "Kazanılan" / "Kaçan" instead of a
 * legend. Phone: one block per month (newest first) with two labelled bars. Heights are value / largest value (display only).
 * @param {{months: {month: string, won: {tons: string, incomplete?: number|boolean}, missed: {tons: string, incomplete?: number|boolean}}[], ariaLabel: string}} props
 */
export default function MonthColumns({ months, ariaLabel }) {
  const phone = useIsPhone();
  if (!months?.length) return <p className="small">{t.charts.noData}</p>;
  const max = maxOf(months.flatMap((m) => [m.won.tons, m.missed.tons]));
  if (max === 0) return <p className="small">{t.charts.noData}</p>;
  const table = (
    <div className="sr-only">
      <table>
      <caption>{ariaLabel}</caption>
      <thead>
        <tr><th scope="col" /><th scope="col">{t.charts.won}</th><th scope="col">{t.charts.missed}</th></tr>
      </thead>
      <tbody>
        {months.map((m) => (
          <tr key={m.month}><th scope="row">{m.month.slice(0, 7)}</th><td>{tonsText(m.won)}</td><td>{tonsText(m.missed)}</td></tr>
        ))}
      </tbody>
    </table>
      </div>
  );
  if (phone) {
    return (
      <div className="mcols-phone">
        <div role="img" aria-label={ariaLabel}>
          {[...months].reverse().map((m) => (
            <div key={m.month} className="mc-block">
              <h3>{t.dates.months[Number(m.month.slice(5, 7)) - 1]} {m.month.slice(0, 4)}</h3>
              {[['won', t.charts.won], ['missed', t.charts.missed]].map(([k, name]) => (
                <div key={k} className="mc-row">
                  <span className="mc-name">{name} <span className="num">{tonsText(m[k])}</span></span>
                  <span className="bl-track"><span className={`bl-fill ${k}`} style={{ width: `${clampPct(widthPct(m[k].tons, max))}%` }} /></span>
                </div>
              ))}
            </div>
          ))}
        </div>
        {table}
      </div>
    );
  }
  const H = 160;
  return (
    <div className="mcols">
      <div className="mc-chart" role="img" aria-label={ariaLabel}>
        {months.map((m, i) => {
          const lastOne = i === months.length - 1;
          const pair = [['won', t.charts.won], ['missed', t.charts.missed]];
          const showYear = i === 0 || m.month.slice(5, 7) === '01';
          return (
            <div key={m.month} className="mc-pair">
              <div className="mc-cols" style={{ height: H }}>
                {pair.map(([k, name]) => (
                  <div key={k} className="mc-col">
                    {lastOne && <span className="mc-word">{name}</span>}
                    <span className="mc-val num">{tonsText(m[k]).replace(' t', '')} t</span>
                    <span className={`mc-bar ${k}`} style={{ height: `${Math.round((clampPct(widthPct(m[k].tons, max)) / 100) * (H - 40))}px` }} />
                  </div>
                ))}
              </div>
              <div className="mc-month">{monthName(m.month)}{showYear && <div className="mc-year">{m.month.slice(0, 4)}</div>}</div>
            </div>
          );
        })}
      </div>
      {table}
    </div>
  );
}

