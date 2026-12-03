// B2: the Turkish date fields in the real screens, the mirrored rules and the soft warnings of a save.
import { describe, expect, it } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MANAGER, REP, mockApi, renderApp, sessionFor } from '../test/utils.jsx';
import { formatDate, shiftDate, todayIso } from '../lib/format.js';

const today = todayIso();
const customer = { id: 'c1', name: 'Acme GmbH', countryCode: 'DE', segment: 'DISTRIBUTOR', ownerName: 'Ayşe Yılmaz', version: 0 };
const line = {
  id: 'l1', lineNo: 1, productCategory: 'GALVANIZED_WIRE', unit: 'TON', quantity: '10', unitPrice: '580', estimatedTons: '10.000',
  tonsUnknown: false, lineTotal: '5800.00', belowFloor: false,
};
const quote = (over = {}) => ({
  id: 'q1', quoteNo: 'Q-2026-00050', revisionNo: 1, status: 'DRAFT', version: 0, currency: 'EUR', customer,
  quoteTotal: '5800.00', totalTons: '10.000', tonsIncomplete: false, lines: [line], activities: [],
  owner: { id: REP.id, fullName: REP.fullName, active: true }, warnings: [], ...over,
});
const formHandlers = (extra = {}) => ({
  ...sessionFor(REP),
  'GET /api/quotes/defaults': { defaultValidityDays: 14, followUpBusinessDays: 3, tonsPerContainer: '25', defaultPlaces: {} },
  'GET /api/customers': [200, [customer], { 'X-Total-Count': '1' }],
  'GET /api/quotes/prefill': { customerId: 'c1', basedOnQuoteNo: null, currency: 'EUR', incoterm: 'EXW', defaultPlaces: {} },
  'GET /api/quotes/price-history': { quoted: [], won: [], target: [], medianWindowDays: 90, countryMedians: [] },
  ...extra,
});

async function fillForm(user) {
  await user.type(await screen.findByLabelText('Müşteri ara (en az 2 harf)'), 'acme');
  await user.click(await screen.findByRole('button', { name: /Acme GmbH/ }));
  await screen.findByText('Acme GmbH', { selector: 'strong' });
  await user.type(screen.getByLabelText(/^Miktar/), '10');
  await user.type(screen.getByLabelText(/^Birim fiyat/), '580');
}

const replaceText = async (user, el, text) => {
  await user.clear(el);
  await user.type(el, text);
};

