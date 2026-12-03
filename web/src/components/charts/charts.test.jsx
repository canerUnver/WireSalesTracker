import { describe, expect, it } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import BarList from './BarList.jsx';
import BigNumber from './BigNumber.jsx';
import MonthColumns from './MonthColumns.jsx';
import OutcomeBar from './OutcomeBar.jsx';
import TargetProgress from './TargetProgress.jsx';
import { widthPct } from './scale.js';

const wrap = (ui) => render(<MemoryRouter>{ui}</MemoryRouter>);

describe('scale', () => {
  it('scales a value against the maximum', () => {
    expect(widthPct('50', '200')).toBe(25);
    expect(widthPct('5', '0')).toBe(0);
  });
});

describe('BarList', () => {
  const items = Array.from({ length: 9 }, (_, i) => ({ key: `k${i}`, label: `Neden ${i}`, value: String(100 - i), display: `${100 - i} t` }));
  it('sorts by value, shows 7 rows and expands the rest with the "Diğer n" row', async () => {
    wrap(<BarList items={[...items].reverse()} limit={7} noun="neden" ariaLabel="Neden kaybettik?" tone="missed" />);
    const img = screen.getByRole('img', { name: /Neden kaybettik\?/ });
    expect(within(img).getAllByText(/^Neden \d$/)).toHaveLength(7);
    expect(within(img).getAllByText(/ t$/)[0]).toHaveTextContent('100 t'); // largest first
    await userEvent.setup().click(screen.getByRole('button', { name: 'Diğer 2 neden – göster' }));
    expect(within(screen.getByRole('img')).getAllByText(/^Neden \d$/)).toHaveLength(9);
  });
  it('keeps the natural order with sort="none", prints values and has a hidden table', () => {
    wrap(<BarList items={[{ key: 'a', label: '0–3 gün', value: '2', display: '2 teklif' }, { key: 'b', label: '4–7 gün', value: '9', display: '9 teklif' }]} sort="none" ariaLabel="Teklif yaşı" />);
    const rows = screen.getAllByText(/gün$/).map((e) => e.textContent);
    expect(rows[0]).toBe('0–3 gün');
    expect(screen.getByRole('table', { hidden: true }).parentElement).toHaveClass('sr-only'); // wrapped so it cannot widen the page
    expect(screen.getAllByText('9 teklif').length).toBeGreaterThan(0);
  });
  it('says so when there is no data', () => {
    wrap(<BarList items={[]} ariaLabel="x" />);
    expect(screen.getByText('Bu dönemde veri yok.')).toBeInTheDocument();
  });
});

describe('BigNumber', () => {
  it('shows ≥, the comparison arrow in the good direction and the words', () => {
    wrap(<BigNumber label="Kazanılan ton" value="812 t" prefix="≥" compare={{ label: 'Geçen hafta', value: '700 t', a: '812', b: '700', good: 'up' }} href="/reports/won" />);
    expect(screen.getByText('Kazanılan ton')).toBeInTheDocument();
    expect(screen.getByLabelText('en az')).toHaveTextContent('≥');
    const cmp = screen.getByText(/Geçen hafta: 700 t/);
    expect(cmp).toHaveClass('good');
    expect(cmp).toHaveTextContent('▲');
    expect(screen.getByRole('link')).toHaveAttribute('href', '/reports/won');
  });
  it('is red when the move is against the good direction and grey when equal', () => {
    const { rerender } = wrap(<BigNumber label="Kaçan ton" value="9 t" compare={{ label: 'Geçen hafta', value: '3 t', a: '9', b: '3', good: 'down' }} />);
    expect(screen.getByText(/Geçen hafta/)).toHaveClass('bad');
    rerender(<MemoryRouter><BigNumber label="Kaçan ton" value="3 t" compare={{ label: 'Geçen hafta', value: '3 t', a: '3', b: '3', good: 'down' }} /></MemoryRouter>);
    expect(screen.getByText(/Geçen hafta/)).toHaveClass('grey');
  });
  it('prints one line per currency without summing', () => {
    wrap(<BigNumber label="Kaçan tutar" lines={['1.000 EUR', '2.000 USD']} />);
    expect(screen.getByText('1.000 EUR')).toBeInTheDocument();
    expect(screen.getByText('2.000 USD')).toBeInTheDocument();
  });
});

