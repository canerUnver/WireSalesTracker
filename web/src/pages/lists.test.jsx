import { describe, expect, it } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { vi } from 'vitest';
import Pagination, { pageList, rangeText } from '../components/Pagination.jsx';
import { formatFollowUpRatio } from '../lib/format.js';
import { MANAGER, REP, mockApi, renderApp, sessionFor } from '../test/utils.jsx';

const cust = { id: 'c1', name: 'Acme GmbH', countryCode: 'DE' };
const sum = (id, over = {}) => ({
  id, quoteNo: `Q-2026-0000${id}`, revisionNo: 1, status: 'SENT', customer: cust, currency: 'USD', quoteTotal: '1000',
  totalTons: '2', tonsIncomplete: false, owner: { id: 'u-rep', fullName: 'Ayşe Yılmaz', active: true }, ...over,
});
const last = (calls, path) => calls.filter((c) => c.path === path).pop();

describe('Pagination component', () => {
  it('builds at most seven page buttons with gaps', () => {
    expect(pageList(1, 5)).toEqual([1, 2, 3, 4, 5]);
    expect(pageList(1, 75)).toEqual([1, 2, 3, 4, 5, '…a', 75]);
    expect(pageList(40, 75)).toEqual([1, '…a', 39, 40, 41, '…b', 75]);
    expect(pageList(74, 75)).toEqual([1, '…a', 71, 72, 73, 74, 75]);
  });

  it('formats the range line with thousands separators', () => {
    expect(rangeText(2, 50, 3719)).toBe('51–100 / 3.719 kayıt');
    expect(rangeText(1, 50, 12)).toBe('12 kayıt');
  });

  it('hides previous on the first page, marks the current page and jumps to the last page for an old link', async () => {
    const onPage = vi.fn();
    const user = userEvent.setup();
    const { rerender } = render(<Pagination page={1} size={50} total={400} onPage={onPage} label="Teklifler" />);
    expect(screen.queryByRole('button', { name: '‹ Önceki' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Sayfa 1' })).toHaveAttribute('aria-current', 'page');
    expect(screen.getByRole('navigation', { name: 'Teklifler sayfaları' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Sonraki ›' }));
    expect(onPage).toHaveBeenCalledWith(2);
    onPage.mockClear();
    rerender(<Pagination page={99} size={50} total={400} onPage={onPage} label="Teklifler" />);
    expect(onPage).toHaveBeenCalledWith(8);
  });
});

describe('format', () => {
  it('shows the follow-up ratio as a percent', () => {
    expect(formatFollowUpRatio('0.2190')).toBe('%21,9');
  });
});

describe('Teklifler paging and sort', () => {
  it('starts with the server order, shows the total and pages and sorts on the server', async () => {
    const calls = mockApi({
      ...sessionFor(MANAGER),
      'GET /api/quotes/team': (c) => ({ items: [sum(c.params.page === '1' ? '2' : '1')], page: Number(c.params.page), size: 50, totalItems: 3719 }),
      'GET /api/users/options': [200, []],
    });
    renderApp('/quotes');
    const user = userEvent.setup();
    expect((await screen.findAllByText('1–50 / 3.719 kayıt')).length).toBeGreaterThan(0);
    expect(last(calls, '/api/quotes/team').params.sort).toBeUndefined(); // server default: newest sent first
    expect(screen.queryByRole('button', { name: 'Daha fazla göster' })).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Sonraki ›' }));
    expect((await screen.findAllByText('51–100 / 3.719 kayıt')).length).toBeGreaterThan(0);
    expect(last(calls, '/api/quotes/team').params.page).toBe('1');

    // a sort returns to page 1 and is sent to the server
    await user.click(screen.getByRole('button', { name: /^Müşteri/ }));
    await vi.waitFor(() => expect(last(calls, '/api/quotes/team').params).toMatchObject({ sort: 'customer', dir: 'asc', page: '0' }));
    expect(screen.getByRole('button', { name: /^Müşteri/ })).toHaveAttribute('aria-pressed', 'true');
  });

  it('reads page, size and the Bugün filters from the URL', async () => {
    const calls = mockApi({
      ...sessionFor(REP),
      'GET /api/quotes/my-open': { items: [sum('1')], page: 2, size: 25, totalItems: 80 },
    });
    renderApp('/quotes?page=3&size=25&followUp=due');
    expect((await screen.findAllByText('51–75 / 80 kayıt')).length).toBeGreaterThan(0);
    expect(last(calls, '/api/quotes/my-open').params).toMatchObject({ page: '2', size: '25', followUp: 'due' });
    expect(screen.getByRole('tab', { name: 'Takibi gelen' })).toHaveAttribute('aria-selected', 'true');
  });
});

describe('Müşteri detayı quotes', () => {
  it('asks newest first, pages 20 and does not repeat the customer name', async () => {
    const calls = mockApi({
      ...sessionFor(REP),
      'GET /api/customers/c1': { ...cust, segment: 'DISTRIBUTOR', version: 1 },
      'GET /api/customers/c1/contacts': [200, []],
      'GET /api/quotes/mine': { items: [sum('1', { sentAt: '2026-11-08' })], page: 0, size: 20, totalItems: 45 },
      'GET /api/quotes/price-history': { entries: [] },
    });
    renderApp('/customers/c1');
    expect(await screen.findByText('Q-2026-00001')).toBeInTheDocument();
    expect(last(calls, '/api/quotes/mine').params).toMatchObject({ customerId: 'c1', sort: 'sentAt', dir: 'desc', size: '20', page: '0' });
    expect(screen.getAllByText('1–20 / 45 kayıt').length).toBeGreaterThan(0);
    expect(screen.getAllByText(/Acme GmbH/)).toHaveLength(1); // only the page heading
  });
});

describe('Müşteriler filters', () => {
  const list = [{ id: 'c1', name: 'Acme GmbH', countryCode: 'DE', segment: 'DISTRIBUTOR', ownerName: 'Ayşe Yılmaz', openQuoteCount: 3, lastQuoteAt: '2026-11-08', lastWonAt: '2026-09-01', wonTons12m: '120.5', wonTons12mIncomplete: false }];

  it('sends filters and sort to the server, shows the business columns and keeps them in the URL', async () => {
    const calls = mockApi({
      ...sessionFor(MANAGER),
      'GET /api/customers': [200, list, { 'X-Total-Count': '128' }],
      'GET /api/customers/filter-options': { countries: ['DE', 'FR'], segments: ['DISTRIBUTOR'] },
      'GET /api/users/options': [200, [{ id: 'u-rep', fullName: 'Ayşe Yılmaz', active: true }]],
    });
    renderApp('/customers?countryCode=DE&lastQuote=OVER_180&openQuotes=false&sort=wonTons12m&dir=desc');
    expect(await screen.findByRole('link', { name: /Acme GmbH/ })).toBeInTheDocument();
    expect(last(calls, '/api/customers').params).toMatchObject({ countryCode: 'DE', lastQuote: 'OVER_180', openQuotes: 'false', sort: 'wonTons12m', dir: 'desc', page: '0', size: '50' });
    expect(screen.getAllByText('1–50 / 128 kayıt').length).toBeGreaterThan(0);
    expect(screen.getByText('08.11.2026')).toBeInTheDocument();
    expect(screen.getByText('120,5 t')).toBeInTheDocument();
    expect(screen.getByRole('columnheader', { name: /Satış temsilcisi/ })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /^Son 12 ay/ })).toHaveAttribute('aria-pressed', 'true');
    // active filters as removable chips and a clear link
    expect(screen.getByRole('button', { name: 'Filtreyi kaldır: Ülke: Almanya' })).toBeInTheDocument();
    expect(screen.getAllByRole('button', { name: 'Filtreleri temizle' }).length).toBeGreaterThan(0);
    expect(screen.queryByText('İlk 20 sonuç gösteriliyor. Aramayı daraltın.')).not.toBeInTheDocument();
  });

  it('never shows the rep filter or column to a rep and sends no ownerId', async () => {
    const calls = mockApi({
      ...sessionFor(REP),
      'GET /api/customers': [200, list, { 'X-Total-Count': '1' }],
      'GET /api/customers/filter-options': { countries: ['DE'], segments: [] },
    });
    renderApp('/customers?ownerId=u-x');
    await screen.findByRole('link', { name: /Acme GmbH/ });
    expect(screen.queryByRole('columnheader', { name: /Satış temsilcisi/ })).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Satış temsilcisi')).not.toBeInTheDocument();
    expect(last(calls, '/api/customers').params.ownerId).toBeUndefined();
  });

  it('says so when the filters match no customer', async () => {
    mockApi({
      ...sessionFor(REP),
      'GET /api/customers': [200, [], { 'X-Total-Count': '0' }],
      'GET /api/customers/filter-options': { countries: [], segments: [] },
    });
    renderApp('/customers?segment=RETAIL');
    expect(await screen.findByText('Bu filtrelerle müşteri yok.')).toBeInTheDocument();
  });
});

describe('Kesinleşmeyi bekleyen siparişler raporu', () => {
  it('shows a sortable, paged table with the missing items and sends sort and page to the server', async () => {
    const calls = mockApi({
      ...sessionFor(MANAGER),
      'GET /api/users/options': [200, []],
      'GET /api/reports/order-confirmation': {
        overall: { won: { count: 10, tons: { tons: '1', incomplete: 0 }, value: [] }, confirmed: { count: 4 }, cancelled: { count: 2 } },
        reps: [],
        awaiting: [{ quoteId: 'q9', quoteNo: 'Q-2025-00009', customer: 'Delta Metal', country: 'TR', repId: 'u-rep', rep: 'Ayşe Yılmaz', wonAt: '2026-10-01', daysSinceWon: 44, overdue: true, wonTons: '10', wonTonsIncomplete: false, wonValue: '8900', currency: 'EUR', piNo: 'PI-7', missing: ['LC'] }],
        awaitingPage: 0, awaitingSize: 50, awaitingTotalItems: 4299,
      },
    });
    renderApp('/reports/orders?period=custom&from=2021-11-15&to=2026-11-14');
    const user = userEvent.setup();
    expect(await screen.findByText('Delta Metal')).toBeInTheDocument();
    expect(screen.getAllByText('1–50 / 4.299 kayıt').length).toBeGreaterThan(0);
    // Missing items are plain text joined with " · " (ui-fixes A2); the row's red "Gecikti" sits in the Gün column.
    expect(screen.getAllByText('Akreditif').length).toBeGreaterThan(0);
    expect(screen.getByRole('cell', { name: /44\s+▲?\s*Gecikti/ })).toBeInTheDocument();
    expect(last(calls, '/api/reports/order-confirmation').params).toMatchObject({ from: '2021-11-15', page: '0', size: '50' });
    await user.click(screen.getByRole('button', { name: /^Gün/ }));
    await vi.waitFor(() => expect(last(calls, '/api/reports/order-confirmation').params).toMatchObject({ sort: 'days', dir: 'desc' }));
  });
});

describe('Otomatik kapanan sipariş', () => {
  const won = (order) => ({
    id: 'q1', quoteNo: 'Q-2026-00042', revisionNo: 1, status: 'WON', version: 3, currency: 'USD', customer: cust,
    owner: { id: 'u-rep', fullName: 'Ayşe Yılmaz', active: true }, quoteTotal: '3000.00', totalTons: '1', tonsIncomplete: false, wonAt: '2026-01-01',
    wonTotal: '3000', wonTotalTons: '1', lines: [{ id: 'l1', lineNo: 1, productCategory: 'GALVANIZED_WIRE', unit: 'TON', quantity: '1', unitPrice: '3000', lineTotal: '3000' }],
    activities: [], revisions: [], warnings: [], order,
  });

  it('warns on the order card when it will be closed automatically', async () => {
    mockApi({ ...sessionFor(REP), 'GET /api/quotes/q1': won({ orderStatus: 'AWAITING_CONFIRMATION', autoCloseOn: '2026-12-01', autoClosingSoon: false }) });
    renderApp('/quotes/q1');
    expect(await screen.findByText('Bu sipariş 01.12.2026 tarihinde otomatik kapatılacak.')).toBeInTheDocument();
  });

  it('restores an auto-closed order with a required note', async () => {
    const calls = mockApi({
      ...sessionFor(REP),
      'GET /api/quotes/q1': won({ orderStatus: 'CANCELLED', cancelReason: 'AUTO_CLOSED', cancelledAt: '2026-11-10' }),
      'POST /api/quotes/q1/order/restore': won({ orderStatus: 'AWAITING_CONFIRMATION' }),
    });
    renderApp('/quotes/q1');
    const user = userEvent.setup();
    expect(await screen.findByText(/Otomatik kapatıldı \(siparişe dönmedi\)/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Siparişi geri al' }));
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: 'Siparişi geri al' }));
    expect(calls.some((c) => c.path.endsWith('/order/restore'))).toBe(false);
    await user.type(within(dialog).getByLabelText('Geri alma nedeni'), 'Müşteri akreditif açıyor');
    await user.click(within(dialog).getByRole('button', { name: 'Siparişi geri al' }));
    await vi.waitFor(() => expect(calls.find((c) => c.path.endsWith('/order/restore')).body).toEqual({ note: 'Müşteri akreditif açıyor' }));
  });

  it('does not offer the system reason when cancelling by hand', async () => {
    mockApi({ ...sessionFor(REP), 'GET /api/quotes/q1': won({ orderStatus: 'AWAITING_CONFIRMATION' }) });
    renderApp('/quotes/q1');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Siparişi iptal et' }));
    const dialog = await screen.findByRole('dialog');
    const options = within(dialog).getAllByRole('option').map((o) => o.textContent);
    expect(options).toContain('Peşinat gelmedi');
    expect(options.some((o) => o.includes('Otomatik'))).toBe(false);
  });
});

describe('Bugün list views (BE-14)', () => {
  it.each([
    ['overdue', 'overdue', 'Gecikmiş takipler'],
    ['today', 'today', 'Bugün takip edilecekler'],
    ['week', 'week', 'Bu hafta takip edilecekler'],
    ['old', 'overdueOld', 'Eski gecikmiş takipler'],
  ])('view=%s sends followUp=%s to the rep endpoint and sorts by follow-up date', async (view, param, name) => {
    const calls = mockApi({
      ...sessionFor(REP),
      'GET /api/quotes/my-open': { items: [sum('1')], page: 0, size: 50, totalItems: 1 },
    });
    renderApp(`/quotes?view=${view}`);
    expect((await screen.findAllByText(new RegExp(name))).length).toBeGreaterThan(0);
    expect(last(calls, '/api/quotes/my-open').params).toMatchObject({ followUp: param, sort: 'nextFollowUpDate', dir: 'asc' });
  });

  it('a manager gets the team endpoint with the open statuses and the rep filter from Bugün', async () => {
    const calls = mockApi({
      ...sessionFor(MANAGER),
      'GET /api/quotes/team': { items: [sum('1')], page: 0, size: 50, totalItems: 1 },
      'GET /api/users/options': [200, [{ id: 'u-rep', fullName: 'Ayşe Yılmaz', active: true }]],
    });
    renderApp('/quotes?view=overdue&ownerId=u-rep');
    await screen.findAllByText(/Gecikmiş takipler/);
    expect(last(calls, '/api/quotes/team').params).toMatchObject({ followUp: 'overdue', ownerId: 'u-rep', status: 'DRAFT,SENT,NEGOTIATING' });
  });
});
