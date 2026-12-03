// The only components that format numbers for display (spec 2.2/2.3).
import {
  formatContainers,
  formatDate,
  formatDateTime,
  formatMoney,
  formatMoneyList,
  formatPercent,
  formatPricePerTon,
  formatTons,
} from '../lib/format.js';
import { t } from '../i18n/tr.js';

export const MoneyText = ({ value, currency, decimals = 0, tryNote }) => (
  <span className="num">
    {formatMoney(value, currency, decimals)}
    {tryNote && currency === 'TRY' && <small className="small"> {t.common.kdvExcluded}</small>}
  </span>
);

/** One line per currency, never summed. */
export function MoneyLines({ list, decimals = 0 }) {
  const lines = formatMoneyList(list, decimals);
  if (lines.length === 0) return <>{t.common.dash}</>;
  return (
    <>
      {lines.map((l) => (
        <span className="l2 num" key={l} style={{ display: 'block' }}>
          {l}
        </span>
      ))}
    </>
  );
}

export const TonsText = ({ value, incomplete, decimals = 1, note }) => (
  <span className="num">
    {formatTons(value, { incomplete, decimals })}
    {incomplete && note && <small className="small"> {t.common.tonsIncomplete}</small>}
  </span>
);

export const ContainerText = ({ value, incomplete }) => <span className="num">{formatContainers(value, incomplete)}</span>;
export const PriceText = ({ value, currency }) => <span className="num">{formatPricePerTon(value, currency)}</span>;
export const PercentText = ({ value, decimals = 0 }) => <span className="num">{formatPercent(value, decimals)}</span>;
export const DateText = ({ value }) => <span className="num">{formatDate(value)}</span>;
export const DateTimeText = ({ value }) => <span className="num">{formatDateTime(value)}</span>;

/** Win rate: null shows "—" with the hint "en az 5 sonuçlanmış teklif gerekir". */
export function WinRate({ value }) {
  if (value === null || value === undefined) {
    return (
      <span title={t.common.winRateHint}>
        {t.common.dash} <small className="small">{t.common.winRateHint}</small>
      </span>
    );
  }
  return <PercentText value={value} />;
}
