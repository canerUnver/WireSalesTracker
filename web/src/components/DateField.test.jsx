import { useState } from 'react';
import { describe, expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { DateField, DateRangeField } from './DateField.jsx';

function Harness({ initial = '', spy, ...rest }) {
  const [v, setV] = useState(initial);
  return (
    <>
      <DateField
        label="Gönderim tarihi"
        name="sentAt"
        value={v}
        onChange={(x) => {
          setV(x);
          spy?.(x);
        }}
        {...rest}
      />
      <output data-testid="val">{v}</output>
    </>
  );
}

const input = () => screen.getByLabelText('Gönderim tarihi');

describe('DateField typing', () => {
  it('shows the Turkish placeholder and numeric keyboard', () => {
    render(<Harness />);
    expect(input()).toHaveAttribute('placeholder', 'gg.aa.yyyy');
    expect(input()).toHaveAttribute('inputmode', 'numeric');
    expect(input()).toHaveAttribute('type', 'text'); // never the browser's own date input
  });

  it.each([
    ['14112026', '14.11.2026'],
    ['14/11/2026', '14.11.2026'],
    ['14.11.2026', '14.11.2026'],
  ])('turns "%s" into 2026-11-14', async (typed, shown) => {
    const spy = vi.fn();
    render(<Harness spy={spy} />);
    const user = userEvent.setup();
    await user.type(input(), typed);
    expect(input()).toHaveValue(shown);
    expect(screen.getByTestId('val')).toHaveTextContent('2026-11-14');
    expect(spy).toHaveBeenLastCalledWith('2026-11-14');
  });

  it('reads a two-digit year on blur', async () => {
    render(<Harness />);
    const user = userEvent.setup();
    await user.type(input(), '14.11.26');
    await user.tab();
    expect(input()).toHaveValue('14.11.2026');
    expect(screen.getByTestId('val')).toHaveTextContent('2026-11-14');
  });

  it('says so when the day does not exist and keeps the typed text', async () => {
    render(<Harness />);
    const user = userEvent.setup();
    await user.type(input(), '31022026');
    await user.tab();
    expect(await screen.findByText(/Böyle bir tarih yok \(31\.02\.2026\)\./)).toBeInTheDocument();
    expect(input()).toHaveValue('31.02.2026');
    expect(screen.getByTestId('val')).toHaveTextContent('');
  });

  it('asks for the right format on unreadable text', async () => {
    render(<Harness />);
    const user = userEvent.setup();
    await user.type(input(), '14.11');
    await user.tab();
    expect(await screen.findByText(/Tarihi gün\.ay\.yıl olarak yazın, örneğin 14\.11\.2026\./)).toBeInTheDocument();
  });

  it('tells the Turkish reason for a date outside the bounds and does not clamp it', async () => {
    render(<Harness min="2026-11-03" minReason="talep tarihinden önce olamaz" max="2026-11-14" maxReason="gelecek bir tarih olamaz" />);
    const user = userEvent.setup();
    await user.type(input(), '01.11.2026');
    expect(await screen.findByText(/Gönderim tarihi en erken 03\.11\.2026 olabilir: talep tarihinden önce olamaz\./)).toBeInTheDocument();
    expect(screen.getByTestId('val')).toHaveTextContent('2026-11-01'); // kept as typed
    await user.clear(input());
    await user.type(input(), '20.11.2026');
    expect(await screen.findByText(/en geç 14\.11\.2026 olabilir: gelecek bir tarih olamaz\./)).toBeInTheDocument();
  });

  it('marks a later pair member red when its lower bound moves, without clearing it', () => {
    const { rerender } = render(<Harness initial="2026-11-05" min="2026-11-01" minReason="talep tarihinden önce olamaz" />);
    expect(screen.queryByText(/en erken/)).not.toBeInTheDocument();
    rerender(<Harness initial="2026-11-05" min="2026-11-10" minReason="talep tarihinden önce olamaz" />);
    expect(screen.getByText(/en erken 10\.11\.2026 olabilir: talep tarihinden önce olamaz\./)).toBeInTheDocument();
    expect(input()).toHaveValue('05.11.2026');
  });

  it('reports its problems to the form so a save can be blocked', async () => {
    const onErrorChange = vi.fn();
    render(<Harness onErrorChange={onErrorChange} />);
    const user = userEvent.setup();
    await user.type(input(), '31022026');
    await user.tab();
    expect(onErrorChange).toHaveBeenLastCalledWith('sentAt', expect.objectContaining({ kind: 'parse' }));
    await user.clear(input());
    await user.type(input(), '14112026');
    expect(onErrorChange).toHaveBeenLastCalledWith('sentAt', null);
  });

  it('explains non-obvious bounds in a hint before any error', () => {
    render(<Harness bounds={{ min: '2026-11-03', minNote: 'talep tarihi', max: '2026-11-14', minReason: 'x' }} />);
    expect(screen.getByText(/En erken 03\.11\.2026 \(talep tarihi\), en geç/)).toBeInTheDocument();
  });
});

describe('DateField calendar', () => {
  it('opens a Turkish, Monday-first calendar', async () => {
    render(<Harness initial="2026-11-14" />);
    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: 'Takvimi aç' }));
    const dialog = await screen.findByRole('dialog', { name: 'Takvim' });
    expect(within(dialog).getByText('Kasım 2026')).toBeInTheDocument();
    expect(within(dialog).getAllByRole('columnheader').map((c) => c.textContent)).toEqual(['Pzt', 'Sal', 'Çar', 'Per', 'Cum', 'Cmt', 'Paz']);
    // the selected day has the focus
    expect(document.activeElement).toHaveAttribute('data-iso', '2026-11-14');
    expect(document.activeElement).toHaveAttribute('aria-label', '14 Kasım 2026, Cumartesi');
  });

  it('works with the keyboard only: arrows, PageDown, Enter, Esc', async () => {
    render(<Harness initial="2026-11-14" />);
    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: 'Takvimi aç' }));
    await screen.findByRole('dialog', { name: 'Takvim' });
    await user.keyboard('{ArrowRight}');
    expect(document.activeElement).toHaveAttribute('data-iso', '2026-11-15');
    await user.keyboard('{ArrowDown}');
    expect(document.activeElement).toHaveAttribute('data-iso', '2026-11-22');
    await user.keyboard('{PageDown}');
    expect(document.activeElement).toHaveAttribute('data-iso', '2026-12-22');
    await user.keyboard('{Home}');
    expect(document.activeElement).toHaveAttribute('data-iso', '2026-12-21'); // Monday
    await user.keyboard('{Enter}');
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(screen.getByTestId('val')).toHaveTextContent('2026-12-21');
    expect(input()).toHaveValue('21.12.2026');
    expect(input()).toHaveFocus();

    await user.click(screen.getByRole('button', { name: 'Takvimi aç' }));
    await screen.findByRole('dialog', { name: 'Takvim' });
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(screen.getByTestId('val')).toHaveTextContent('2026-12-21'); // Esc changes nothing
    expect(input()).toHaveFocus();
  });

  it('does not close a surrounding handler with Esc inside the calendar', async () => {
    const outer = vi.fn();
    document.addEventListener('keydown', outer);
    render(<Harness initial="2026-11-14" />);
    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: 'Takvimi aç' }));
    await screen.findByRole('dialog', { name: 'Takvim' });
    outer.mockClear();
    await user.keyboard('{Escape}');
    expect(outer).not.toHaveBeenCalled();
    document.removeEventListener('keydown', outer);
  });

  it('greys out days outside the bounds and says why', async () => {
    const spy = vi.fn();
    render(<Harness initial="2026-11-10" spy={spy} min="2026-11-03" minReason="talep tarihinden önce olamaz" max="2026-11-14" maxReason="gelecek bir tarih olamaz" />);
    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: 'Takvimi aç' }));
    const dialog = await screen.findByRole('dialog', { name: 'Takvim' });
    const early = within(dialog).getByRole('button', { name: /^1 Kasım 2026/ });
    expect(early).toHaveAttribute('aria-disabled', 'true');
    expect(early).toHaveAccessibleName(/Seçilemez: talep tarihinden önce olamaz/);
    const late = within(dialog).getByRole('button', { name: /^20 Kasım 2026/ });
    expect(late).toHaveAccessibleName(/Seçilemez: gelecek bir tarih olamaz/);
    spy.mockClear();
    await user.click(early);
    expect(spy).not.toHaveBeenCalled();
    expect(screen.getByRole('dialog', { name: 'Takvim' })).toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', { name: /^12 Kasım 2026/ }));
    expect(spy).toHaveBeenCalledWith('2026-11-12');
  });

  it('shows "Temizle" only for optional fields', async () => {
    const { unmount } = render(<Harness initial="2026-11-14" />);
    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: 'Takvimi aç' }));
    await screen.findByRole('dialog', { name: 'Takvim' });
    expect(screen.queryByRole('button', { name: 'Temizle' })).not.toBeInTheDocument();
    unmount();
    render(<Harness initial="2026-11-14" optional />);
    await user.click(screen.getByRole('button', { name: 'Takvimi aç' }));
    await user.click(await screen.findByRole('button', { name: 'Temizle' }));
    expect(screen.getByTestId('val')).toHaveTextContent('');
    expect(input()).toHaveValue('');
  });

  it('switches to a month grid from the title', async () => {
    render(<Harness initial="2026-11-14" />);
    const user = userEvent.setup();
    await user.click(screen.getByRole('button', { name: 'Takvimi aç' }));
    const dialog = await screen.findByRole('dialog', { name: 'Takvim' });
    await user.click(within(dialog).getByRole('button', { name: /Ay seç/ }));
    await user.click(within(dialog).getByRole('button', { name: 'Mart 2026' }));
    expect(within(dialog).getByText('Mart 2026')).toBeInTheDocument();
  });
});

