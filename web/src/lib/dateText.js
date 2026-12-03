// Pure date helpers for DateField / DateRangeField: typed "gg.aa.yyyy" text <-> ISO "yyyy-mm-dd", calendar grids.
// Dates are plain strings; no time zone is involved (UTC arithmetic on whole days).

const pad = (n) => String(n).padStart(2, '0');

export const daysInMonth = (y, m) => new Date(Date.UTC(y, m, 0)).getUTCDate();

/** ISO date for y/m/d, or null when the day does not exist (31.02.2026). */
export function isoFromParts(y, m, d) {
  if (!Number.isInteger(y) || !Number.isInteger(m) || !Number.isInteger(d)) return null;
  if (y < 1900 || y > 2999 || m < 1 || m > 12 || d < 1 || d > daysInMonth(y, m)) return null;
  return `${y}-${pad(m)}-${pad(d)}`;
}

/** "2026-11-14" -> "14.11.2026"; '' for an empty value. */
export function isoToText(iso) {
  if (!iso) return '';
  const [y, m, d] = String(iso).slice(0, 10).split('-');
  return `${d}.${m}.${y}`;
}

/**
 * Reads typed text. Accepted: 14.11.2026, 14/11/2026, 14-11-2026, 14.11.26 (-> 2026), 1.2.2026, 14112026, 141126.
 * @returns {{empty: true} | {iso: string} | {error: 'format'} | {error: 'impossible', text: string}}
 */
export function parseDateText(text) {
  const s = String(text ?? '').trim();
  if (!s) return { empty: true };
  const m = /^(\d{1,2})[./-](\d{1,2})[./-](\d{4}|\d{2})$/.exec(s) || /^(\d{2})(\d{2})(\d{4}|\d{2})$/.exec(s);
  if (!m) return { error: 'format' };
  const d = Number(m[1]);
  const mo = Number(m[2]);
  const y = m[3].length === 2 ? 2000 + Number(m[3]) : Number(m[3]);
  const iso = isoFromParts(y, mo, d);
  if (!iso) return { error: 'impossible', text: `${pad(d)}.${pad(mo)}.${y}` };
  return { iso };
}

/** True when the text carries a full four-digit year (the point at which a typed date is emitted). */
export const hasFullYear = (text) => /[./-]\d{4}$/.test(String(text));

/**
 * Mask for typing: digits only, dots appear by themselves after day and month ("1211" -> "12.11.").
 * Typed or pasted separators (. / -) are kept as dots, so "1.2.2026" and "14/11/2026" work. Deleting never
 * re-adds a dot (`prev` is the text before the keystroke).
 */
export function maskTyping(next, prev = '') {
  const clean = String(next)
    .replace(/[^\d./-]/g, '')
    .replace(/^[./-]+/, '')
    .replace(/([./-])[./-]+/g, '$1');
  const parts = clean.split(/[./-]/);
  const limits = [2, 2, 4];
  const out = [];
  let carry = '';
  for (let i = 0; i < 3; i += 1) {
    let p = carry + (parts[i] ?? '');
    carry = '';
    if (p.length > limits[i]) {
      carry = p.slice(limits[i]);
      p = p.slice(0, limits[i]);
    }
    out.push(p);
  }
  let res = out[0];
  if (out[1] !== '' || parts.length > 1) res += `.${out[1]}`;
  if (out[2] !== '' || parts.length > 2) res += `.${out[2]}`;
  const forward = String(next).length > String(prev).length;
  if (forward && !/[./-]$/.test(res)) {
    if (out[1] === '' && out[0].length === 2) res += '.';
    else if (out[2] === '' && out[1].length === 2) res += '.';
  }
  return res;
}

/** Monday = 0 ... Sunday = 6. */
export function weekdayIndex(iso) {
  const [y, m, d] = iso.split('-').map(Number);
  return (new Date(Date.UTC(y, m - 1, d)).getUTCDay() + 6) % 7;
}

/** Weeks (Monday first) of a month as arrays of 7 ISO dates or null for the days outside the month. */
export function monthWeeks(y, m) {
  const lead = weekdayIndex(`${y}-${pad(m)}-01`);
  const cells = [...Array(lead).fill(null)];
  for (let d = 1; d <= daysInMonth(y, m); d += 1) cells.push(`${y}-${pad(m)}-${pad(d)}`);
  while (cells.length % 7) cells.push(null);
  const weeks = [];
  for (let i = 0; i < cells.length; i += 7) weeks.push(cells.slice(i, i + 7));
  return weeks;
}

/** ISO date moved by whole months; the day is kept or cut to the last day of the target month. */
export function addMonths(iso, n) {
  const [y, m, d] = iso.split('-').map(Number);
  const total = y * 12 + (m - 1) + n;
  const ny = Math.floor(total / 12);
  const nm = (total % 12) + 1;
  return `${ny}-${pad(nm)}-${pad(Math.min(d, daysInMonth(ny, nm)))}`;
}

export const addYears = (iso, n) => addMonths(iso, n * 12);

/** Inclusive number of days from..to (display helper only). */
export function dayCount(from, to) {
  const ms = (iso) => {
    const [y, m, d] = iso.split('-').map(Number);
    return Date.UTC(y, m - 1, d);
  };
  return Math.round((ms(to) - ms(from)) / 86400000) + 1;
}
