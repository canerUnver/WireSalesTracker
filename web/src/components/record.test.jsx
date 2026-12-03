import { describe, expect, it } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { StageBar, stageModel } from './StageBar.jsx';
import { WarningsLine } from './QuoteParts.jsx';

describe('StageBar', () => {
  it('maps every status to the four steps', () => {
    expect(stageModel('DRAFT')).toMatchObject({ steps: ['current', 'future', 'future'], final: null, current: 1 });
    expect(stageModel('SENT').steps).toEqual(['done', 'current', 'future']);
    expect(stageModel('NEGOTIATING').steps).toEqual(['done', 'done', 'current']);
    // a quote that went SENT -> WON still shows step 3 as done (stages, not history)
    expect(stageModel('WON')).toMatchObject({ steps: ['done', 'done', 'done'], final: { tone: 'won' } });
    expect(stageModel('LOST').final.tone).toBe('lost');
    expect(stageModel('EXPIRED').final.text).toBe('Süresi doldu');
    expect(stageModel('NOT_QUOTED')).toMatchObject({ steps: ['done', 'skipped', 'skipped'], final: { tone: 'grey' } });
    expect(stageModel('SUPERSEDED').final.text).toBe('Eski revizyon');
  });

  it('marks the current step and offers the latest revision for a superseded quote', () => {
    render(
      <MemoryRouter>
        <StageBar status="SUPERSEDED" revisions={[{ id: 'r1', revisionNo: 1 }, { id: 'r2', revisionNo: 3 }]} />
      </MemoryRouter>,
    );
    expect(screen.getByRole('link', { name: 'Güncel revizyona git' })).toHaveAttribute('href', '/quotes/r2');
    const { container } = render(<MemoryRouter><StageBar status="SENT" /></MemoryRouter>);
    expect(container.querySelector('[aria-current="step"]')).toHaveTextContent('Gönderildi');
  });

  it('shows "Adım 2 / 4 · Gönderildi" in the compact form', () => {
    render(<MemoryRouter><StageBar status="SENT" compact /></MemoryRouter>);
    expect(screen.getByText('Adım 2 / 4 · Gönderildi')).toBeInTheDocument();
  });
});

describe('WarningsLine', () => {
  it('shows one item as is and several as a count with a Göster button, danger first', async () => {
    const user = userEvent.setup();
    const { rerender } = render(<WarningsLine items={[{ key: 'a', text: 'Navlun süresi doldu' }]} />);
    expect(screen.getByText('Navlun süresi doldu')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Göster' })).not.toBeInTheDocument();
    rerender(<WarningsLine items={[{ key: 'a', text: 'Navlun süresi doldu' }, { key: 'r', text: 'Fiyat onayı reddedildi: düşük', danger: true }]} />);
    expect(screen.getByText(/2 uyarı: Fiyat onayı reddedildi: düşük · Navlun süresi doldu/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Göster' }));
    expect(screen.getAllByRole('listitem')[0]).toHaveTextContent('Fiyat onayı reddedildi');
  });
  it('renders nothing without items', () => {
    const { container } = render(<WarningsLine items={[]} />);
    expect(container).toBeEmptyDOMElement();
  });
});
