import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import ListToolbar from './ListToolbar.jsx';
import DataTable from './DataTable.jsx';
import Drawer from './Drawer.jsx';
import { StatusDot } from './ui.jsx';
import { MenuButton } from './Popover.jsx';
import { quoteViewOf, quoteViewRequest } from '../lib/views.js';

const wrap = (ui) => render(<MemoryRouter>{ui}</MemoryRouter>);

describe('ListToolbar', () => {
  it('shows view tabs, marks the active one and reports a change', async () => {
    const onView = vi.fn();
    wrap(<ListToolbar views={[{ value: 'open', label: 'Açık' }, { value: 'all', label: 'Tümü' }]} view="open" onView={onView} range="1–50 / 120 kayıt" />);
    expect(screen.getByRole('tab', { name: 'Açık' })).toHaveAttribute('aria-selected', 'true');
    await userEvent.setup().click(screen.getByRole('tab', { name: 'Tümü' }));
    expect(onView).toHaveBeenCalledWith('all');
    expect(screen.getByText('1–50 / 120 kayıt')).toBeInTheDocument();
  });

  it('shows the Bugün chip instead of an active tab and removes it', async () => {
    const onRemove = vi.fn();
    wrap(<ListToolbar views={[{ value: 'open', label: 'Açık' }]} view="" onView={() => {}} hiddenView={{ label: 'Gecikmiş takipler', onRemove }} />);
    expect(screen.getByRole('tab', { name: 'Açık' })).toHaveAttribute('aria-selected', 'false');
    await userEvent.setup().click(screen.getByRole('button', { name: /Bugün/ }));
    expect(onRemove).toHaveBeenCalled();
  });

  it('opens the Filtre popover with the fields and closes it with Esc', async () => {
    const user = userEvent.setup();
    wrap(<ListToolbar filter={{ count: 2, fields: <label>Ülke<input /></label>, chips: [], onClear: () => {} }} />);
    await user.click(screen.getByRole('button', { name: 'Filtre (2)' }));
    expect(screen.getByLabelText('Ülke')).toBeInTheDocument();
    await user.keyboard('{Escape}');
    expect(screen.queryByLabelText('Ülke')).not.toBeInTheDocument();
  });
});

describe('DataTable', () => {
  const columns = [
    { key: 'name', header: 'Müşteri', sortKey: 'name', render: (r) => r.name },
    { key: 'tons', header: 'Ton', align: 'right', priority: 2, render: (r) => r.tons },
  ];
  const rows = [{ id: 'a', name: 'Acme', tons: '2 t' }, { id: 'b', name: 'Beta', tons: '3 t' }];
  const sortState = { sort: 'name', dir: 'asc', toggle: vi.fn() };

  it('opens the panel on a plain click and keeps a real link for new tabs', async () => {
    const onRowOpen = vi.fn();
    wrap(<DataTable columns={columns} rows={rows} rowHref={(r) => `/x/${r.id}`} onRowOpen={onRowOpen} selectedId="b" sortState={sortState} />);
    const link = screen.getByRole('link', { name: 'Acme' });
    expect(link).toHaveAttribute('href', '/x/a');
    await userEvent.setup().click(link);
    expect(onRowOpen).toHaveBeenCalledWith(rows[0]);
    expect(screen.getByRole('row', { name: /Beta/ })).toHaveAttribute('aria-selected', 'true');
    expect(screen.getByRole('columnheader', { name: /Müşteri/ })).toHaveAttribute('aria-sort', 'ascending');
  });

  it('keeps row actions in the last column', () => {
    wrap(<DataTable columns={columns} rows={rows} rowHref={(r) => `/x/${r.id}`} rowActions={(r) => <button type="button">İşle {r.name}</button>} />);
    expect(screen.getByRole('button', { name: 'İşle Acme' })).toBeInTheDocument();
  });
});

describe('Drawer', () => {
  it('focuses its title, closes on Esc and moves with the arrow keys on the header', async () => {
    const onClose = vi.fn();
    const onNext = vi.fn();
    const user = userEvent.setup();
    wrap(<Drawer title="Acme" sub="Q-1" fullHref="/quotes/1" onClose={onClose} onNext={onNext}>içerik</Drawer>);
    const title = screen.getByRole('heading', { name: 'Acme' });
    expect(title).toHaveFocus();
    expect(screen.getByRole('dialog')).toHaveAttribute('aria-modal', 'false');
    expect(screen.getByRole('link', { name: 'Tam sayfa aç' })).toHaveAttribute('href', '/quotes/1');
    await user.keyboard('{ArrowDown}');
    expect(onNext).toHaveBeenCalled();
    await user.keyboard('{Escape}');
    expect(onClose).toHaveBeenCalled();
  });
});

describe('StatusDot and MenuButton', () => {
  it('shows the Turkish label with a decorative dot', () => {
    const { container } = render(<StatusDot status="WON" />);
    expect(screen.getByText('Kazanıldı')).toBeInTheDocument();
    expect(container.querySelector('i.green')).toHaveAttribute('aria-hidden', 'true');
  });
  it('lists words in a menu and runs the picked one', async () => {
    const run = vi.fn();
    const user = userEvent.setup();
    render(<MenuButton label="Kapat" items={[{ key: 'w', label: 'Kazanıldı', onClick: run }]} />);
    await user.click(screen.getByRole('button', { name: 'Kapat' }));
    await user.click(screen.getByRole('menuitem', { name: 'Kazanıldı' }));
    expect(run).toHaveBeenCalled();
  });
});

describe('views', () => {
  it('maps old Teklifler links to views', () => {
    expect(quoteViewOf({ followUp: 'due' })).toBe('due');
    expect(quoteViewOf({ expiring: 'soon' })).toBe('expiring');
    expect(quoteViewOf({ status: 'WON' })).toBe('all');
    expect(quoteViewOf({})).toBe('open');
  });
  it('uses the endpoints of the spec per role', () => {
    expect(quoteViewRequest('open', false).path).toBe('/quotes/my-open');
    expect(quoteViewRequest('open', true)).toMatchObject({ path: '/quotes/team', params: { status: 'DRAFT,SENT,NEGOTIATING' } });
    expect(quoteViewRequest('missed', false)).toMatchObject({ path: '/quotes/mine', params: { status: 'LOST,EXPIRED' } });
    expect(quoteViewRequest('old', true).params.followUp).toBe('overdueOld');
  });
});
