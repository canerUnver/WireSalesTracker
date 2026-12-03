import { describe, expect, it } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MANAGER, mockApi, renderApp, sessionFor } from '../test/utils.jsx';

const cust = { id: 'c1', name: 'Acme GmbH', countryCode: 'DE' };
const hoursAgo = (h) => new Date(Date.now() - h * 3600000).toISOString();
const approval = (id, extra = {}) => ({
  id, quoteId: 'q1', quoteNo: 'Q-2026-00001', revisionNo: 1, status: 'PENDING', reason: 'Rakip düşük', requestedByName: 'Ayşe Yılmaz',
  createdAt: hoursAgo(3), customer: cust, currency: 'EUR', quoteTotal: '58000.00', totalTons: '64.000', tonsIncomplete: true,
  lines: [{ lineNo: 1, pricePerTon: '905', listPricePerTon: '937', floorPricePerTon: '920', discountPct: '3.5', lastWonPricePerTon: '905.00', lastWonCurrency: 'USD', lastWonAt: '2026-09-04' }],
  maxDiscountPct: '3.5', maxDiscountPerTon: '32', belowFloor: true, paymentTerms: 'CAD', incoterm: 'CIF', customerWonTons12m: '240',
  ...extra,
});
const page = (items) => ({ items, page: 0, size: 20, totalItems: items.length });
const setup = (items, route = '/approvals') => {
  const calls = mockApi({
    ...sessionFor(MANAGER),
    'GET /api/users/options': [200, [{ id: 'u-rep', fullName: 'Ayşe Yılmaz', active: true }]],
    'GET /api/price-approvals': page(items),
  });
  renderApp(route);
  return calls;
};
const listCalls = (calls) => calls.filter((c) => c.path === '/api/price-approvals');

describe('Onaylar list', () => {
  it('asks for the oldest pending first and shows the decision columns', async () => {
    const calls = setup([approval('ap1')]);
    const row = (await screen.findByRole('link', { name: /Acme GmbH/ })).closest('tr');
    expect(listCalls(calls)[0].params).toMatchObject({ status: 'PENDING', sort: 'createdAt,asc' });
    expect(within(row).getByText('58.000 EUR')).toBeInTheDocument();
    expect(within(row).getByText(/≥ 64,0 t/)).toBeInTheDocument();
    expect(within(row).getByText(/%3,5 · 32 EUR\/t/)).toBeInTheDocument();
    expect(within(row).getByText('taban altı')).toBeInTheDocument();
    expect(within(row).getByText(/CAD · CIF/)).toBeInTheDocument();
    expect(within(row).getByText(/12 ay: 240 t/)).toBeInTheDocument();
    expect(within(row).getByText('3 saat')).toBeInTheDocument();
  });

  it('shows "Yeni müşteri", no red mark and works against a backend without the new fields', async () => {
    setup([
      approval('ap1', { customerWonTons12m: '0', belowFloor: false }),
      { id: 'ap2', quoteId: 'q2', quoteNo: 'Q-2', revisionNo: 1, status: 'PENDING', requestedByName: 'Ali', createdAt: hoursAgo(50), customer: { ...cust, name: 'Beta Ltd' }, lines: [] },
    ]);
    expect(await screen.findByText(/Yeni müşteri/)).toBeInTheDocument();
    expect(screen.queryByText('taban altı')).not.toBeInTheDocument();
    expect(await screen.findByRole('link', { name: /Beta Ltd/ })).toBeInTheDocument();
    expect(screen.getByText('2 gün')).toBeInTheDocument();
  });

  it('decided tabs sort by decision date and show the decider', async () => {
    const calls = setup([approval('ap1', { status: 'APPROVED', decidedAt: '2026-11-20T10:00:00Z', decidedByName: 'Mehmet Kaya' })], '/approvals?view=approved');
    expect(await screen.findByText('Mehmet Kaya')).toBeInTheDocument();
    expect(listCalls(calls)[0].params).toMatchObject({ status: 'APPROVED', sort: 'decidedAt,desc' });
    expect(screen.queryByRole('columnheader', { name: /Bekliyor/ })).not.toBeInTheDocument();
  });

  it('sorts on a column header and the sort comes from the URL on reload', async () => {
    const calls = setup([approval('ap1')]);
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /^Tutar/ }));
    await waitFor(() => expect(listCalls(calls).at(-1).params.sort).toBe('total,desc'));
    await user.click(screen.getByRole('button', { name: /^Tutar/ }));
    await waitFor(() => expect(listCalls(calls).at(-1).params.sort).toBe('total,asc'));
  });

  it('reads sort, filters and search from the URL', async () => {
    const calls = setup([approval('ap1')], '/approvals?sort=maxDiscount&dir=desc&repId=u-rep&country=DE&q=acme');
    await screen.findByRole('link', { name: /Acme GmbH/ });
    expect(listCalls(calls)[0].params).toMatchObject({ sort: 'maxDiscount,desc', repId: 'u-rep', country: 'DE', q: 'acme' });
    expect(screen.getByRole('button', { name: /Satış temsilcisi: Ayşe Yılmaz/ })).toBeInTheDocument();
  });

  it('typing in the search box sends q, and "Filtreleri temizle" resets it', async () => {
    const calls = setup([approval('ap1')]);
    const user = userEvent.setup();
    await user.type(await screen.findByPlaceholderText('Müşteri, teklif no, neden'), 'acme');
    await waitFor(() => expect(listCalls(calls).at(-1).params.q).toBe('acme'));
    await user.click(await screen.findByRole('button', { name: 'Filtreleri temizle' }));
    await waitFor(() => expect(listCalls(calls).at(-1).params.q).toBeUndefined());
  });

  it('the drawer shows the last won price per ton or "Daha önce satış yok"', async () => {
    setup([approval('ap1'), approval('ap2', { customer: { ...cust, name: 'Beta Ltd' }, lines: [{ lineNo: 1, pricePerTon: '580', listPricePerTon: '600', floorPricePerTon: '590', discountPct: '3.3', lastWonPricePerTon: null, lastWonAt: null }] })], '/approvals?open=ap1');
    const panel = await screen.findByRole('dialog');
    // The won price keeps its own currency (USD) although the request is in EUR.
    expect(within(panel).getByText(/905,00 USD\/t · 04\.09\.2026/)).toBeInTheDocument();
    const user = userEvent.setup();
    await user.keyboard('{ArrowDown}');
    expect(await within(await screen.findByRole('dialog')).findByText(/Son kazanılan: Daha önce satış yok/)).toBeInTheDocument();
  });
});
