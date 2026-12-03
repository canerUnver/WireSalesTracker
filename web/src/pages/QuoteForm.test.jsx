import { describe, expect, it } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { REP, mockApi, renderApp, sessionFor } from '../test/utils.jsx';

const customer = { id: 'c1', name: 'Acme GmbH', countryCode: 'DE', segment: 'DISTRIBUTOR', ownerName: 'Ayşe Yılmaz', version: 0 };
const savedLine = {
  id: 'l1', lineNo: 1, productCategory: 'GALVANIZED_WIRE', unit: 'TON', quantity: '10', unitPrice: '580', estimatedTons: '10.000',
  tonsUnknown: false, lineTotal: '5800.00', pricePerTon: '580.00', listPricePerTon: '640.00', floorPricePerTon: '600.00', discountPct: '9.4', belowFloor: true,
};
const savedQuote = (over = {}) => ({
  id: 'q1', quoteNo: 'Q-2026-00050', revisionNo: 1, status: 'DRAFT', version: 0, currency: 'EUR', customer,
  quoteTotal: '5800.00', totalTons: '10.000', tonsIncomplete: false, containerEstimate: '0.4', lines: [savedLine], activities: [],
  owner: { id: REP.id, fullName: REP.fullName, active: true }, ...over,
});

const handlers = (extra = {}) => ({
  ...sessionFor(REP),
  'GET /api/quotes/defaults': { defaultValidityDays: 14, followUpBusinessDays: 3, tonsPerContainer: '25', defaultPlaces: { EXW: 'Plant gate', CIF: '' } },
  'GET /api/customers': [200, [customer], { 'X-Total-Count': '1' }],
  'GET /api/quotes/prefill': {
    customerId: 'c1', basedOnQuoteId: 'q0', basedOnQuoteNo: 'Q-2026-00031', currency: 'EUR', incoterm: 'CIF', namedPlace: 'Hamburg',
    advancePercent: 30, balanceMethod: 'LC_AT_SIGHT', paymentNote: '90 gün vadeli L/C', defaultPlaces: {},
  },
  'GET /api/quotes/price-history': { quoted: [], won: [], target: [], medianWindowDays: 90, countryMedians: [] },
  ...extra,
});

async function pickCustomer(user) {
  await user.type(await screen.findByLabelText('Müşteri ara (en az 2 harf)'), 'acme');
  await user.click(await screen.findByRole('button', { name: /Acme GmbH/ }));
}

async function fillLine(user) {
  await user.type(screen.getByLabelText(/^Miktar/), '10');
  await user.type(screen.getByLabelText(/^Birim fiyat/), '580');
}

