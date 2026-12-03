import { useQuery } from '@tanstack/react-query';
import { get } from '../lib/api.js';
import { label, t } from '../i18n/tr.js';
import { formatDate, formatPricePerTon, formatNumber, currencyLabel } from '../lib/format.js';
import { Loading, ErrorState } from './ui.jsx';

function PointList({ title, points }) {
  if (!points || points.length === 0) return null;
  return (
    <div>
      <h3>{title}</h3>
      <ul className="rows" style={{ listStyle: 'none', padding: 0, margin: '4px 0 12px' }}>
        {points.map((p) => (
          <li key={`${p.quoteNo}-${p.date}-${p.pricePerTon}`} className="small" style={{ padding: '4px 0' }}>
            {formatDate(p.date)} · {p.quoteNo} · <b className="num">{formatPricePerTon(p.pricePerTon, p.currency)}</b> · {p.incoterm}
          </li>
        ))}
      </ul>
    </div>
  );
}

/**
 * "Son fiyatlar": last quoted, won and target prices per ton of one customer and product category, plus the
 * country median. All numbers come from the API.
 */
export default function PriceHistory({ customerId, category }) {
  const q = useQuery({
    queryKey: ['price-history', customerId, category],
    queryFn: () => get('/quotes/price-history', { customerId, category }),
    enabled: !!customerId && !!category,
  });
  if (!customerId || !category) return null;
  if (q.isPending) return <Loading rows={3} />;
  if (q.isError) return <ErrorState error={q.error} onRetry={() => q.refetch()} />;
  const h = q.data;
  const empty = !h.quoted?.length && !h.won?.length && !h.target?.length;
  return (
    <div>
      {empty ? (
        <p className="small">{t.form.noHistory}</p>
      ) : (
        <>
          <PointList title={t.form.quoted} points={h.quoted} />
          <PointList title={t.form.won} points={h.won} />
          <PointList title={t.form.target} points={h.target} />
        </>
      )}
      {h.countryMedians?.length > 0 && (
        <div>
          <h3>{t.form.countryMedian(h.medianWindowDays)}</h3>
          <ul style={{ listStyle: 'none', padding: 0, margin: '4px 0 0' }}>
            {h.countryMedians.map((m) => (
              <li key={`${m.currency}-${m.incotermGroup}`} className="small" style={{ padding: '4px 0' }}>
                {t.form.medianLine(`${formatNumber(m.medianPricePerTon, 2)} ${currencyLabel(m.currency)}/t`, label('incotermGroup', m.incotermGroup), m.n)}
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