describe('Yeni teklif tarihleri', () => {
  it('has no native date input and shows gg.aa.yyyy', async () => {
    mockApi(formHandlers());
    const { container } = renderApp('/quotes/new');
    const field = await screen.findByLabelText('Talep tarihi');
    expect(container.querySelector('input[type="date"]')).toBeNull();
    expect(field).toHaveValue(formatDate(today)); // dd.mm.yyyy, whatever the browser language is
    expect(screen.getByLabelText('Müşteriye gönderdiğiniz tarih')).toHaveValue(formatDate(today));
  });

  it('blocks the send and explains it when the quote is sent before the inquiry arrived (D2)', async () => {
    const calls = mockApi(formHandlers({ 'POST /api/quotes': quote() }));
    renderApp('/quotes/new');
    const user = userEvent.setup();
    await fillForm(user);
    await replaceText(user, screen.getByLabelText('Talep tarihi'), formatDate(shiftDate(today, -2)));
    await replaceText(user, screen.getByLabelText('Müşteriye gönderdiğiniz tarih'), formatDate(shiftDate(today, -4)));

    expect(
      await screen.findByText(new RegExp(`en erken ${formatDate(shiftDate(today, -2)).replace(/\./g, '\\.')} olabilir: talep tarihinden önce olamaz\\.`)),
    ).toBeInTheDocument();
    expect(screen.getByLabelText('Müşteriye gönderdiğiniz tarih')).toHaveValue(formatDate(shiftDate(today, -4))); // not clamped

    await user.click(screen.getByRole('button', { name: 'Kaydet ve gönderildi işaretle' }));
    expect(await screen.findByText('Tarih alanlarını kontrol edin.')).toBeInTheDocument();
    expect(calls.some((c) => c.method === 'POST' && c.path === '/api/quotes')).toBe(false);
  }, 30000); // slow under full-suite load

  it('mentions the setting-based back-dating window when the backend exposes it', async () => {
    mockApi(formHandlers({ 'GET /api/quotes/defaults': { defaultValidityDays: 14, followUpBusinessDays: 3, defaultPlaces: {}, maxBackdateDays: 14 } }));
    renderApp('/quotes/new');
    const user = userEvent.setup();
    await replaceText(user, await screen.findByLabelText('Talep tarihi'), formatDate(shiftDate(today, -10)));
    await replaceText(user, screen.getByLabelText('Müşteriye gönderdiğiniz tarih'), formatDate(shiftDate(today, -12)));
    // 12 days back is fine with a 14-day window; inquiry (10 days back) is the binding lower bound
    expect(await screen.findByText(/talep tarihinden önce olamaz/)).toBeInTheDocument();
    expect(screen.queryByText(/en fazla 7 gün/)).not.toBeInTheDocument();
  }, 30000); // slow under full-suite load

  it('shows the soft warnings of the save in an amber note on the detail page', async () => {
    mockApi(
      formHandlers({
        'POST /api/quotes': quote(),
        'POST /api/quotes/q1/send': quote({
          status: 'SENT',
          nextFollowUpDate: '2026-11-21',
          warnings: [{ code: 'FOLLOW_UP_WEEKEND', message: 'Seçilen takip tarihi hafta sonuna denk geliyor.' }],
        }),
        'GET /api/quotes/q1': quote({ status: 'SENT', warnings: [] }),
      }),
    );
    renderApp('/quotes/new');
    const user = userEvent.setup();
    await fillForm(user);
    await user.click(screen.getByRole('button', { name: 'Kaydet ve gönderildi işaretle' }));
    const note = await screen.findByText('Seçilen takip tarihi hafta sonuna denk geliyor.');
    expect(note.closest('.wline')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Acme GmbH' })).toBeInTheDocument();
  });
});

describe('Gönderildi işaretle sayfası', () => {
  it('applies the same sentAt bounds as the quote form', async () => {
    mockApi({
      ...sessionFor(REP),
      'GET /api/quotes/defaults': { defaultValidityDays: 14, followUpBusinessDays: 3, defaultPlaces: {} },
      'GET /api/quotes/q1': quote({ inquiryReceivedAt: shiftDate(today, -2) }),
    });
    const { container } = renderApp('/quotes/q1');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Gönderildi işaretle' }));
    const dialog = await screen.findByRole('dialog');
    const sentAt = within(dialog).getByLabelText('Müşteriye gönderdiğiniz tarih');
    expect(container.querySelector('input[type="date"]')).toBeNull();
    await replaceText(user, sentAt, formatDate(shiftDate(today, -5)));
    expect(await within(dialog).findByText(/talep tarihinden önce olamaz/)).toBeInTheDocument();
    await replaceText(user, sentAt, formatDate(shiftDate(today, -1)));
    expect(within(dialog).queryByText(/talep tarihinden önce olamaz/)).not.toBeInTheDocument();
  });

  it('shows a warning from the send response after the sheet closes', async () => {
    mockApi({
      ...sessionFor(REP),
      'GET /api/quotes/defaults': { defaultValidityDays: 14, followUpBusinessDays: 3, defaultPlaces: {} },
      'GET /api/quotes/q1': quote(),
      'POST /api/quotes/q1/send': quote({ status: 'SENT', warnings: [{ code: 'FREIGHT_EXPIRES_BEFORE_VALIDITY', message: 'Navlun geçerliliği teklif geçerliliğinden önce bitiyor; navlun değişebilir.' }] }),
    });
    renderApp('/quotes/q1');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Gönderildi işaretle' }));
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('button', { name: 'Kaydet' }));
    expect(await screen.findByText(/navlun değişebilir/)).toBeInTheDocument();
  });
});

