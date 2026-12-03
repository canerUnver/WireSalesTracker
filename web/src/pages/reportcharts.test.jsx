import { describe, expect, it } from 'vitest';
import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MANAGER, mockApi, renderApp, sessionFor } from '../test/utils.jsx';

const reason = (r, tons) => ({ reason: r, ourSide: false, count: 2, tons: { tons: String(tons), incomplete: 0 } });
const REASONS = ['PRICE', 'LEAD_TIME', 'COMPETITOR', 'SPEC_NOT_AVAILABLE', 'PAYMENT_TERMS', 'MOQ_QUANTITY', 'PROJECT_CANCELLED', 'FREIGHT_LOGISTICS', 'COMPLIANCE'];
const missed = {
  summary: {
    missed: { count: 18, tons: { tons: '90', incomplete: 0 }, value: [] }, lost: { count: 10 }, expired: { count: 8 }, recoverable: 1, requoted: 0,
    expiredNotClosed: 0, withoutFollowUp: 0, missedByCurrency: [],
  },
  reasons: REASONS.map((r, i) => reason(r, 90 - i * 5)),
  filterOptions: { reasons: [], competitorOrigins: [], countries: [], reps: [] },
  list: { items: [{ quoteId: 'q1', quoteNo: 'Q-1', customerId: 'c1', customer: 'Acme', country: 'DE', repId: 'r', rep: 'R', missedAt: '2026-03-03', status: 'LOST', reason: 'PRICE', tons: '3', value: '1', currency: 'USD' }], page: 0, size: 50, totalItems: 1 },
  buckets: [{ bucketStart: '2026-02-01', missed: { tons: { tons: '40', incomplete: 0 } } }, { bucketStart: '2026-03-01', missed: { tons: { tons: '50', incomplete: 0 } } }],
};
// BE-15: every month of the range, won and missed tons side by side.
const monthly = { period: { from: '2026-01-01', to: '2026-12-31' }, months: [
  { month: '2026-02-01', won: { tons: '100', incomplete: 0 }, missed: { tons: '40', incomplete: 0 } },
  { month: '2026-03-01', won: { tons: '120', incomplete: 1 }, missed: { tons: '50', incomplete: 0 } },
] };

describe('Kaçan satışlar charts', () => {
  it('shows 7 reasons sorted by tons with the "Diğer 2 neden" row, and month columns for a long period', async () => {
    const calls = mockApi({ ...sessionFor(MANAGER), 'GET /api/users/options': [200, []], 'GET /api/reports/missed': missed, 'GET /api/reports/monthly-tons': monthly });
    renderApp('/reports/missed?period=year');
    const user = userEvent.setup();
    const img = await screen.findByRole('img', { name: /Neden kaybettik\?/ });
    expect(within(img).getAllByText(/ t · 2 teklif$/)).toHaveLength(7);
    await user.click(screen.getByRole('button', { name: 'Diğer 2 neden – göster' }));
    expect(within(screen.getByRole('img', { name: /Neden kaybettik\?/ })).getAllByText(/ t · 2 teklif$/)).toHaveLength(9);
    expect(await screen.findByRole('img', { name: 'Aylara göre kazanılan ve kaçan ton' })).toBeInTheDocument();
    expect(screen.getByText('≥ 120,0 t', { selector: '.mc-val' })).toBeInTheDocument();
    // one call to BE-15 with the page's period; the two-call fallback (won + missed per month) is gone
    expect(calls.filter((c) => c.path === '/api/reports/monthly-tons')).toHaveLength(1);
    expect(calls.find((c) => c.path === '/api/reports/monthly-tons').params).toMatchObject({ from: expect.any(String), to: expect.any(String) });
    expect(calls.some((c) => c.path === '/api/reports/won')).toBe(false);
  });

  it('hides the month columns when the period is one month', async () => {
    mockApi({ ...sessionFor(MANAGER), 'GET /api/users/options': [200, []], 'GET /api/reports/missed': missed });
    renderApp('/reports/missed?period=month');
    await screen.findByRole('img', { name: /Neden kaybettik\?/ });
    expect(screen.queryByRole('img', { name: 'Aylara göre kazanılan ve kaçan ton' })).not.toBeInTheDocument();
  });
});

describe('Satışçı performansı: OutcomeBar (BE-16)', () => {
  const perf = {
    reps: [{
      repId: 'u-rep', repName: 'Ayşe Yılmaz', active: true,
      overall: {
        sent: { count: 5, tons: { tons: '40', incomplete: 0 }, value: [] },
        won: { count: 2, tons: { tons: '20', incomplete: 0 }, value: [] },
        missed: { missed: { count: 1, tons: { tons: '5', incomplete: 0 }, value: [] } },
        followUpsLogged: 7, rates: { winRate: '0.4' },
      },
      buckets: [],
    }],
  };
  const outcome = {
    period: { from: '2026-01-01', to: '2026-12-31' },
    quoted: { count: 40, tons: '1000', incomplete: 0 },
    won: { tons: '600', incomplete: 1 },
    missed: { tons: '300', incomplete: 0, partialShortfall: { tons: '20', incomplete: 0 } },
    open: { tons: '60', incomplete: 0 },
    other: { tons: '40', incomplete: 0 },
  };

  it('draws the cohort bar from quoted-outcome with the rep filter and "≥" for incomplete tons', async () => {
    const calls = mockApi({
      ...sessionFor(MANAGER),
      'GET /api/users/options': [200, []],
      'GET /api/reports/rep-performance': perf,
      'GET /api/reports/quoted-outcome': outcome,
    });
    renderApp('/reports/reps?period=year&repId=u-rep');
    expect(await screen.findByRole('heading', { name: 'Teklif edilen 1.000,0 t (40 teklif) nereye gitti?' })).toBeInTheDocument();
    expect(calls.find((c) => c.path === '/api/reports/quoted-outcome').params).toMatchObject({ repId: 'u-rep' });
    expect(screen.getByText('Kazanıldı ≥ 600,0 t')).toBeInTheDocument();
    expect(screen.getByText('Kaçtı 300,0 t')).toBeInTheDocument();
  });

  it('shows its own error line and keeps the rest of the page when the call fails', async () => {
    mockApi({
      ...sessionFor(MANAGER),
      'GET /api/users/options': [200, []],
      'GET /api/reports/rep-performance': perf,
      'GET /api/reports/quoted-outcome': [500, { code: 'INTERNAL_ERROR' }],
    });
    renderApp('/reports/reps?period=year');
    expect(await screen.findByText('Bu bölüm yüklenemedi.')).toBeInTheDocument();
    expect(screen.getAllByText(/Ayşe Yılmaz/).length).toBeGreaterThan(0);
  });
});
