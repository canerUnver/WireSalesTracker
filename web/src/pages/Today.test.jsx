import { describe, expect, it } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MANAGER, REP, mockApi, renderApp, sessionFor } from '../test/utils.jsx';
import { formatDate, shiftDate, todayIso } from '../lib/format.js';

const today = todayIso();
const farValidity = shiftDate(today, 40);

const item = (id, name, over = {}) => ({
  id,
  quoteNo: `Q-2026-0000${id}`,
  revisionNo: 1,
  status: 'SENT',
  customer: { id: `c${id}`, name, countryCode: 'DE' },
  owner: { id: 'u-rep', fullName: 'Ayşe Yılmaz', active: true },
  currency: 'USD',
  quoteTotal: '12450.00',
  totalTons: '24.500',
  tonsIncomplete: false,
  validUntil: farValidity,
  version: 3,
  consecutivePostpones: 0,
  reason: { code: 'OVERDUE', days: 9, date: null },
  ...over,
});

const focus = (over = {}) => ({
  overdue: [],
  today: [],
  thisWeek: [],
  recentlyExpired: [],
  counts: { overdue: 0, today: 0, thisWeek: 0, overdueOld: 0, recentlyExpired: 0 },
  oldOverdueDays: 30,
  weekEnd: shiftDate(today, 3),
  ...over,
});

const orders = {
  'GET /api/quotes/awaiting-confirmation': {
    alertDays: 3,
    totalItems: 1,
    items: [
      {
        id: '9', quoteNo: 'Q-2026-00009', revisionNo: 1, customer: { id: 'c9', name: 'Delta Metal', countryCode: 'TR' },
        currency: 'EUR', wonTotal: '8900.00', wonTotalTons: '10.000', wonTonsIncomplete: true, daysSinceWon: 5, overdue: true, missing: ['PROFORMA', 'ADVANCE'],
      },
    ],
  },
};
const noOrders = { 'GET /api/quotes/awaiting-confirmation': { alertDays: 3, items: [], totalItems: 0 } };

const detail = (id, name) => ({ ...item(id, name), lines: [], activities: [] });