describe('TargetProgress', () => {
  it('shows the API attainment, the tons and the projection', () => {
    wrap(<TargetProgress label="Bu ay hedef" actual={{ tons: '812' }} target={{ tons: '1000' }} attainment="0.812" projected={{ tons: '1010', attainment: '1.01' }} />);
    expect(screen.getByText('%81')).toBeInTheDocument();
    expect(screen.getByText('812,0 t / 1.000,0 t')).toBeInTheDocument();
    expect(screen.getByText('Bu hızla ay sonu: 1.010,0 t (%101)')).toBeInTheDocument();
    expect(screen.queryByText('Hedef aşıldı')).not.toBeInTheDocument();
  });
  it('says "Hedef aşıldı" above 100 % and shows no bar without a target', () => {
    const { rerender, container } = wrap(<TargetProgress label="Bu ay hedef" actual={{ tons: '1200' }} target={{ tons: '1000' }} attainment="1.2" />);
    expect(screen.getByText(/Hedef aşıldı/)).toBeInTheDocument();
    expect(container.querySelector('.tp-fill').style.width).toBe('100%');
    rerender(<MemoryRouter><TargetProgress label="Bu ay hedef" actual={{ tons: '5' }} target={null} attainment={null} /></MemoryRouter>);
    expect(screen.getByText('Hedef girilmemiş.')).toBeInTheDocument();
    expect(container.querySelector('.tp-track')).toBeNull();
  });
});

describe('MonthColumns', () => {
  const months = [
    { month: '2026-09-01', won: { tons: '800', incomplete: 0 }, missed: { tons: '200', incomplete: 0 } },
    { month: '2026-10-01', won: { tons: '400', incomplete: 1 }, missed: { tons: '100', incomplete: 0 } },
  ];
  it('prints a value above every column, the month names and the words on the last month only', () => {
    wrap(<MonthColumns months={months} ariaLabel="Aylara göre kazanılan ve kaçan ton" />);
    expect(screen.getByRole('img', { name: 'Aylara göre kazanılan ve kaçan ton' })).toBeInTheDocument();
    expect(screen.getByText('Eyl')).toBeInTheDocument();
    expect(screen.getByText('Eki')).toBeInTheDocument();
    expect(screen.getAllByText('Kazanılan', { selector: '.mc-word' })).toHaveLength(1);
    expect(screen.getByText('≥ 400,0 t', { selector: '.mc-val' })).toBeInTheDocument();
    expect(screen.getByRole('table', { hidden: true })).toBeInTheDocument();
  });
  it('shows nothing drawn when every value is zero', () => {
    wrap(<MonthColumns months={[{ month: '2026-09-01', won: { tons: '0' }, missed: { tons: '0' } }]} ariaLabel="x" />);
    expect(screen.getByText('Bu dönemde veri yok.')).toBeInTheDocument();
  });
});

describe('OutcomeBar', () => {
  it('draws segments in order with labels inside wide ones and under narrow ones', () => {
    const { container } = wrap(
      <OutcomeBar
        quoted={{ tons: '1000', count: 40 }}
        segments={[
          { key: 'won', label: 'Kazanıldı', tons: '600' },
          { key: 'missed', label: 'Kaçtı', tons: '300' },
          { key: 'open', label: 'Açık', tons: '60' },
          { key: 'other', label: 'Diğer', tons: '40' },
        ]}
      />,
    );
    expect(screen.getByRole('heading', { name: 'Teklif edilen 1.000,0 t (40 teklif) nereye gitti?' })).toBeInTheDocument();
    const segs = [...container.querySelectorAll('.ob-seg')];
    expect(segs.map((s) => s.className.replace('ob-seg ', ''))).toEqual(['won', 'missed', 'open', 'other']);
    expect(segs[0].style.width).toBe('60%');
    expect(within(segs[0]).getByText('Kazanıldı 600,0 t')).toBeInTheDocument();
    expect(within(segs[2]).queryByText(/Açık/)).toBeNull(); // 6 % wide: label goes under the bar
    expect(container.querySelector('.ob-under')).toHaveTextContent('Açık 60,0 t');
  });
});
