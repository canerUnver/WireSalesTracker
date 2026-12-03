import { describe, expect, it } from 'vitest';
import { screen, within } from '@testing-library/react';
import { MANAGER, REP, mockApi, renderApp, sessionFor } from '../test/utils.jsx';
import { navItemsFor } from './AppShell.jsx';

const today = {
  'GET /api/quotes/my-follow-ups': { due: [], recentlyExpired: [], expiringSoon: [] },
  'GET /api/quotes/awaiting-confirmation': { alertDays: 3, items: [] },
  'GET /api/reports/weekly-digest': [500, { code: 'INTERNAL_ERROR' }],
};

describe('role based navigation', () => {
  it('has 4 items for a rep and 5 for a manager (data)', () => {
    expect(navItemsFor('REP').map((i) => i.key)).toEqual(['today', 'quotes', 'customers', 'reports']);
    expect(navItemsFor('MANAGER').map((i) => i.key)).toEqual(['today', 'quotes', 'customers', 'reports', 'approvals']);
  });

  it('renders 4 links and no Onaylar for a rep', async () => {
    mockApi({ ...today, ...sessionFor(REP) });
    renderApp('/today');
    const nav = (await screen.findAllByRole('navigation'))[0];
    expect(within(nav).getAllByRole('link')).toHaveLength(4);
    expect(within(nav).queryByText('Onaylar')).not.toBeInTheDocument();
  });

  it('renders 5 links with the pending-approvals badge for a manager', async () => {
    mockApi({ ...today, ...sessionFor(MANAGER) });
    renderApp('/today');
    const nav = (await screen.findAllByRole('navigation'))[0];
    expect(within(nav).getAllByRole('link')).toHaveLength(5);
    expect(await within(nav).findByLabelText('Onaylar, 3')).toBeInTheDocument();
  });

  it('shows the first name in the top bar', async () => {
    mockApi({ ...today, ...sessionFor(REP) });
    renderApp('/today');
    expect((await screen.findAllByRole('link', { name: 'Hesabım sayfasını aç' }))[0]).toHaveTextContent('Ayşe');
  });

  it('sends a rep away from the manager-only approvals route', async () => {
    mockApi({ ...today, ...sessionFor(REP) });
    renderApp('/approvals');
    expect(await screen.findByRole('heading', { name: 'Bugün' })).toBeInTheDocument();
  });
});

describe('tab bar on form routes (F18)', () => {
  it('is hidden on /quotes/new and shown on Bugün', async () => {
    mockApi({ ...today, ...sessionFor(REP), 'GET /api/quotes/defaults': { defaultValidityDays: 7, followUpBusinessDays: 3, defaultPlaces: {} } });
    const { container } = renderApp('/quotes/new');
    await screen.findByRole('heading', { name: 'Yeni teklif' });
    expect(container.querySelector('.shell')).toHaveClass('no-tabs');
  });
  it('is shown on the list pages', async () => {
    mockApi({ ...today, ...sessionFor(REP) });
    const { container } = renderApp('/today');
    await screen.findByRole('heading', { name: 'Bugün' });
    expect(container.querySelector('.shell')).not.toHaveClass('no-tabs');
  });
});
