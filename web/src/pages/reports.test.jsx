import { describe, expect, it } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import trSource from '../i18n/tr.js?raw';
import { MANAGER, REP, mockApi, renderApp, sessionFor } from '../test/utils.jsx';

const missedBody = {
  summary: {
    missed: { count: 3, tons: { tons: '55.5', incomplete: 1 }, value: [{ currency: 'USD', value: '1540000' }, { currency: 'EUR', value: '200' }] },
    lost: { count: 2 }, expired: { count: 1 }, recoverable: 1, requoted: 0, expiredNotClosed: 1, withoutFollowUp: 1,
    missedByCurrency: [
      { currency: 'USD', count: 12, tons: '420', tonsIncomplete: 2, value: '1540000' },
      { currency: 'EUR', count: 3, tons: '50', tonsIncomplete: 0, value: '200000' },
    ],
  },
  reasons: [{ reason: 'PRICE', ourSide: false, count: 2, tons: { tons: '30.0', incomplete: 0 } }],
  filterOptions: {
    reasons: ['PRICE', 'COMPETITOR'], competitorOrigins: ['CN', 'TR_DOMESTIC'], countries: ['DE'],
    reps: [{ repId: 'u-rep', repName: 'Ayşe Yılmaz' }],
  },
  list: {
    items: [{
      quoteId: 'q1', quoteNo: 'Q-1', customerId: 'c1', customer: 'Acme GmbH', country: 'DE', repId: 'u-rep', rep: 'Ayşe Yılmaz',
      missedAt: '2026-11-03', status: 'LOST', reason: 'PRICE', tons: '30', value: '1000', currency: 'USD',
    }],
    page: 0, size: 50, totalItems: 1,
  },
};

const lastMissed = (calls) => calls.filter((c) => c.path === '/api/reports/missed').at(-1);

describe('Satış temsilcisi wording', () => {
  it('tr.js never says "Satışçı"', () => {
    expect(trSource).not.toMatch(/satışçı/i);
    expect(trSource).toContain('Satış temsilcisi');
  });
});

describe('Kaçan satışlar', () => {
  const setup = () => mockApi({ ...sessionFor(MANAGER), 'GET /api/users/options': [200, []], 'GET /api/reports/missed': missedBody });

  it('shows one row per currency with the caption', async () => {
    setup();
    renderApp('/reports/missed');
    expect(await screen.findByText('12 teklif · ≥ 420,0 t')).toBeInTheDocument();
    expect(screen.getByText('1.540.000 USD')).toBeInTheDocument();
    expect(screen.getByText('3 teklif · 50,0 t')).toBeInTheDocument();
    expect(screen.getByText('200.000 EUR')).toBeInTheDocument();
    expect(screen.getByText('Farklı para birimindeki teklifler ayrı gösterilir, toplanmaz.')).toBeInTheDocument();
  });

  it('links the quote and the rep from a row', async () => {
    setup();
    renderApp('/reports/missed');
    await screen.findAllByRole('table');
    const table = document.body;
    // the row link is the quote (it opens the side panel; Ctrl/middle click opens the page), the rep keeps its own link
    expect(within(table).getByRole('link', { name: /^Acme GmbH/ })).toHaveAttribute('href', '/quotes/q1');
    expect(within(table).getByRole('link', { name: 'Ayşe Yılmaz' })).toHaveAttribute('href', '/reps/u-rep');
  });

  it('toggles the sort on a header click, sets aria-sort and shows the currency hint', async () => {
    const calls = setup();
    const user = userEvent.setup();
    renderApp('/reports/missed');
    await screen.findByText('Farklı para birimindeki teklifler ayrı gösterilir, toplanmaz.');
    expect(lastMissed(calls).params.sort).toBeUndefined();
    await user.click(screen.getByRole('button', { name: 'Tutar' }));
    await waitFor(() => expect(lastMissed(calls).params).toMatchObject({ sort: 'value', dir: 'desc', page: '0' }));
    expect(screen.getByText('Tutar sıralaması para birimine göre gruplanır.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Tutar' }).closest('th')).toHaveAttribute('aria-sort', 'descending');
    await user.click(screen.getByRole('button', { name: 'Tutar' }));
    await waitFor(() => expect(lastMissed(calls).params).toMatchObject({ sort: 'value', dir: 'asc' }));
    await user.click(screen.getByRole('button', { name: 'Müşteri' }));
    await waitFor(() => expect(lastMissed(calls).params).toMatchObject({ sort: 'customer', dir: 'asc', page: '0' }));
  });

  it('sends a chosen filter to the API and can clear it', async () => {
    const calls = setup();
    const user = userEvent.setup();
    renderApp('/reports/missed');
    await screen.findByText('Farklı para birimindeki teklifler ayrı gösterilir, toplanmaz.');
    await user.selectOptions(screen.getByLabelText('Rakip'), 'CN');
    await waitFor(() => expect(lastMissed(calls).params.competitor).toBe('CN'));
    await user.selectOptions(screen.getByLabelText('Satış temsilcisi'), 'u-rep');
    await waitFor(() => expect(lastMissed(calls).params.repId).toBe('u-rep'));
    await user.click(screen.getByRole('button', { name: 'Filtreleri temizle' }));
    await waitFor(() => expect(lastMissed(calls).params.competitor).toBeUndefined());
    expect(lastMissed(calls).params.repId).toBeUndefined();
  });

  it('restores filters and sort from the URL', async () => {
    const calls = setup();
    renderApp('/reports/missed?reason=PRICE&sort=tons&dir=asc');
    await screen.findByText('Farklı para birimindeki teklifler ayrı gösterilir, toplanmaz.');
    expect(lastMissed(calls).params).toMatchObject({ reason: 'PRICE', sort: 'tons', dir: 'asc' });
    expect(screen.getByLabelText('Neden')).toHaveValue('PRICE');
  });
});

