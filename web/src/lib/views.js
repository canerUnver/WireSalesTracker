// Saved views of the list pattern (docs/features/web-redesign.md 3.5). Views are fixed presets in code (Q77): the URL key
// `view` selects one, and it only decides which endpoint and parameters are used. No business rule lives here.

export const QUOTE_VIEWS = ['open', 'due', 'expiring', 'won', 'missed', 'all'];
/** Reached from Bugün only (they need BE-14: followUp=overdue|today|week|overdueOld). No tab. */
export const HIDDEN_QUOTE_VIEWS = ['overdue', 'today', 'week', 'old'];
const FOLLOW_UP_PARAM = { overdue: 'overdue', today: 'today', week: 'week', old: 'overdueOld' };
const OPEN_STATUSES = 'DRAFT,SENT,NEGOTIATING';

/**
 * The effective view of the Teklifler URL. Old links keep working (3.5): `?followUp=due` -> due, `?expiring=soon` -> expiring,
 * `?status=X` -> all + the Durum filter.
 */
export function quoteViewOf(filters) {
  const v = filters.view;
  if (v && [...QUOTE_VIEWS, ...HIDDEN_QUOTE_VIEWS].includes(v)) return v;
  if (filters.followUp === 'due') return 'due';
  if (filters.expiring === 'soon') return 'expiring';
  if (filters.status && filters.status !== 'OPEN') return 'all';
  return 'open';
}

/**
 * Endpoint, parameters and default sort of a quote view. `explicitSort` is the default sort that differs from the server's own
 * default, so it must be sent when the URL has no `sort`.
 * @returns {{path: string, params: object, explicitSort?: {sort: string, dir: string}}}
 */
export function quoteViewRequest(view, manager, status) {
  const followUp = (value, sort = 'nextFollowUpDate') => ({
    path: manager ? '/quotes/team' : '/quotes/my-open',
    params: { followUp: value, ...(manager ? { status: OPEN_STATUSES } : {}) },
    explicitSort: { sort, dir: 'asc' },
  });
  switch (view) {
    case 'due':
      return followUp('due');
    case 'expiring':
      return {
        path: manager ? '/quotes/team' : '/quotes/my-open',
        params: { expiring: 'soon', ...(manager ? { status: OPEN_STATUSES } : {}) },
        explicitSort: { sort: 'validUntil', dir: 'asc' },
      };
    case 'won':
      return { path: manager ? '/quotes/team' : '/quotes/mine', params: { status: 'WON' } };
    case 'missed':
      return { path: manager ? '/quotes/team' : '/quotes/mine', params: { status: 'LOST,EXPIRED' } };
    case 'all':
      return { path: manager ? '/quotes/team' : '/quotes/mine', params: { status: status && status !== 'OPEN' ? status : undefined } };
    case 'overdue':
    case 'today':
    case 'week':
    case 'old':
      return followUp(FOLLOW_UP_PARAM[view]);
    case 'open':
    default:
      return {
        path: manager ? '/quotes/team' : '/quotes/my-open',
        params: { status: status && status !== 'OPEN' ? status : manager ? OPEN_STATUSES : undefined },
      };
  }
}

export const CUSTOMER_VIEWS = ['all', 'open', 'top', 'quiet', 'never'];

/** Customers: API parameters and the default sort of each view. */
export function customerViewRequest(view) {
  switch (view) {
    case 'open':
      return { params: { openQuotes: 'true' }, defaultSort: { sort: 'lastQuoteAt', dir: 'desc' } };
    case 'top':
      return { params: {}, defaultSort: { sort: 'wonTons12m', dir: 'desc' } };
    case 'quiet':
      return { params: { lastQuote: 'OVER_180' }, defaultSort: { sort: 'lastQuoteAt', dir: 'asc' } };
    case 'never':
      return { params: { lastQuote: 'NEVER' }, defaultSort: { sort: 'name', dir: 'asc' } };
    case 'all':
    default:
      return { params: {}, defaultSort: { sort: 'name', dir: 'asc' } };
  }
}

export const APPROVAL_VIEWS = { pending: 'PENDING', approved: 'APPROVED', rejected: 'REJECTED' };
