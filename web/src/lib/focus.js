// Display helpers of Bugün (docs/features/web-redesign.md 4.2): reason texts and the quick Ertele dates.
// No business rule lives here: the group, the reason and `consecutivePostpones` all come from the API (BE-12, BE-13).
import { t } from '../i18n/tr.js';
import { shiftDate, todayIso } from './format.js';

/** 0 = Monday ... 6 = Sunday of an ISO date. */
export function weekdayIndex(iso) {
  const [y, m, d] = iso.split('-').map(Number);
  return (new Date(Date.UTC(y, m - 1, d)).getUTCDay() + 6) % 7;
}

/** Weekday name from the Turkish table, never from the browser locale. */
export const weekdayName = (iso) => t.dates.weekdaysLong[weekdayIndex(iso)];

/** "24.11" for the quick Ertele menu items. */
export const dayMonth = (iso) => `${iso.slice(8, 10)}.${iso.slice(5, 7)}`;

/**
 * The reason line of one focus item. Returns { text, tone } where tone is 'bad' (red), 'attention' (amber), 'muted' or 'ink'.
 * `reason.code` decides everything; `days` and `date` are the API's numbers.
 */
export function reasonOf(reason) {
  if (!reason) return { text: '', tone: 'muted' };
  const { code, days, date } = reason;
  const r = t.today.reason;
  switch (code) {
    case 'OVERDUE':
      return { text: r.overdue(days), tone: 'bad' };
    case 'FOLLOW_UP_TODAY':
      return { text: r.followToday, tone: 'ink' };
    case 'FOLLOW_UP_ON':
      return { text: r.followOn(date ? weekdayName(date) : ''), tone: 'muted' };
    case 'EXPIRES_TODAY':
      return { text: r.expiresToday, tone: 'attention' };
    case 'EXPIRES_ON':
      return { text: r.expiresOn(date ? weekdayName(date) : ''), tone: 'attention' };
    case 'EXPIRED':
      return { text: r.expired(days), tone: 'muted' };
    default:
      return { text: '', tone: 'muted' };
  }
}

/** First Monday after `iso` ("Gelecek pazartesi"). */
export function nextMonday(iso) {
  return shiftDate(iso, 7 - weekdayIndex(iso));
}

/**
 * Quick Ertele choices of one quote: tomorrow and next Monday. A date after `validUntil` is replaced by
 * "Geçerlilik sonu (date)" (shown once). Empty when validity ends today or earlier (D8: no later date is valid).
 * @returns {{key: string, label: string, date: string}[]}
 */
export function postponeChoices(validUntil, today = todayIso(), formatFull = (d) => d) {
  if (validUntil && validUntil <= today) return [];
  const tomorrow = shiftDate(today, 1);
  const monday = nextMonday(today);
  const base = [
    { key: 'tomorrow', date: tomorrow, label: t.today.postponeTomorrow(weekdayName(tomorrow), dayMonth(tomorrow)) },
    { key: 'monday', date: monday, label: t.today.postponeMonday(dayMonth(monday)) },
  ];
  const out = [];
  for (const c of base) {
    if (validUntil && c.date > validUntil) {
      if (!out.some((x) => x.date === validUntil)) out.push({ key: 'end', date: validUntil, label: t.today.postponeEnd(formatFull(validUntil)) });
    } else if (!out.some((x) => x.date === c.date)) out.push(c);
  }
  return out;
}

const WHO_KEY = 'app.today.who';

/** The manager's last "who" choice on this device (Q89): { who: 'team'|'me'|'rep', repId? }. Default Ekip. */
export function readWho() {
  try {
    const v = JSON.parse(localStorage.getItem(WHO_KEY) || 'null');
    if (v && ['team', 'me', 'rep'].includes(v.who) && (v.who !== 'rep' || v.repId)) return v;
  } catch {
    // a broken value falls back to the default
  }
  return { who: 'team' };
}

export function saveWho(who, repId) {
  localStorage.setItem(WHO_KEY, JSON.stringify(who === 'rep' ? { who, repId } : { who }));
}
