// Calendar ranges for the period chips (query parameters only; no business numbers are computed here).
import { shiftDate, todayIso } from './format.js';

const pad = (n) => String(n).padStart(2, '0');
const iso = (y, m, d) => `${y}-${pad(m)}-${pad(d)}`;
const lastDay = (y, m) => new Date(Date.UTC(y, m, 0)).getUTCDate();

/** ISO weekday 1..7 (Monday = 1) of an ISO date. */
function weekday(isoDate) {
  const [y, m, d] = isoDate.split('-').map(Number);
  return ((new Date(Date.UTC(y, m - 1, d)).getUTCDay() + 6) % 7) + 1;
}

/** @returns {{from: string, to: string}} for week | month | lastMonth | year, relative to `today`. */
export function periodRange(period, today = todayIso()) {
  const [y, m] = today.split('-').map(Number);
  switch (period) {
    case 'week': {
      const from = shiftDate(today, -(weekday(today) - 1));
      return { from, to: shiftDate(from, 6) };
    }
    case 'lastMonth': {
      const py = m === 1 ? y - 1 : y;
      const pm = m === 1 ? 12 : m - 1;
      return { from: iso(py, pm, 1), to: iso(py, pm, lastDay(py, pm)) };
    }
    case 'quarter': {
      const qm = Math.floor((m - 1) / 3) * 3 + 1;
      return { from: iso(y, qm, 1), to: iso(y, qm + 2, lastDay(y, qm + 2)) };
    }
    case 'year':
      return { from: iso(y, 1, 1), to: iso(y, 12, 31) };
    case 'month':
    default:
      return { from: iso(y, m, 1), to: iso(y, m, lastDay(y, m)) };
  }
}

/** The order report for all open orders: the report period is limited to 5 years, so "all" is the last 5 years. */
export function allOrdersLink(today = todayIso()) {
  return `/reports/orders?period=custom&from=${shiftDate(today, -1825)}&to=${today}`;
}

/** Monday of the week before the one containing `today`. */
export function lastWeekStart(today = todayIso()) {
  return shiftDate(shiftDate(today, -(weekday(today) - 1)), -7);
}
