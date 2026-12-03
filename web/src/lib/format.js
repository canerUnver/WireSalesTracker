// Display formatting only (spec 2.3). The app never adds, subtracts or divides API numbers.
import { t } from '../i18n/tr.js';
import { countryName as lookupCountry } from '../i18n/countries.js';

const cache = new Map();
function nf(min, max, style) {
  const key = `${min}/${max}/${style || ''}`;
  if (!cache.has(key)) {
    cache.set(
      key,
      new Intl.NumberFormat('tr-TR', { minimumFractionDigits: min, maximumFractionDigits: max, ...(style ? { style } : {}) }),
    );
  }
  return cache.get(key);
}

/** "1.245.300" / "12.450,00". Returns "—" for null or non-numeric input. */
export function formatNumber(value, decimals = 0) {
  if (value === null || value === undefined || value === '') return t.common.dash;
  const n = Number(value);
  if (Number.isNaN(n)) return t.common.dash;
  return nf(decimals, decimals).format(n);
}

export const currencyLabel = (code) => (code === 'TRY' ? 'TL' : code || '');

/** "12.450,00 USD"; TRY is shown as TL. decimals: 2 on quotes and forms, 0 on lists and reports. */
export function formatMoney(value, currency, decimals = 0) {
  if (value === null || value === undefined || value === '') return t.common.dash;
  return `${formatNumber(value, decimals)} ${currencyLabel(currency)}`.trim();
}

const CURRENCY_ORDER = ['USD', 'EUR', 'TRY'];
/** A money list [{currency, value}] -> one string per currency in the order USD, EUR, TL. Never summed. */
export function formatMoneyList(list, decimals = 0) {
  if (!list || list.length === 0) return [];
  return [...list]
    .sort((a, b) => CURRENCY_ORDER.indexOf(a.currency) - CURRENCY_ORDER.indexOf(b.currency))
    .map((m) => formatMoney(m.value, m.currency, decimals));
}

/** "245,5 t"; "≥ 245,5 t" when the API says the total is incomplete. */
export function formatTons(value, { incomplete = false, decimals = 1 } = {}) {
  if (value === null || value === undefined || value === '') return t.common.dash;
  return `${incomplete ? '≥ ' : ''}${formatNumber(value, decimals)} t`;
}

/** "≈ 2,4 konteyner" ("≥" when tons are incomplete). */
export function formatContainers(value, incomplete = false) {
  if (value === null || value === undefined || value === '') return t.common.dash;
  return `${incomplete ? '≥ ' : '≈ '}${formatNumber(value, 1)} ${t.common.container}`;
}

/** "612,00 USD/t" */
export function formatPricePerTon(value, currency) {
  if (value === null || value === undefined || value === '') return t.common.dash;
  return `${formatNumber(value, 2)} ${currencyLabel(currency)}/t`;
}

/** The API sends ratios ("0.5000"); shown as "%50". null -> "—". */
export function formatPercent(ratio, decimals = 0) {
  if (ratio === null || ratio === undefined || ratio === '') return t.common.dash;
  const n = Number(ratio);
  if (Number.isNaN(n)) return t.common.dash;
  return nf(decimals, decimals, 'percent').format(n);
}

/**
 * Takip disiplini "expiredWithoutContact.percent" arrives as percentage points ("21.9"), unlike every other percent
 * (ratio). BE-10 may change it to a ratio ("0.2190"): then point FOLLOW_UP_PERCENT to formatPercent.
 */
export function formatPercentPoints(points, decimals = 1) {
  if (points === null || points === undefined || points === '') return t.common.dash;
  const n = Number(points);
  if (Number.isNaN(n)) return t.common.dash;
  return `%${nf(0, decimals).format(n)}`;
}
export const formatFollowUpPercent = (value) => formatPercentPoints(value);
/** BE-10: `expiredWithoutContact.ratio` ("0.2190") is a ratio like every other percent -> "%21,9". */
export const formatFollowUpRatio = (ratio) => formatPercent(ratio, 1);

/** Discount values arrive as a percent number ("12.5") -> "%12,5". */
export function formatPct(value, decimals = 1) {
  if (value === null || value === undefined || value === '') return t.common.dash;
  return `%${formatNumber(value, decimals)}`;
}