describe('DateRangeField', () => {
  const field = (name) => screen.getByLabelText(name);

  it('does not report a range whose end is before its start, and offers to swap', async () => {
    const spy = vi.fn();
    render(<DateRangeField from="2026-11-01" to="2026-11-30" onChange={spy} />);
    expect(screen.getByText('01.11.2026 – 30.11.2026 · 30 gün')).toBeInTheDocument();
    const user = userEvent.setup();
    spy.mockClear();
    await user.clear(field('Bitiş'));
    await user.type(field('Bitiş'), '15.10.2026');
    expect(await screen.findByText(/Bitiş tarihi başlangıçtan önce olamaz\./)).toBeInTheDocument();
    expect(spy.mock.calls.some(([, t]) => t === '2026-10-15')).toBe(false); // the report is not asked
    await user.click(screen.getByRole('button', { name: 'Tarihleri yer değiştir' }));
    expect(spy).toHaveBeenLastCalledWith('2026-10-15', '2026-11-01');
    expect(field('Başlangıç')).toHaveValue('15.10.2026');
    expect(field('Bitiş')).toHaveValue('01.11.2026');
  });

  it('opens the Bitiş calendar after a day was picked for Başlangıç', async () => {
    const spy = vi.fn();
    render(<DateRangeField from="2026-11-01" to="2026-11-30" onChange={spy} />);
    const user = userEvent.setup();
    await user.click(screen.getAllByRole('button', { name: 'Takvimi aç' })[0]);
    const dialog = await screen.findByRole('dialog', { name: 'Takvim' });
    expect(within(dialog).getByText('Başlangıç gününü seçin')).toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', { name: /^5 Kasım 2026/ }));
    expect(spy).toHaveBeenLastCalledWith('2026-11-05', '2026-11-30');
    const second = await screen.findByRole('dialog', { name: 'Takvim' });
    expect(within(second).getByText('Bitiş gününü seçin')).toBeInTheDocument();
    // days before Başlangıç cannot be picked as Bitiş
    expect(within(second).getByRole('button', { name: /^3 Kasım 2026/ })).toHaveAttribute('aria-disabled', 'true');
  });

  it('limits a report period to five years', async () => {
    render(<DateRangeField from="2020-01-01" to="2020-12-31" maxYears={5} onChange={() => {}} />);
    const user = userEvent.setup();
    await user.clear(field('Bitiş'));
    await user.type(field('Bitiş'), '01.01.2026');
    expect(await screen.findByText(/En fazla 5 yıllık dönem seçilebilir./)).toBeInTheDocument();
  });
});
