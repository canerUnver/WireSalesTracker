// The one place where the UI mirrors the date rules of docs/features/date-rules.md.
// The backend enforces them (400 VALIDATION_ERROR); the UI only prevents impossible picks and explains why.
// If the UI and the backend disagree, the backend message wins (it is shown under the field).
// Nothing else in the UI hard-codes a date relation: forms call boundsFor(field, context).
import { t } from '../i18n/tr.js';
import { formatDate, shiftDate, todayIso } from './format.js';

const R = t.dates.reasons;
const N = t.dates.notes;

/** D3 / quote.maxBackdateDays: back-dating window. Default 7 days, the setting allows 1-21. */
export const DEFAULT_BACKDATE_DAYS = 7;
/** Reads `maxBackdateDays` from GET /quotes/defaults (the backend sends it since B3); the default of 7 days if it is missing. */
export function backdateDaysFrom(defaults) {
  const n = Number(defaults?.maxBackdateDays);
  return Number.isInteger(n) && n >= 1 && n <= 21 ? n : DEFAULT_BACKDATE_DAYS;
}

/** The latest of several lower-bound candidates {date, reason, note}; empty candidates are ignored. */
function binding(cands) {
  return cands.filter((c) => c && c.date).reduce((best, c) => (!best || c.date > best.date ? c : best), null);
}

/**
 * Rules by field. Each entry lists the rule IDs of date-rules.md it mirrors and returns
 * { min, max, minReason, maxReason, minNote, maxNote } (ISO dates; any part may be missing).
 * `ctx` always has `today`; other keys are named per rule.
 */
export const DATE_RULES = {
  // D1: inquiryReceivedAt <= today and >= creation date - 14 (creation date = today for a new quote).
  inquiryReceivedAt: {
    ids: ['D1'],
    bounds: ({ today, createdOn }) => ({
      min: shiftDate(createdOn || today, -14),
      minReason: R.inquiryWindow,
      max: today,
      maxReason: R.noFuture,
    }),
  },

  // D2: sentAt >= inquiryReceivedAt. D3: today - backdateDays <= sentAt <= today.
  // D5: a revision's sentAt >= the previous revision's sentAt.
  sentAt: {
    ids: ['D2', 'D3', 'D5'],
    bounds: ({ today, backdateDays = DEFAULT_BACKDATE_DAYS, inquiryReceivedAt, previousSentAt }) => {
      const low = binding([
        { date: shiftDate(today, -backdateDays), reason: R.backdate(backdateDays) },
        { date: inquiryReceivedAt, reason: R.afterInquiry, note: N.inquiryDate },
        { date: previousSentAt, reason: R.afterPreviousRevision, note: N.previousRevision },
      ]);
      return { min: low.date, minReason: low.reason, minNote: low.note, max: today, maxReason: R.noFuture };
    },
  },

  // D10: freightValidUntil >= sentAt (today while sentAt is empty). D11/D12 are soft warnings from the backend.
  freightValidUntil: {
    ids: ['D10'],
    bounds: ({ today, sentAt }) => ({ min: sentAt || today, minReason: R.freightAfterSent, minNote: sentAt ? N.sentDate : undefined }),
  },

  // D8: today <= nextFollowUpDate <= validUntil (send, revise and follow-up). validUntil is only known for a saved
  // quote (follow-up sheet); in the send forms the backend checks the upper bound (validity days are its default).
  nextFollowUpDate: {
    ids: ['D8', 'D15'],
    bounds: ({ today, validUntil }) => ({
      min: today,
      minReason: R.notPast,
      max: validUntil || undefined,
      maxReason: validUntil ? R.afterValidity : undefined,
      maxNote: validUntil ? N.validityEnd : undefined,
    }),
  },

  // D8 for BE-13 (Ertele): today <= new follow-up date <= validUntil.
  followUpReschedule: {
    ids: ['D8'],
    bounds: ({ today, validUntil }) => ({
      min: today,
      minReason: R.notPast,
      max: validUntil || undefined,
      maxReason: validUntil ? R.afterValidity : undefined,
      maxNote: validUntil ? N.validityEnd : undefined,
    }),
  },

  // D16: piDate <= today. D17: piDate >= inquiryReceivedAt.
  piDate: {
    ids: ['D16', 'D17'],
    bounds: ({ today, inquiryReceivedAt }) => ({
      min: inquiryReceivedAt || undefined,
      minReason: R.afterInquiry,
      minNote: inquiryReceivedAt ? N.inquiryDate : undefined,
      max: today,
      maxReason: R.noFuture,
    }),
  },

  // D16: <= today. D17: >= today - 365 (hard; an earlier date than the inquiry is only a soft backend warning).
  advanceReceivedAt: {
    ids: ['D16', 'D17'],
    bounds: ({ today }) => ({ min: shiftDate(today, -365), minReason: R.paymentWindow, max: today, maxReason: R.noFuture }),
  },
  lcReceivedAt: {
    ids: ['D16', 'D17'],
    bounds: ({ today }) => ({ min: shiftDate(today, -365), minReason: R.paymentWindow, max: today, maxReason: R.noFuture }),
  },

  // D3 applied to the list filter: a sent date is never in the future.
  sentFilter: {
    ids: ['D3'],
    bounds: ({ today }) => ({ max: today, maxReason: R.noFuture }),
  },

  // D25: from <= to (DateRangeField). D26: at most 5 years (the backend caps DAY granularity at 366 days itself).
  reportRange: {
    ids: ['D25', 'D26'],
    bounds: () => ({ maxYears: 5 }),
  },
};

/** Bounds of a field. `ctx` carries the values of related fields (see the rule comments above). */
export function boundsFor(field, ctx = {}) {
  const rule = DATE_RULES[field];
  if (!rule) return {};
  const b = rule.bounds({ today: todayIso(), ...ctx });
  return Object.fromEntries(Object.entries(b).filter(([, v]) => v !== undefined));
}

/** "En erken 03.11.2026 (talep tarihi), en geç bugün." Only when a bound is not the obvious "today"; else ''. */
export function boundsHint(b, today = todayIso()) {
  const pieces = [];
  if (b.min && b.minNote) pieces.push(t.dates.hintMin(formatDate(b.min), b.minNote));
  if (b.max && (b.maxNote || pieces.length)) pieces.push(t.dates.hintMax(b.max === today ? N.today : formatDate(b.max), b.max === today ? '' : b.maxNote));
  if (!pieces.length) return '';
  const text = pieces.join(', ');
  return `${text.charAt(0).toUpperCase()}${text.slice(1)}.`;
}