/** "2026-11-12" -> "12.11.2026" (string split: no time-zone shift). */
export function formatDate(iso) {
  if (!iso) return t.common.dash;
  const [y, m, d] = String(iso).slice(0, 10).split('-');
  return `${d}.${m}.${y}`;
}

/** Instant -> "12.11.2026 14:32" in Istanbul time. */
export function formatDateTime(instant) {
  if (!instant) return t.common.dash;
  const parts = new Intl.DateTimeFormat('tr-TR', {
    timeZone: 'Europe/Istanbul',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).formatToParts(new Date(instant));
  const p = Object.fromEntries(parts.map((x) => [x.type, x.value]));
  return `${p.day}.${p.month}.${p.year} ${p.hour}:${p.minute}`;
}

/** Time since an instant in plain words: "Az önce", "3 saat", "2 gün" (display only). */
export function waitingText(instant, now = Date.now()) {
  const hours = Math.floor((now - new Date(instant).getTime()) / 3600000);
  if (!(hours >= 1)) return t.approvals.waitingNow;
  return hours < 24 ? t.approvals.waitingHours(hours) : t.approvals.waitingDays(Math.floor(hours / 24));
}

/** Today in Istanbul as ISO date (the business timezone). */
export function todayIso() {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Istanbul' }).format(new Date());
}

/** Instant (ISO timestamp) -> Istanbul date "yyyy-mm-dd", or '' when missing. */
export function instantToIsoDate(instant) {
  if (!instant) return '';
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Istanbul' }).format(new Date(instant));
}

/** ISO date shifted by whole calendar days (calendar arithmetic on a date string, not on money). */
export function shiftDate(iso, days) {
  const [y, m, d] = iso.split('-').map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d + days));
  return dt.toISOString().slice(0, 10);
}

/** "10–16 Kasım" (same month) or "30 Kasım – 6 Aralık". Display only. */
export function formatDayRange(fromIso, toIso) {
  const part = (iso, opts) => {
    const [y, m, d] = iso.split('-').map(Number);
    return new Intl.DateTimeFormat('tr-TR', { timeZone: 'UTC', ...opts }).format(new Date(Date.UTC(y, m - 1, d)));
  };
  if (fromIso.slice(0, 7) === toIso.slice(0, 7)) return `${part(fromIso, { day: 'numeric' })}–${part(toIso, { day: 'numeric', month: 'long' })}`;
  return `${part(fromIso, { day: 'numeric', month: 'long' })} – ${part(toIso, { day: 'numeric', month: 'long' })}`;
}

/** "Perşembe, 12 Kasım" */
export function formatLongDate(iso) {
  const [y, m, d] = iso.split('-').map(Number);
  return new Intl.DateTimeFormat('tr-TR', { timeZone: 'UTC', weekday: 'long', day: 'numeric', month: 'long' }).format(
    new Date(Date.UTC(y, m - 1, d)),
  );
}

/** "Q-2026-00042" or "Q-2026-00042 / R2" when revisionNo > 1. */
export function formatQuoteNo(quoteNo, revisionNo) {
  return revisionNo > 1 ? `${quoteNo} / R${revisionNo}` : quoteNo;
}

export function countryName(code) {
  return lookupCountry(code);
}

/** Turkish-insensitive text for client-side search ("İstanbul" matches "istanbul", "Çelik" matches "celik"). */
export function normalizeText(s) {
  return String(s ?? '')
    .replace(/İ/g, 'i')
    .replace(/I/g, 'i')
    .toLowerCase()
    .replace(/ı/g, 'i')
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '');
}

/** Whole days from today to an ISO date (display only, for "N gün içinde" labels). */
export function daysUntil(iso) {
  return Math.round((Date.parse(`${iso}T00:00:00Z`) - Date.parse(`${todayIso()}T00:00:00Z`)) / 86400000);
}

/** "3 gün gecikti" / "Bugün" for follow-up overdue days. */
export function overdueText(days) {
  if (days === null || days === undefined) return '';
  return days > 0 ? t.common.daysOverdue(days) : t.common.today;
}

/** "2 gün kaldı" / "Bugün bitiyor" / "süresi doldu". */
export function daysLeftText(days) {
  if (days === null || days === undefined) return '';
  if (days < 0) return t.common.expired;
  if (days === 0) return t.common.endsToday;
  return t.common.daysLeft(days);
}
