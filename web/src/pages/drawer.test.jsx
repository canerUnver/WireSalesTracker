import { describe, expect, it } from 'vitest';
import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MANAGER, REP, mockApi, renderApp, sessionFor } from '../test/utils.jsx';

const cust = { id: 'c1', name: 'Acme GmbH', countryCode: 'DE' };
const summary = (id, name = 'Acme GmbH') => ({
  id, quoteNo: `Q-2026-0000${id}`, revisionNo: 1, status: 'SENT', customer: { ...cust, name }, currency: 'USD', quoteTotal: '1000',
  totalTons: '2', tonsIncomplete: false, owner: { id: 'u-rep', fullName: 'Ayşe Yılmaz', active: true },
});
const detail = (id, name = 'Acme GmbH') => ({
  ...summary(id, name), version: 1, containerEstimate: '0.1', incoterm: 'EXW', namedPlace: 'Plant', validUntil: '2026-12-20',
  lines: [{ id: 'l1', lineNo: 1, productCategory: 'GALVANIZED_WIRE', unit: 'TON', quantity: '1', unitPrice: '1000', lineTotal: '1000' }],
  activities: [{ id: 'a1', type: 'SYSTEM', createdAt: '2026-11-10T08:00:00Z' }], revisions: [], warnings: [],
});