describe('Bugün focus list (rep)', () => {
  it('shows the summary line and the groups in order; only the first non-empty group is open', async () => {
    const calls = mockApi({
      ...sessionFor(REP),
      ...orders,
      'GET /api/quotes/my-focus': focus({
        overdue: [item('1', 'Zeta Tel'), item('2', 'Alfa Çelik', { reason: { code: 'OVERDUE', days: 3 } })],
        today: [item('3', 'Beta Hasır', { reason: { code: 'FOLLOW_UP_TODAY', days: 0 } })],
        thisWeek: [item('4', 'Gama Tel', { reason: { code: 'EXPIRES_ON', days: 2, date: '2026-11-26' } })],
        recentlyExpired: [item('5', 'Eski Tel', { reason: { code: 'EXPIRED', days: 4 } })],
        counts: { overdue: 12, today: 5, thisWeek: 18, overdueOld: 812, recentlyExpired: 2 },
      }),
    });
    renderApp('/today');

    expect(await screen.findByText(/Zeta Tel/)).toBeInTheDocument();
    expect(calls.find((c) => c.path === '/api/quotes/my-focus').params).toMatchObject({ limit: '10' });
    expect(calls.some((c) => c.path === '/api/quotes/my-focus' && c.params.ownerId)).toBe(false);
    // the counts come from the API, not from the rows received
    expect(screen.getByRole('button', { name: '12 gecikmiş' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '5 bugün' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '18 bu hafta' })).toBeInTheDocument();
    const heads = screen.getAllByRole('button', { expanded: false }).map((b) => b.textContent).filter((x) => /Bugün|Bu hafta|siparişler|Süresi/.test(x));
    expect(heads.length).toBe(4);
    expect(screen.getByRole('button', { name: /Gecikmiş/, expanded: true })).toBeInTheDocument();
    expect(screen.queryByText(/Beta Hasır/)).not.toBeInTheDocument(); // collapsed
    expect(screen.getByText('9 gün gecikti')).toBeInTheDocument();
    // old backlog: one line to the paged list
    const old = screen.getByRole('link', { name: 'Eski gecikmiş: 812 teklif – gözden geçir →' });
    expect(old).toHaveAttribute('href', '/quotes?view=old');
    expect(screen.getByRole('link', { name: 'Tümünü gör (12)' })).toHaveAttribute('href', '/quotes?view=overdue');
  });

  it('opens a group from the summary line, keeps the choice for the session and writes reasons per code', async () => {
    mockApi({
      ...sessionFor(REP),
      ...noOrders,
      'GET /api/quotes/my-focus': focus({
        overdue: [item('1', 'Zeta Tel')],
        thisWeek: [item('4', 'Gama Tel', { reason: { code: 'EXPIRES_ON', days: 2, date: '2026-11-26' } })],
        counts: { overdue: 1, today: 0, thisWeek: 1, overdueOld: 0, recentlyExpired: 0 },
      }),
    });
    renderApp('/today');
    const user = userEvent.setup();
    await screen.findByText(/Zeta Tel/);
    await user.click(screen.getByRole('button', { name: '1 bu hafta' }));
    expect(await screen.findByText(/Gama Tel/)).toBeInTheDocument();
    expect(screen.getByText('Geçerlilik Perşembe bitiyor')).toBeInTheDocument(); // 2026-11-26 is a Thursday, name from the Turkish table
    expect(JSON.parse(sessionStorage.getItem('app.today.open'))).toMatchObject({ thisWeek: true });
  });

  it('lists the orders with the first missing item, "+n" and a red late signal', async () => {
    mockApi({ ...sessionFor(REP), ...orders, 'GET /api/quotes/my-focus': focus() });
    renderApp('/today');
    // the orders group is the first non-empty one here, so it is open without a click
    expect(await screen.findByText(/Delta Metal/)).toBeInTheDocument();
    expect(screen.getByText('Proforma yok +1')).toBeInTheDocument();
    expect(screen.getByText('≥ 10,0 t')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Sipariş bilgisi gir' })).toHaveAttribute('href', '/quotes/9#siparis');
  });

  it('shows the auto-close hint of an order only when the API sends the fields', async () => {
    mockApi({
      ...sessionFor(REP),
      'GET /api/quotes/my-focus': focus(),
      'GET /api/quotes/awaiting-confirmation': { items: [{ ...orders['GET /api/quotes/awaiting-confirmation'].items[0], autoClosingSoon: true, autoCloseOn: shiftDate(today, 5) }], totalItems: 1 },
    });
    renderApp('/today');
    expect(await screen.findByText(/5 gün içinde otomatik kapanacak/)).toBeInTheDocument();
  });

  it('never shows manager-only parts to a rep and never calls the digest', async () => {
    const calls = mockApi({ ...sessionFor(REP), ...noOrders, 'GET /api/quotes/my-focus': focus({ overdue: [item('1', 'Zeta Tel')], counts: { overdue: 1, today: 0, thisWeek: 0, overdueOld: 0, recentlyExpired: 0 } }) });
    renderApp('/today');
    await screen.findByText(/Zeta Tel/);
    expect(screen.queryByRole('group', { name: 'Liste kimin?' })).not.toBeInTheDocument();
    expect(calls.some((c) => c.path === '/api/reports/weekly-digest')).toBe(false);
  });

  it('shows the empty message with a new-quote button', async () => {
    mockApi({ ...sessionFor(REP), ...noOrders, 'GET /api/quotes/my-focus': focus() });
    renderApp('/today');
    expect(await screen.findByText('Bugün için bekleyen iş yok. Yeni bir talep mi geldi?')).toBeInTheDocument();
  });

  it('fails per source: a focus error keeps the orders group, and the reverse', async () => {
    mockApi({ ...sessionFor(REP), ...orders, 'GET /api/quotes/my-focus': [500, { code: 'INTERNAL_ERROR' }] });
    renderApp('/today');
    expect((await screen.findAllByText('Bu bölüm yüklenemedi.')).length).toBeGreaterThan(0);
    expect(screen.getAllByRole('button', { name: 'Tekrar dene' }).length).toBeGreaterThan(0);
    expect(screen.getByRole('heading', { name: /Kesinleşmeyi bekleyen siparişler/ })).toBeInTheDocument();
  });
});

describe('Bugün: Takip gir queue (Sıradaki)', () => {
  const setup = () => {
    localStorage.setItem('app.lastChannel', 'PHONE');
    return mockApi({
      ...sessionFor(REP),
      ...noOrders,
      'GET /api/quotes/my-focus': focus({
        overdue: [item('1', 'Zeta Tel'), item('2', 'Alfa Çelik'), item('3', 'Beta Hasır')],
        counts: { overdue: 3, today: 0, thisWeek: 0, overdueOld: 0, recentlyExpired: 0 },
      }),
      'GET /api/quotes/1': detail('1', 'Zeta Tel'),
      'GET /api/quotes/2': detail('2', 'Alfa Çelik'),
      'GET /api/quotes/3': detail('3', 'Beta Hasır'),
      'POST /api/quotes/1/follow-ups': { id: '1' },
      'POST /api/quotes/2/follow-ups': { id: '2' },
    });
  };

  it('saves, moves to the next item with the saved line and "(2 / 3)", skips, and ends with the done text', async () => {
    const calls = setup();
    renderApp('/today');
    const user = userEvent.setup();
    const first = (await screen.findAllByRole('button', { name: 'Takip gir' }))[0];
    await user.click(first);
    expect(await screen.findByRole('dialog', { name: 'Takip gir – Zeta Tel (1 / 3)' })).toBeInTheDocument();
    await user.click(await screen.findByRole('radio', { name: 'Kabul etti (kazanıldı)' }));
    await user.click(screen.getByRole('button', { name: 'Kaydet' }));
    await waitFor(() => expect(calls.some((c) => c.method === 'POST' && c.path === '/api/quotes/1/follow-ups')).toBe(true));
    expect(calls.find((c) => c.path === '/api/quotes/1/follow-ups').body).toMatchObject({ channel: 'PHONE', outcome: 'ACCEPTED' });

    expect(await screen.findByRole('dialog', { name: 'Takip gir – Alfa Çelik (2 / 3)' })).toBeInTheDocument();
    expect(screen.getByText('✓ Zeta Tel kaydedildi.')).toBeInTheDocument();
    // the form is reset for the next quote
    expect(screen.getByRole('radio', { name: 'Kabul etti (kazanıldı)' })).toHaveAttribute('aria-checked', 'false');

    await user.click(screen.getByRole('button', { name: 'Atla' }));
    expect(await screen.findByRole('dialog', { name: 'Takip gir – Beta Hasır (3 / 3)' })).toBeInTheDocument();
    expect(screen.queryByText(/kaydedildi\./)).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Atla' }));
    expect(await screen.findByText('Bu gruptaki işler bitti.', { selector: 'p' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Listeye dön' }));
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('"Bitir" closes the queue at any time', async () => {
    setup();
    renderApp('/today');
    const user = userEvent.setup();
    await user.click((await screen.findAllByRole('button', { name: 'Takip gir' }))[1]);
    // starts at the clicked item and works to the end of the group
    expect(await screen.findByRole('dialog', { name: 'Takip gir – Alfa Çelik (1 / 2)' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Bitir' }));
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  });

  it('Kapat → Kazanıldı opens the sheet with "Kabul etti (kazanıldı)" selected', async () => {
    setup();
    renderApp('/today');
    const user = userEvent.setup();
    await user.click((await screen.findAllByRole('button', { name: 'Kapat' }))[0]);
    await user.click(await screen.findByRole('menuitem', { name: 'Kazanıldı' }));
    expect(await screen.findByRole('radio', { name: 'Kabul etti (kazanıldı)' })).toHaveAttribute('aria-checked', 'true');
  });
});

describe('Bugün: Ertele', () => {
  const tomorrow = shiftDate(today, 1);
  const setup = (over = {}, extra = {}) =>
    mockApi({
      ...sessionFor(REP),
      ...noOrders,
      'GET /api/quotes/my-focus': focus({ overdue: [item('1', 'Zeta Tel', over)], counts: { overdue: 1, today: 0, thisWeek: 0, overdueOld: 0, recentlyExpired: 0 } }),
      'PATCH /api/quotes/1/next-follow-up': { id: '1', warnings: [] },
      ...extra,
    });

  it('"Yarın" patches the date with the item version, without a note, and shows the toast', async () => {
    const calls = setup();
    renderApp('/today');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Ertele' }));
    await user.click(screen.getByRole('menuitem', { name: /^Yarın \(/ }));
    await waitFor(() => expect(calls.some((c) => c.method === 'PATCH')).toBe(true));
    expect(calls.find((c) => c.method === 'PATCH').body).toEqual({ nextFollowUpDate: tomorrow, version: 3 });
    expect(await screen.findByText(`Takip ${formatDate(tomorrow)} tarihine ertelendi.`)).toBeInTheDocument();
  });

  it('asks for a note from the 2nd postponement in a row and sends it', async () => {
    const calls = setup({ consecutivePostpones: 1 });
    renderApp('/today');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Ertele' }));
    await user.click(screen.getByRole('menuitem', { name: /^Yarın \(/ }));
    const dialog = await screen.findByRole('dialog', { name: 'Takibi ertele – Zeta Tel' });
    expect(calls.some((c) => c.method === 'PATCH')).toBe(false); // nothing is sent before the reason
    await user.click(within(dialog).getByRole('button', { name: 'Ertele' }));
    expect(await within(dialog).findByText(/lütfen kısa bir neden yazın/, { selector: '.err' })).toBeInTheDocument();
    expect(calls.some((c) => c.method === 'PATCH')).toBe(false);
    await user.type(within(dialog).getByLabelText('Neden erteliyorsunuz?'), 'Müşteri tatilde');
    await user.click(within(dialog).getByRole('button', { name: 'Ertele' }));
    await waitFor(() => expect(calls.some((c) => c.method === 'PATCH')).toBe(true));
    expect(calls.find((c) => c.method === 'PATCH').body).toEqual({ nextFollowUpDate: tomorrow, version: 3, note: 'Müşteri tatilde' });
  });

  it('replaces a quick date after the validity end and hides Ertele when validity ends today', async () => {
    setup({ validUntil: tomorrow });
    renderApp('/today');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Ertele' }));
    expect(screen.getByRole('menuitem', { name: /^Yarın \(/ })).toBeInTheDocument();
    const monday = screen.queryByRole('menuitem', { name: /Gelecek pazartesi/ });
    const end = screen.queryByRole('menuitem', { name: /Geçerlilik sonu/ });
    // next Monday is either inside the validity window (then no replacement) or replaced by the validity end, never both
    expect(Boolean(monday) !== Boolean(end) || (!monday && !end)).toBe(true);
  });

  it('has no Ertele menu when the validity ends today', async () => {
    setup({ validUntil: today });
    renderApp('/today');
    await screen.findByText(/Zeta Tel/);
    expect(screen.queryByRole('button', { name: 'Ertele' })).not.toBeInTheDocument();
  });

  it('shows the backend text of a failed postponement as a toast', async () => {
    setup({}, { 'PATCH /api/quotes/1/next-follow-up': [409, { code: 'CONFLICT' }] });
    renderApp('/today');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Ertele' }));
    await user.click(screen.getByRole('menuitem', { name: /^Yarın \(/ }));
    expect(await screen.findByText(/Bu kayıt siz bakarken değişti/)).toBeInTheDocument();
  });
});

describe('Bugün: manager', () => {
  const digest = {
    weekStart: shiftDate(today, -2),
    weekEnd: shiftDate(today, 4),
    week: {
      won: { count: 2, tons: { tons: '120.5', incomplete: 0 }, value: [] },
      missed: { count: 1, tons: { tons: '30.0', incomplete: 1 }, value: [] },
    },
    previousWeek: {
      won: { count: 2, tons: { tons: '100.0', incomplete: 0 }, value: [] },
      missed: { count: 1, tons: { tons: '40.0', incomplete: 0 }, value: [] },
    },
    openPipeline: { count: 8, tons: { tons: '400.0', incomplete: 0 }, value: [] },
    pendingPriceApprovalsCount: 2,
    overdueFollowUps: [
      { repId: 'u-rep', repName: 'Ayşe Yılmaz', count: 7, medianDaysOverdue: 4 },
      { repId: 'u-rep2', repName: 'Can Demir', count: 2, medianDaysOverdue: 1 },
    ],
    overdueFollowUpsCount: 2,
  };
  const target = {
    overall: {
      period: { won: { tons: { tons: '120.5', incomplete: 0 } }, target: { tons: '300.0' }, tonsAttainment: '0.40' },
      runRate: { projectedTons: '280.0', projectedAttainment: '0.93' },
    },
  };
  const api = (extra = {}) => ({
    ...sessionFor(MANAGER),
    ...noOrders,
    'GET /api/reports/weekly-digest': digest,
    'GET /api/reports/target-attainment': target,
    'GET /api/users/options': [200, [{ id: 'u-rep', fullName: 'Ayşe Yılmaz', active: true }, { id: 'u-mgr', fullName: 'Mehmet Kaya', active: true }]],
    'GET /api/quotes/my-focus': (call) =>
      call.params.ownerId === 'u-rep'
        ? focus({ overdue: [item('1', 'Zeta Tel')], counts: { overdue: 1, today: 0, thisWeek: 0, overdueOld: 0, recentlyExpired: 0 } })
        : focus({ overdue: [item('7', 'Kendi Tel')], counts: { overdue: 1, today: 0, thisWeek: 0, overdueOld: 0, recentlyExpired: 0 } }),
    ...extra,
  });

  it('lands on "Ekip": four big numbers with arrows, the month target bar and "Geciken takip – kimde?"', async () => {
    const calls = mockApi(api());
    renderApp('/today');
    expect(await screen.findByText('Kazanılan ton')).toBeInTheDocument();
    expect(screen.getByText('120,5 t')).toBeInTheDocument();
    expect(screen.getAllByText(/Geçen hafta/).length).toBe(2); // won and missed comparisons
    expect(screen.getByText('Onay bekleyen fiyat').closest('a')).toHaveAttribute('href', '/approvals');
    expect(await screen.findAllByText('Bu ay hedef')).toHaveLength(1); // one label, not heading plus link
    expect(await screen.findByText('%40')).toBeInTheDocument();
    expect(screen.getByText(/Bu hızla ay sonu: 280,0 t \(%93\)/)).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Geciken takip – kimde?' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Ayşe Yılmaz/ })).toBeInTheDocument();
    expect(calls.some((c) => c.path === '/api/quotes/my-focus')).toBe(false); // the team view needs no focus list
    expect(calls.find((c) => c.path === '/api/reports/target-attainment').params).toMatchObject({ granularity: 'MONTH' });
  });

  it('a click on a bar shows that rep read-only (ownerId, no actions); "Benim listem" has actions; the choice is remembered', async () => {
    const calls = mockApi(api());
    renderApp('/today');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: /Ayşe Yılmaz/ }));
    expect(await screen.findByText(/Zeta Tel/)).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Ayşe Yılmaz – Bugün' })).toBeInTheDocument();
    expect(calls.find((c) => c.path === '/api/quotes/my-focus').params.ownerId).toBe('u-rep');
    expect(screen.queryByRole('button', { name: 'Takip gir' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Ertele' })).not.toBeInTheDocument();
    expect(JSON.parse(localStorage.getItem('app.today.who'))).toEqual({ who: 'rep', repId: 'u-rep' });

    await user.click(screen.getByRole('button', { name: 'Benim listem' }));
    expect(await screen.findByText(/Kendi Tel/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Takip gir' })).toBeInTheDocument();
    expect(JSON.parse(localStorage.getItem('app.today.who'))).toEqual({ who: 'me' });
  });

  it('opens the remembered view on the next visit', async () => {
    localStorage.setItem('app.today.who', JSON.stringify({ who: 'me' }));
    mockApi(api());
    renderApp('/today');
    expect(await screen.findByText(/Kendi Tel/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Benim listem' })).toHaveAttribute('aria-pressed', 'true');
  });

  it('a digest error hides only its blocks; the target bar still works', async () => {
    mockApi(api({ 'GET /api/reports/weekly-digest': [500, { code: 'INTERNAL_ERROR' }] }));
    renderApp('/today');
    expect(await screen.findByText('%40')).toBeInTheDocument();
    expect((await screen.findAllByText('Bu bölüm yüklenemedi.')).length).toBeGreaterThan(0);
    expect(screen.queryByRole('heading', { name: 'Geciken takip – kimde?' })).not.toBeInTheDocument();
  });
});

describe('percent formatting', () => {
  it('writes thousands with a dot in the target block', async () => {
    mockApi({
      ...sessionFor(MANAGER),
      'GET /api/quotes/awaiting-confirmation': { items: [], totalItems: 0 },
      'GET /api/reports/weekly-digest': [500, { code: 'INTERNAL_ERROR' }],
      'GET /api/reports/target-attainment': {
        overall: { period: { won: { tons: { tons: '5000', incomplete: 0 } }, target: { tons: '180' }, tonsAttainment: '28.67' }, runRate: { projectedTons: '9000', projectedAttainment: '30.11' } },
      },
      'GET /api/users/options': [200, []],
    });
    renderApp('/today');
    expect(await screen.findByText('%2.867')).toBeInTheDocument();
    expect(screen.getByText(/\(%3\.011\)/)).toBeInTheDocument();
  });
});
