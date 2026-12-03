import { useQuery } from '@tanstack/react-query';
import { get } from '../../lib/api.js';

/** True when the period reaches into two or more calendar months (the only case where month columns say more than the big numbers). */
export const spansMonths = (params) => !!params.from && !!params.to && params.from.slice(0, 7) !== params.to.slice(0, 7);

/**
 * Won and missed tons per month from BE-15 (`GET /reports/monthly-tons`): every month of the range is present, same scope
 * and filters as the page. The server answers; nothing is paired or filled in the browser (the two-call fallback is gone).
 * @returns {{months: {month: string, won: object, missed: object}[]|null, isPending: boolean, isError: boolean}}
 */
export function useMonthlyTons(params, enabled) {
  const shared = { from: params.from, to: params.to, repId: params.repId, country: params.country, category: params.category };
  const q = useQuery({ queryKey: ['report', 'monthly-tons', shared], enabled, queryFn: () => get('/reports/monthly-tons', shared) });
  if (!enabled) return { months: null, isPending: false, isError: false };
  return { months: q.data?.months || [], isPending: q.isPending, isError: q.isError };
}
