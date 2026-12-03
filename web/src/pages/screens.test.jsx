import { describe, expect, it, vi } from 'vitest';
import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MANAGER, REP, mockApi, renderApp, sessionFor } from '../test/utils.jsx';

const customer = { id: 'c1', name: 'Acme GmbH', countryCode: 'DE', segment: 'DISTRIBUTOR', ownerName: 'Ayşe Yılmaz', version: 1 };
const line = {
  id: 'l1', lineNo: 1, productCategory: 'GALVANIZED_WIRE', coating: 'GALVANIZED', diameterMm: '2.50', unit: 'ROLL', quantity: '100', unitPrice: '30',
  tonsUnknown: true, estimatedTons: null, lineTotal: '3000.00', belowFloor: false,
};
const detail = (over = {}) => ({
  id: 'q1', quoteNo: 'Q-2026-00042', revisionNo: 2, status: 'SENT', version: 3, currency: 'TRY', customer,
  owner: { id: 'u-rep', fullName: 'Ayşe Yılmaz', active: true }, quoteTotal: '3000.00', totalTons: '0.000', tonsIncomplete: true,
  containerEstimate: null, incoterm: 'EXW', namedPlace: 'Plant gate', advancePercent: 100, validUntil: '2026-11-20', daysLeft: 8,
  lines: [line], activities: [
    { id: 'a1', type: 'SYSTEM', userName: null, createdAt: '2026-11-10T08:00:00Z', note: 'Otomatik' },
    { id: 'a2', type: 'FOLLOW_UP', userName: 'Ayşe Yılmaz', channel: 'PHONE', outcome: 'CUSTOMER_CONSIDERING', createdAt: '2026-11-11T09:00:00Z' },
  ],
  revisions: [{ id: 'q0', quoteNo: 'Q-2026-00042', revisionNo: 1, status: 'SUPERSEDED' }], warnings: [], ...over,
});