describe('Takip gir', () => {
  it('keeps the quick chips and fills the typed field from them', async () => {
    const validUntil = shiftDate(today, 20);
    mockApi({
      ...sessionFor(REP),
      'GET /api/quotes/q1': quote({ status: 'SENT', validUntil, daysLeft: 20 }),
    });
    renderApp('/quotes/q1');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'Takip gir' }));
    const dialog = await screen.findByRole('dialog');
    await user.click(within(dialog).getByRole('radio', { name: 'Düşünüyor' }));
    await user.click(within(dialog).getByRole('radio', { name: 'Yarın' }));
    expect(within(dialog).getByRole('textbox', { name: 'Bir sonraki takip' })).toHaveValue(formatDate(shiftDate(today, 1)));
    // beyond the validity end: the rule's Turkish reason, nothing is clamped
    await replaceText(user, within(dialog).getByRole('textbox', { name: 'Bir sonraki takip' }), formatDate(shiftDate(today, 25)));
    expect(await within(dialog).findByText(/geçerlilik bitişinden sonra olamaz/)).toBeInTheDocument();
  });
});

describe('Rapor dönemi', () => {
  const emptyReport = { summary: { missed: { count: 0, tons: { tons: '0', incomplete: 0 }, value: [] }, lost: { count: 0 }, expired: { count: 0 }, missedByCurrency: [] }, reasons: [], filterOptions: { reasons: [], competitorOrigins: [], countries: [], reps: [] }, list: { items: [], page: 0, size: 50, totalItems: 0 } };
  const setup = () => mockApi({ ...sessionFor(MANAGER), 'GET /api/users/options': [200, []], 'GET /api/reports/missed': emptyReport });

  it('"Tarih seç" starts from the range of the active chip', async () => {
    setup();
    renderApp('/reports/missed');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('radio', { name: 'Tarih seç' }));
    const first = `${today.slice(0, 7)}-01`;
    expect(await screen.findByLabelText('Başlangıç')).toHaveValue(formatDate(first));
    expect(screen.getByLabelText('Bitiş').value).toMatch(/^[0-9]{2}[.][0-9]{2}[.][0-9]{4}$/);
  });

  it('does not reload the report while Bitiş is before Başlangıç and offers to swap', async () => {
    const calls = setup();
    renderApp('/reports/missed?period=custom&from=2026-11-01&to=2026-11-30');
    const user = userEvent.setup();
    await screen.findByText('01.11.2026 – 30.11.2026 · 30 gün');
    const before = calls.filter((c) => c.path === '/api/reports/missed').length;
    await replaceText(user, screen.getByLabelText('Bitiş'), '15.10.2026');
    expect(await screen.findByText(/Bitiş tarihi başlangıçtan önce olamaz\./)).toBeInTheDocument();
    await new Promise((r) => setTimeout(r, 100));
    expect(calls.filter((c) => c.path === '/api/reports/missed').length).toBe(before);
    await user.click(screen.getByRole('button', { name: 'Tarihleri yer değiştir' }));
    await waitFor(() => {
      const last = calls.filter((c) => c.path === '/api/reports/missed').at(-1);
      expect(last.params).toMatchObject({ from: '2026-10-15', to: '2026-11-01' });
    });
  });
});

describe('Takım teklifleri filtresi', () => {
  it('uses the range field for the sent date and sends ISO dates', async () => {
    const calls = mockApi({
      ...sessionFor(MANAGER),
      'GET /api/quotes/team': { items: [], page: 0, size: 50, totalItems: 0 },
      'GET /api/users/options': [200, []],
    });
    const { container } = renderApp('/quotes?sentFrom=2026-11-01&sentTo=2026-11-10');
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Filtre (1)' }));
    await screen.findAllByLabelText('Başlangıç');
    expect(container.querySelector('input[type="date"]')).toBeNull();
    await waitFor(() => expect(calls.some((c) => c.path === '/api/quotes/team')).toBe(true));
    expect(calls.find((c) => c.path === '/api/quotes/team').params).toMatchObject({ sentFrom: '2026-11-01', sentTo: '2026-11-10' });
  });
});
