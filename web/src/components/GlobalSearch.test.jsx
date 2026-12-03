import { describe, expect, it } from 'vitest';
import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MANAGER, REP, mockApi, renderApp, sessionFor } from '../test/utils.jsx';
import { rememberRecent } from '../lib/recent.js';

const today = {
  'GET /api/quotes/my-follow-ups': { due: [], recentlyExpired: [], expiringSoon: [] },
  'GET /api/quotes/awaiting-confirmation': { alertDays: 3, items: [] },
};
const cust = (i) => ({ id: `c${i}`, name: `Fischer Agro ${i}`, countryCode: 'DE', segment: 'DISTRIBUTOR', ownerName: 'Ayşe Yılmaz' });
const quote = (i) => ({
  id: `q${i}`, quoteNo: `Q-2026-0000${i}`, revisionNo: 1, status: 'SENT', customer: { id: 'c1', name: 'Fischer Agro 1', countryCode: 'DE' },
  currency: 'EUR', quoteTotal: '5000', totalTons: '2', tonsIncomplete: false,
});
const last = (calls, path) => calls.filter((c) => c.path === path).pop();

describe('GlobalSearch', () => {
  it('searches customers and own quotes for a rep after 2 characters, in two groups', async () => {
    const calls = mockApi({
      ...today, ...sessionFor(REP),
      'GET /api/customers': [200, [cust(1), cust(2)], { 'X-Total-Count': '7' }],
      'GET /api/quotes/mine': { items: [quote(1)], page: 0, size: 5, totalItems: 1 },
    });
    renderApp('/today');
    const user = userEvent.setup();
    const box = await screen.findByRole('combobox', { name: 'Müşteri veya teklif ara' });
    await user.type(box, 'f');
    expect(await screen.findByText('En az 2 harf yazın.')).toBeInTheDocument();
    await user.type(box, 'is');
    const list = await screen.findByRole('listbox');
    expect(await within(list).findByText('Fischer Agro 2')).toBeInTheDocument();
    expect(within(list).getByRole('group', { name: 'Müşteriler' })).toBeInTheDocument();
    expect(within(list).getByRole('group', { name: 'Teklifler' })).toBeInTheDocument();
    expect(within(list).getByRole('option', { name: /Tüm müşterilerde ara: “fis” \(7\)/ })).toHaveAttribute('href', '/customers?q=fis');
    expect(within(list).queryByRole('option', { name: /Tüm tekliflerde ara/ })).not.toBeInTheDocument(); // only when more than 5
    expect(last(calls, '/api/customers').params).toMatchObject({ q: 'fis', size: '5' });
    expect(last(calls, '/api/quotes/mine').params).toMatchObject({ q: 'fis', size: '5' });
    expect(calls.some((c) => c.path === '/api/quotes/team')).toBe(false);
  });

  it('uses the team endpoint for a manager', async () => {
    mockApi({
      ...today, ...sessionFor(MANAGER),
      'GET /api/reports/weekly-digest': [500, { code: 'INTERNAL_ERROR' }],
      'GET /api/customers': [200, [], { 'X-Total-Count': '0' }],
      'GET /api/quotes/team': { items: [quote(1)], page: 0, size: 5, totalItems: 12 },
    });
    renderApp('/today');
    const user = userEvent.setup();
    await user.type(await screen.findByPlaceholderText('Müşteri veya teklif ara'), 'fis'); // the manager's Bugün has its own select
    const list = await screen.findByRole('listbox');
    expect(await within(list).findByRole('option', { name: /Tüm tekliflerde ara: “fis” \(12\)/ })).toHaveAttribute('href', '/quotes?view=all&q=fis');
    expect(await within(list).findByText(/“fis” için sonuç yok\./)).toBeInTheDocument();
    expect(within(list).getByRole('link', { name: 'Yeni müşteri ekle' })).toHaveAttribute('href', '/customers/new?name=fis');
  });

  it('moves with the arrows, opens with Enter and closes with Esc', async () => {
    mockApi({
      ...today, ...sessionFor(REP),
      'GET /api/customers': [200, [cust(1)], { 'X-Total-Count': '1' }],
      'GET /api/quotes/mine': { items: [quote(1)], page: 0, size: 5, totalItems: 1 },
      'GET /api/customers/c1': [404, { code: 'NOT_FOUND' }],
      'GET /api/customers/c1/contacts': [200, []],
      'GET /api/quotes/q1': [404, { code: 'NOT_FOUND' }],
    });
    renderApp('/today');
    const user = userEvent.setup();
    const box = await screen.findByRole('combobox');
    await user.type(box, 'fis');
    await screen.findByText('Fischer Agro 1', { selector: '.sr-main' });
    await user.keyboard('{ArrowDown}{ArrowDown}');
    expect(box.getAttribute('aria-activedescendant')).toMatch(/-1$/);
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument();
    await user.click(box);
    await user.type(box, '{ArrowDown}{Enter}');
    await waitFor(() => expect(screen.queryByRole('combobox', { expanded: true })).not.toBeInTheDocument());
  });

  it('focuses the field with Ctrl+K and "/" and lists recently opened records on focus', async () => {
    mockApi({ ...today, ...sessionFor(REP) });
    renderApp('/today');
    const user = userEvent.setup();
    const box = await screen.findByRole('combobox');
    rememberRecent('u-rep', { type: 'customer', id: 'c9', label: 'Zeta Tel', sub: 'Almanya' });
    await user.keyboard('{Control>}k{/Control}');
    expect(box).toHaveFocus();
    expect(await screen.findByText('Son açılanlar')).toBeInTheDocument();
    expect(screen.getByRole('option', { name: /Zeta Tel/ })).toHaveAttribute('href', '/customers/c9');
    box.blur();
    document.body.focus();
    await user.keyboard('/');
    expect(box).toHaveFocus();
  });

  it('shows "Arama yapılamadı." for one failing group while the other still shows results', async () => {
    mockApi({
      ...today, ...sessionFor(REP),
      'GET /api/customers': [500, { code: 'INTERNAL_ERROR' }],
      'GET /api/quotes/mine': { items: [quote(1)], page: 0, size: 5, totalItems: 1 },
    });
    renderApp('/today');
    const user = userEvent.setup();
    await user.type(await screen.findByRole('combobox'), 'fis');
    expect(await screen.findByText(/Arama yapılamadı\./)).toBeInTheDocument();
    expect(await screen.findByText(/Q-2026-00001 · Fischer Agro 1/)).toBeInTheDocument();
  });
});