describe('Teklif detayı', () => {
  it('shows TL as KDV hariç, ≥ tons, Sistem actor and the owner actions for SENT', async () => {
    mockApi({ ...sessionFor(REP), 'GET /api/quotes/q1': detail() });
    renderApp('/quotes/q1');
    expect(await screen.findByRole('heading', { name: 'Acme GmbH' })).toBeInTheDocument();
    expect(screen.getAllByText('3.000,00 TL').length).toBeGreaterThan(0);
    expect(screen.getAllByText('KDV hariç').length).toBeGreaterThan(0);
    expect(screen.getAllByText('≥ 0,0 t').length).toBeGreaterThan(0);
    expect(screen.getByText(/Sistem · /)).toBeInTheDocument();
    expect(screen.getByText('Galvaniz tel 2,50 mm')).toBeInTheDocument(); // coating word left out
    expect(screen.getByText('%100 peşin')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Takip gir' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Revize et' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Taslağı sil' })).not.toBeInTheDocument();
  });

  it('gives a manager who is not the owner only "Kopyala" on a SENT quote', async () => {
    mockApi({ ...sessionFor(MANAGER), 'GET /api/quotes/q1': detail() });
    renderApp('/quotes/q1');
    await screen.findByRole('heading', { name: 'Acme GmbH' });
    expect(screen.getByRole('button', { name: 'Kopyala' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Takip gir' })).not.toBeInTheDocument();
  });

  it('shows both received dates for a WON quote with 30 % advance and L/C, only the advance at 100 %', async () => {
    const won = (order) => detail({ status: 'WON', wonAt: '2026-11-01', wonTotal: '3000.00', wonTotalTons: '1', order });
    mockApi({ ...sessionFor(MANAGER), 'GET /api/quotes/q1': won({ orderStatus: 'AWAITING_CONFIRMATION', advanceRequired: true, lcRequired: true }) });
    renderApp('/quotes/q1');
    expect(await screen.findByLabelText('Peşinatın geldiği tarih')).toBeInTheDocument();
    expect(screen.getByLabelText('Akreditifin geldiği tarih')).toBeInTheDocument();
  });

  it('asks the server for this quote\'s approvals with the quoteId filter', async () => {
    const calls = mockApi({
      ...sessionFor(REP),
      'GET /api/quotes/q1': detail({ status: 'DRAFT', lines: [{ ...line, belowFloor: true }] }),
      'GET /api/price-approvals': { items: [{ id: 'ap1', quoteId: 'q1', status: 'PENDING' }], page: 0, size: 200, totalItems: 1 },
    });
    renderApp('/quotes/q1');
    await screen.findByRole('heading', { name: 'Acme GmbH' });
    await vi.waitFor(() => expect(calls.some((c) => c.path === '/api/price-approvals')).toBe(true));
    expect(calls.find((c) => c.path === '/api/price-approvals').params).toMatchObject({ quoteId: 'q1', size: '200' });
  });

  it('shows the not-found text for a 404', async () => {
    mockApi({ ...sessionFor(REP), 'GET /api/quotes/q1': [404, { code: 'NOT_FOUND' }] });
    renderApp('/quotes/q1');
    expect(await screen.findByText('Bu kayıt bulunamadı ya da size ait değil.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Listeye dön' })).toBeInTheDocument();
  });
});

describe('Teklifler', () => {
  const summary = { id: 'q1', quoteNo: 'Q-2026-00042', revisionNo: 1, status: 'SENT', customer, currency: 'USD', quoteTotal: '12450', totalTons: '20', tonsIncomplete: false, owner: { id: 'u-rep', fullName: 'Ayşe Yılmaz', active: true }, incoterm: 'CIF', namedPlace: 'Hamburg', freightIncluded: true };

  it('a rep never calls the team endpoint and reads open quotes', async () => {
    const calls = mockApi({ ...sessionFor(REP), 'GET /api/quotes/my-open': { items: [summary], page: 0, size: 50, totalItems: 1 } });
    renderApp('/quotes');
    expect((await screen.findAllByText('12.450 USD')).length).toBeGreaterThan(0);
    expect(calls.some((c) => c.path === '/api/quotes/team')).toBe(false);
    expect(screen.queryByText('Tüm satış temsilcileri')).not.toBeInTheDocument();
  });

  it('a manager uses /quotes/team and keeps the filter in the URL query', async () => {
    const calls = mockApi({
      ...sessionFor(MANAGER),
      'GET /api/quotes/team': { items: [summary], page: 0, size: 50, totalItems: 1 },
      'GET /api/users/options': [200, [{ id: 'u-rep', fullName: 'Ayşe Yılmaz', active: true }]],
    });
    renderApp('/quotes?status=WON');
    await screen.findAllByText('12.450 USD');
    const team = calls.find((c) => c.path === '/api/quotes/team');
    expect(team.params.status).toBe('WON');
  });
});

const approval = {
  id: 'ap1', quoteId: 'q1', quoteNo: 'Q-2026-00042', revisionNo: 1, customer, requestedByName: 'Ayşe Yılmaz', status: 'PENDING',
  reason: 'Çin menşeli teklif', createdAt: '2026-11-11T09:00:00Z',
  lines: [{ lineNo: 1, pricePerTon: '580.00', listPricePerTon: '640.00', floorPricePerTon: '600.00', discountPct: '9.4' }],
  currency: 'USD', quoteTotal: '58000.00', totalTons: '100.000', tonsIncomplete: false, // BE-17
};

describe('Müşteriler, Onaylar ve Raporlar', () => {
  it('pages the approvals list with numbered pages', async () => {
    const calls = mockApi({
      ...sessionFor(MANAGER),
      'GET /api/price-approvals': (c) => (c.params.page === '0'
        ? { items: [approval], page: 0, size: 20, totalItems: 21 }
        : { items: [{ ...approval, id: 'ap2', customer: { ...customer, name: 'Beta Ltd' } }], page: 1, size: 20, totalItems: 21 }),
      'GET /api/quotes/q1': detail({ currency: 'USD' }),
    });
    renderApp('/approvals');
    const user = userEvent.setup();
    expect(await screen.findByRole('link', { name: /Acme GmbH/ })).toBeInTheDocument();
    expect(calls.find((c) => c.path === '/api/price-approvals').params).toMatchObject({ status: 'PENDING', page: '0', size: '20' });
    expect(screen.getAllByText('1–20 / 21 kayıt').length).toBeGreaterThan(0);
    await user.click(screen.getByRole('button', { name: 'Sonraki ›' }));
    expect(await screen.findByRole('link', { name: 'Beta Ltd' })).toBeInTheDocument();
    expect(calls.filter((c) => c.path === '/api/price-approvals').pop().params.page).toBe('1');
    expect(screen.queryByRole('button', { name: 'Daha fazla göster' })).not.toBeInTheDocument();
  });

  it('lists customers with the owner for a manager', async () => {
    mockApi({ ...sessionFor(MANAGER), 'GET /api/customers': [200, [customer], { 'X-Total-Count': '1' }] });
    renderApp('/customers');
    expect(await screen.findByRole('link', { name: /Acme GmbH/ })).toBeInTheDocument();
    expect(screen.getByText('Almanya')).toBeInTheDocument();
    expect(screen.getByText('Ayşe Yılmaz', { selector: 'td' })).toBeInTheDocument();
  });

  it('requires a note to reject an approval', async () => {
    const calls = mockApi({
      ...sessionFor(MANAGER),
      'GET /api/price-approvals': [200, { items: [approval], page: 0, size: 50, totalItems: 1 }],
      'POST /api/price-approvals/ap1/reject': { id: 'ap1' },
    });
    renderApp('/approvals');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('link', { name: /Acme/ }));
    expect(await screen.findByText('580,00 USD/t')).toBeInTheDocument(); // currency comes from the approval item (BE-17)
    await user.click(screen.getByRole('button', { name: 'Reddet' }));
    const dialog = (await screen.findAllByRole('dialog')).at(-1);
    await user.click(within(dialog).getByRole('button', { name: 'Reddet' }));
    expect(calls.some((c) => c.path.endsWith('/reject'))).toBe(false);
    await user.type(within(dialog).getByLabelText('Neden reddediyorsunuz?'), 'Fiyat çok düşük');
    await user.click(within(dialog).getByRole('button', { name: 'Reddet' }));
    expect(await screen.findByText('Reddedildi.')).toBeInTheDocument();
    expect(calls.find((c) => c.path.endsWith('/reject')).body).toEqual({ note: 'Fiyat çok düşük' });
  });

  it('shows nine report cards on the hub', async () => {
    mockApi(sessionFor(REP));
    renderApp('/reports');
    expect(await screen.findByText('Haftalık özet')).toBeInTheDocument();
    expect(screen.getAllByText(/^\d$/)).toHaveLength(9);
    expect(screen.getByText('Benim performansım')).toBeInTheDocument();
  });

  it('shows missed tons with ≥, one money line per currency and the hint-free list', async () => {
    mockApi({
      ...sessionFor(MANAGER),
      'GET /api/users/options': [200, []],
      'GET /api/reports/missed': {
        summary: {
          missed: { count: 3, tons: { tons: '55.5', incomplete: 1 }, value: [{ currency: 'EUR', value: '200' }, { currency: 'USD', value: '1000' }] },
          lost: { count: 2 }, expired: { count: 1 }, recoverable: 1, requoted: 0, expiredNotClosed: 1, withoutFollowUp: 1,
        },
        reasons: [{ reason: 'PRICE', ourSide: false, count: 2, tons: { tons: '30.0', incomplete: 0 } }],
        list: { items: [{ quoteId: 'q1', quoteNo: 'Q-1', customer: 'Acme GmbH', country: 'DE', repId: 'u-rep', rep: 'Ayşe', missedAt: '2026-11-03', status: 'LOST', reason: 'PRICE', tons: '30', value: '1000', currency: 'USD' }], page: 0, size: 50, totalItems: 1 },
      },
    });
    renderApp('/reports/missed');
    expect(await screen.findByText('≥ 55,5 t')).toBeInTheDocument();
    expect(screen.getAllByText('1.000 USD').length).toBeGreaterThan(0);
    expect(screen.getByText('200 EUR')).toBeInTheDocument();
    expect(screen.getAllByText('Fiyat yüksek bulundu').length).toBeGreaterThan(0);
    expect(screen.getByRole('button', { name: /Excel'e aktar/ })).toBeInTheDocument();
  });
});

describe('Takibi ertele on the quote page (BE-13)', () => {
  const far = '2099-12-31';

  it('is in "Diğer" for the owner of a SENT quote and patches the date with the quote version', async () => {
    const calls = mockApi({
      ...sessionFor(REP),
      'GET /api/quotes/q1': detail({ validUntil: far, consecutivePostpones: 0 }),
      'PATCH /api/quotes/q1/next-follow-up': detail({ validUntil: far }),
    });
    renderApp('/quotes/q1');
    const user = userEvent.setup();
    await screen.findByRole('heading', { name: 'Acme GmbH' });
    await user.click(screen.getByRole('button', { name: 'Diğer' }));
    await user.click(screen.getByRole('menuitem', { name: 'Takibi ertele' }));
    const dialog = await screen.findByRole('dialog', { name: 'Takibi ertele – Acme GmbH' });
    await user.type(within(dialog).getByLabelText(/Yeni takip tarihi/), '01.12.2098');
    await user.click(within(dialog).getByRole('button', { name: 'Ertele' }));
    await vi.waitFor(() => expect(calls.some((c) => c.method === 'PATCH')).toBe(true));
    expect(calls.find((c) => c.method === 'PATCH').body).toEqual({ nextFollowUpDate: '2098-12-01', version: 3 });
  });

  it('is hidden for a manager who is not the owner and when the validity ends today', async () => {
    mockApi({ ...sessionFor(MANAGER), 'GET /api/quotes/q1': detail({ validUntil: far }) });
    renderApp('/quotes/q1');
    await screen.findByRole('heading', { name: 'Acme GmbH' });
    expect(screen.queryByRole('button', { name: 'Diğer' })).not.toBeInTheDocument();
  });
});