describe('Rep page', () => {
  const perf = {
    reps: [{
      repId: 'u-rep', repName: 'Ayşe Yılmaz', active: true,
      overall: {
        sent: { count: 5, tons: { tons: '40', incomplete: 0 }, value: [] },
        won: { count: 2, tons: { tons: '20', incomplete: 0 }, value: [{ currency: 'USD', value: '9000' }] },
        missed: { missed: { count: 1, tons: { tons: '5', incomplete: 0 }, value: [] } },
        followUpsLogged: 7, rates: { winRate: '0.4' },
      },
      buckets: [],
    }],
  };
  const openQuote = {
    id: 'q9', quoteNo: 'Q-2026-00009', revisionNo: 1, status: 'SENT', customer: { id: 'c9', name: 'Beta Ltd', countryCode: 'DE' },
    currency: 'USD', quoteTotal: '500', totalTons: '1', tonsIncomplete: false,
  };

  it('renders for a manager with figures, open quotes and pre-filtered report links', async () => {
    const calls = mockApi({
      ...sessionFor(MANAGER),
      'GET /api/reports/rep-performance': perf,
      'GET /api/quotes/team': { items: [openQuote], page: 0, size: 20, totalItems: 1 },
    });
    renderApp('/reps/u-rep');
    expect(await screen.findByRole('heading', { name: 'Ayşe Yılmaz' })).toBeInTheDocument();
    expect(await screen.findByText('Beta Ltd', { exact: false })).toBeInTheDocument();
    expect(screen.getAllByRole('link', { name: /Beta Ltd/ })).toHaveLength(1);
    expect(screen.getByRole('link', { name: 'Kaçan satışları' }).getAttribute('href')).toMatch(/^\/reports\/missed\?.*repId=u-rep/);
    expect(screen.getByRole('link', { name: 'Kazanılan satışları' }).getAttribute('href')).toMatch(/^\/reports\/won\?.*repId=u-rep/);
    // The team endpoint takes the open statuses as a list (BE-03); paged 20 per page.
    expect(calls.find((c) => c.path === '/api/quotes/team').params).toMatchObject({ ownerId: 'u-rep', size: '20', page: '0' });
    expect(calls.find((c) => c.path === '/api/quotes/team').search).toMatch(/status=DRAFT&status=SENT&status=NEGOTIATING/);
    expect(calls.find((c) => c.path === '/api/reports/rep-performance').params.repId).toBe('u-rep');
  });

  it('uses my-open for the rep\'s own page', async () => {
    const calls = mockApi({
      ...sessionFor(REP),
      'GET /api/reports/rep-performance': perf,
      'GET /api/quotes/my-open': { items: [openQuote], page: 0, size: 50, totalItems: 1 },
    });
    renderApp('/reps/u-rep');
    expect(await screen.findByRole('link', { name: /Beta Ltd/ })).toHaveAttribute('href', '/quotes/q9');
    expect(calls.some((c) => c.path === '/api/quotes/team')).toBe(false);
  });

  it('blocks a rep from another rep\'s page without calling the API', async () => {
    const calls = mockApi({ ...sessionFor(REP), 'GET /api/reports/rep-performance': perf });
    renderApp('/reps/u-other');
    expect(await screen.findByText('Bu işlem için yetkiniz yok.')).toBeInTheDocument();
    expect(calls.some((c) => c.path === '/api/reports/rep-performance')).toBe(false);
  });
});