describe('side panel of Teklifler', () => {
  it('opens on a row click, shows the record and swaps content with the arrow keys', async () => {
    mockApi({
      ...sessionFor(REP),
      'GET /api/quotes/my-open': { items: [summary('1'), summary('2', 'Beta Tel')], page: 0, size: 50, totalItems: 2 },
      'GET /api/quotes/1': detail('1'),
      'GET /api/quotes/2': detail('2', 'Beta Tel'),
    });
    renderApp('/quotes');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('link', { name: /Acme GmbH/ }));
    const panel = await screen.findByRole('dialog');
    expect(within(panel).getByRole('heading', { name: 'Acme GmbH' })).toBeInTheDocument();
    expect(await within(panel).findByText('1. Galvaniz tel')).toBeInTheDocument();
    expect(within(panel).getByRole('link', { name: 'Tam sayfa aç' })).toHaveAttribute('href', '/quotes/1');
    await user.keyboard('{ArrowDown}');
    expect(await within(await screen.findByRole('dialog')).findByRole('heading', { name: 'Beta Tel' })).toBeInTheDocument();
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('reopens the panel from ?open= in a shared link', async () => {
    mockApi({
      ...sessionFor(REP),
      'GET /api/quotes/my-open': { items: [summary('1')], page: 0, size: 50, totalItems: 1 },
      'GET /api/quotes/1': detail('1'),
    });
    renderApp('/quotes?open=1');
    expect(await screen.findByRole('dialog')).toBeInTheDocument();
  });
});

describe('side panel of Onaylar', () => {
  const approval = (id) => ({
    id, quoteId: 'q1', quoteNo: 'Q-2026-00001', revisionNo: 1, status: 'PENDING', reason: 'Rakip düşük', requestedByName: 'Ayşe Yılmaz',
    createdAt: '2026-11-13T07:00:00Z', customer: cust, lines: [{ lineNo: 1, pricePerTon: '580', listPricePerTon: '600', floorPricePerTon: '590', discountPct: '3.3' }],
    currency: 'USD', quoteTotal: '58000.00', totalTons: '100.000', tonsIncomplete: false, // BE-17
  });
  it('approves from the panel with the existing sheet', async () => {
    const calls = mockApi({
      ...sessionFor(MANAGER),
      'GET /api/price-approvals': { items: [approval('ap1')], page: 0, size: 20, totalItems: 1 },
      'POST /api/price-approvals/ap1/approve': { id: 'ap1' },
    });
    renderApp('/approvals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'İncele' }));
    const panel = await screen.findByRole('dialog');
    expect(within(panel).getByText(/58.000 USD · 100,0 t/)).toBeInTheDocument();
    await user.click(within(panel).getByRole('button', { name: 'Onayla' }));
    const sheet = (await screen.findAllByRole('dialog')).at(-1);
    await user.click(within(sheet).getByRole('button', { name: 'Onayla' }));
    expect(await screen.findByText(/Onaylandı\./)).toBeInTheDocument();
    expect(calls.some((c) => c.path.endsWith('/approve'))).toBe(true);
    // BE-17: the panel reads currency and total from the approval item, never from the quote
    expect(calls.some((c) => c.path === '/api/quotes/q1')).toBe(false);
  });
});

describe('side panel of the report record tables (V3)', () => {
  const missedRow = { quoteId: '1', quoteNo: 'Q-1', customerId: 'c1', customer: 'Acme GmbH', country: 'DE', repId: 'u-rep', rep: 'Ayşe Yılmaz', missedAt: '2026-11-03', status: 'LOST', reason: 'PRICE', tons: '3', value: '1000', currency: 'USD' };
  const missedBody = {
    summary: { missed: { count: 1, tons: { tons: '3', incomplete: 0 }, value: [] }, lost: { count: 1 }, expired: { count: 0 }, recoverable: 0, requoted: 0, expiredNotClosed: 0, withoutFollowUp: 0, missedByCurrency: [] },
    reasons: [{ reason: 'PRICE', ourSide: false, count: 1, tons: { tons: '3', incomplete: 0 } }],
    filterOptions: { reasons: [], competitorOrigins: [], countries: [], reps: [] },
    list: { items: [missedRow], page: 0, size: 50, totalItems: 1 },
    buckets: [],
  };

  it('a Kaçan row opens the quote panel and the row link keeps the full page for a new tab', async () => {
    mockApi({
      ...sessionFor(MANAGER),
      'GET /api/users/options': [200, []],
      'GET /api/reports/missed': missedBody,
      'GET /api/quotes/1': detail('1'),
    });
    renderApp('/reports/missed?period=month');
    const user = userEvent.setup();
    const link = await screen.findByRole('link', { name: /^Acme GmbH/ });
    expect(link).toHaveAttribute('href', '/quotes/1');
    await user.click(link);
    const panel = await screen.findByRole('dialog');
    expect(within(panel).getByRole('heading', { name: 'Acme GmbH' })).toBeInTheDocument();
    expect(within(panel).getByRole('link', { name: 'Tam sayfa aç' })).toHaveAttribute('href', '/quotes/1');
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('a Radar row opens the customer panel', async () => {
    mockApi({
      ...sessionFor(REP),
      'GET /api/reports/reorder-radar': {
        repeatRate: { rate: '0.5', repeatCustomers: 1, customersWithWin: 2 },
        items: [{ customerId: 'c1', customer: 'Acme GmbH', country: 'DE', repId: 'u-rep', rep: 'Ayşe Yılmaz', status: 'DUE', lastWonAt: '2026-01-01', expectedNextOrder: '2026-11-01', daysLate: 5, winsLast12Months: 2, wonTonsLast12Months: '40', hasOpenQuote: false }],
        page: 0, size: 50, totalItems: 1,
      },
      'GET /api/customers/c1': { id: 'c1', name: 'Acme GmbH', countryCode: 'DE', version: 1 },
      'GET /api/customers/c1/contacts': [200, []],
      'GET /api/quotes/mine': { items: [], page: 0, size: 5, totalItems: 0 },
    });
    renderApp('/reports/reorder');
    const user = userEvent.setup();
    const link = await screen.findByRole('link', { name: /^Acme GmbH/ });
    expect(link).toHaveAttribute('href', '/customers/c1');
    await user.click(link);
    const panel = await screen.findByRole('dialog');
    expect(await within(panel).findByRole('link', { name: 'Tam sayfa aç' })).toHaveAttribute('href', '/customers/c1');
  });
});