describe('Yeni teklif', () => {
  it('fills the terms from the last quote, shows the banner and never overwrites typed values', async () => {
    mockApi(handlers());
    renderApp('/quotes/new');
    const user = userEvent.setup();
    await user.type(await screen.findByLabelText('Teslim yeri'), 'Merkez fabrika');
    await pickCustomer(user);

    expect(await screen.findByText('Son teklif Q-2026-00031 bilgileriyle dolduruldu. Kontrol edin.')).toBeInTheDocument();
    expect(screen.getByLabelText('Teslim şekli')).toHaveValue('CIF');
    expect(screen.getByLabelText('Peşinat (%)')).toHaveValue('30');
    expect(screen.getByLabelText('Ödeme notu')).toHaveValue('90 gün vadeli L/C');
    expect(screen.getByRole('radio', { name: 'EUR' })).toBeChecked();
    expect(screen.getByLabelText('Teslim yeri')).toHaveValue('Merkez fabrika'); // typed value kept
  });

  it('shows no banner when there is no earlier quote', async () => {
    mockApi(handlers({ 'GET /api/quotes/prefill': { customerId: 'c1', basedOnQuoteNo: null, currency: null, incoterm: null, defaultPlaces: {} } }));
    renderApp('/quotes/new');
    await pickCustomer(userEvent.setup());
    await screen.findByText('Acme GmbH', { selector: 'strong' });
    expect(screen.queryByText(/bilgileriyle dolduruldu/)).not.toBeInTheDocument();
  });

  it('hides and clears the balance method at 100 % advance, and toggles the freight date by Incoterm', async () => {
    mockApi(handlers());
    renderApp('/quotes/new');
    const user = userEvent.setup();
    await pickCustomer(user);
    await screen.findByText(/bilgileriyle dolduruldu/);

    expect(screen.getByLabelText('Navlun geçerlilik tarihi')).toBeInTheDocument(); // CIF
    expect(screen.getByLabelText('Bakiye ödeme şekli')).toHaveValue('LC_AT_SIGHT');
    await user.clear(screen.getByLabelText('Peşinat (%)'));
    await user.type(screen.getByLabelText('Peşinat (%)'), '100');
    expect(screen.queryByLabelText('Bakiye ödeme şekli')).not.toBeInTheDocument();
    await user.clear(screen.getByLabelText('Peşinat (%)'));
    await user.type(screen.getByLabelText('Peşinat (%)'), '30');
    expect(screen.getByLabelText('Bakiye ödeme şekli')).toHaveValue(''); // cleared, not remembered

    await user.selectOptions(screen.getByLabelText('Teslim şekli'), 'FOB');
    expect(screen.queryByLabelText('Navlun geçerlilik tarihi')).not.toBeInTheDocument();
  });

  it('saves the draft, marks it sent and sends no totals computed by the browser', async () => {
    const calls = mockApi(
      handlers({
        'POST /api/quotes': savedQuote({ lines: [{ ...savedLine, belowFloor: false }] }),
        'POST /api/quotes/q1/send': savedQuote({ status: 'SENT', nextFollowUpDate: '2026-11-17' }),
        'GET /api/quotes/q1': savedQuote({ status: 'SENT' }),
      }),
    );
    renderApp('/quotes/new');
    const user = userEvent.setup();
    await pickCustomer(user);
    await screen.findByText(/bilgileriyle dolduruldu/);
    await fillLine(user);
    await user.click(screen.getByRole('button', { name: 'Kaydet ve gönderildi işaretle' }));

    expect(await screen.findByText('Teklif kaydedildi. Takip tarihi: 17.11.2026.')).toBeInTheDocument();
    const create = calls.find((c) => c.method === 'POST' && c.path === '/api/quotes');
    expect(create.body.customerId).toBe('c1');
    expect(create.body.lines[0]).toMatchObject({ quantity: '10', unitPrice: '580', unit: 'TON' });
    expect(JSON.stringify(create.body)).not.toMatch(/quoteTotal|totalTons|estimatedTons|lineTotal|pricePerTon/);
    const send = calls.find((c) => c.path === '/api/quotes/q1/send');
    expect(send.body.validityDays).toBe(14); // default from /quotes/defaults
  });

  it('keeps the draft, opens the approval sheet and keeps typed data on 409 PRICE_APPROVAL_REQUIRED', async () => {
    const calls = mockApi(
      handlers({
        'POST /api/quotes': savedQuote(),
        'POST /api/quotes/q1/send': [409, { code: 'PRICE_APPROVAL_REQUIRED', details: { lineNos: [1] } }],
        'POST /api/quotes/q1/price-approval': [200, { id: 'a1' }],
        'GET /api/quotes/q1': savedQuote(),
        'GET /api/price-approvals': [200, { items: [], page: 0, size: 200, totalItems: 0 }],
      }),
    );
    renderApp('/quotes/new');
    const user = userEvent.setup();
    await pickCustomer(user);
    await screen.findByText(/bilgileriyle dolduruldu/);
    await fillLine(user);
    await user.click(screen.getByRole('button', { name: 'Kaydet ve gönderildi işaretle' }));

    const dialog = await screen.findByRole('dialog', { name: 'Fiyat onayı iste' });
    expect(within(dialog).getByText(/1\. kalem: 580,00 EUR\/t \(taban 600,00 EUR\/t\)/)).toBeInTheDocument();
    expect(screen.getByLabelText(/^Miktar/)).toHaveValue('10'); // nothing typed is lost
    expect(screen.getByLabelText(/^Birim fiyat/)).toHaveValue('580');

    await user.click(within(dialog).getByRole('button', { name: 'Onay iste' }));
    expect(await within(dialog).findByText(/Bu alanı kontrol edin./)).toBeInTheDocument(); // reason is required
    await user.type(within(dialog).getByLabelText('Neden bu fiyat?'), 'Çin menşeli 585 USD/t');
    await user.click(within(dialog).getByRole('button', { name: 'Onay iste' }));
    expect(await screen.findByText('Onay isteği müdüre gönderildi.')).toBeInTheDocument();
    const approval = calls.find((c) => c.path === '/api/quotes/q1/price-approval');
    expect(approval.body.reason).toBe('Çin menşeli 585 USD/t');
    // the draft was saved once, never created twice
    expect(calls.filter((c) => c.method === 'POST' && c.path === '/api/quotes')).toHaveLength(1);
  });

  it('keeps the whole form filled and offers a retry when the network fails during save', async () => {
    mockApi(handlers({ 'POST /api/quotes': () => { throw new TypeError('offline'); } }));
    renderApp('/quotes/new');
    const user = userEvent.setup();
    await pickCustomer(user);
    await screen.findByText(/bilgileriyle dolduruldu/);
    await fillLine(user);
    await user.click(screen.getByRole('button', { name: 'Kaydet ve gönderildi işaretle' }));

    expect(await screen.findByText('Bağlantı kurulamadı.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Tekrar dene' })).toBeInTheDocument();
    expect(screen.getByLabelText(/^Miktar/)).toHaveValue('10');
    expect(screen.getByLabelText('Teslim yeri')).toHaveValue('Hamburg');
    await waitFor(() => expect(screen.getByRole('button', { name: 'Kaydet ve gönderildi işaretle' })).toBeEnabled());
  });

  it('marks the field named in VALIDATION_ERROR', async () => {
    mockApi(
      handlers({
        'POST /api/quotes': [400, { code: 'VALIDATION_ERROR', details: { fields: { 'lines[0].unitPrice': 'must be positive' } } }],
      }),
    );
    renderApp('/quotes/new');
    const user = userEvent.setup();
    await pickCustomer(user);
    await screen.findByText(/bilgileriyle dolduruldu/);
    await fillLine(user);
    await user.click(screen.getByRole('button', { name: 'Taslak olarak kaydet' }));
    expect(await screen.findByText('Bazı alanlar eksik veya hatalı.')).toBeInTheDocument();
    expect(screen.getByLabelText(/^Birim fiyat/)).toHaveAttribute('aria-invalid', 'true');
  });
});
