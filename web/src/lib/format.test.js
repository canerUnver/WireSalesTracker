import { describe, expect, it } from 'vitest';
import {
  daysLeftText,
  formatContainers,
  formatDate,
  formatDateTime,
  formatDayRange,
  formatFollowUpPercent,
  formatNumber,
  formatPercentPoints,
  formatMoney,
  formatMoneyList,
  formatPercent,
  formatPricePerTon,
  formatQuoteNo,
  formatTons,
  normalizeText,
  shiftDate,
} from './format.js';
import { periodRange } from './period.js';

describe('money (tr-TR)', () => {
  it('shows amount + currency with thousands dots and decimal comma', () => {
    expect(formatMoney('12450', 'USD', 2)).toBe('12.450,00 USD');
    expect(formatMoney('1245300', 'USD')).toBe('1.245.300 USD');
    expect(formatMoney('8900', 'EUR', 2)).toBe('8.900,00 EUR');
  });
  it('shows TRY as TL', () => {
    expect(formatMoney('1250000', 'TRY', 2)).toBe('1.250.000,00 TL');
  });
  it('shows a dash for missing values', () => {
    expect(formatMoney(null, 'USD')).toBe('—');
  });
  it('lists one line per currency in the order USD, EUR, TL and never sums them', () => {
    const lines = formatMoneyList([
      { currency: 'TRY', value: '500' },
      { currency: 'EUR', value: '200' },
      { currency: 'USD', value: '100' },
    ]);
    expect(lines).toEqual(['100 USD', '200 EUR', '500 TL']);
    expect(formatMoneyList([])).toEqual([]);
  });
  it('formats a price per ton', () => {
    expect(formatPricePerTon('612', 'USD')).toBe('612,00 USD/t');
  });
});

describe('tons', () => {
  it('uses one decimal and a comma', () => {
    expect(formatTons('245.5')).toBe('245,5 t');
  });
  it('prefixes "≥" when the total is incomplete', () => {
    expect(formatTons('245.5', { incomplete: true })).toBe('≥ 245,5 t');
  });
  it('supports 3 decimals for quote lines', () => {
    expect(formatTons('24.5', { decimals: 3 })).toBe('24,500 t');
  });
  it('formats containers with ≈ or ≥', () => {
    expect(formatContainers('2.4')).toBe('≈ 2,4 konteyner');
    expect(formatContainers('2.4', true)).toBe('≥ 2,4 konteyner');
  });
});

describe('percent, dates, numbers', () => {
  it('shows ratios as %50 and null as a dash', () => {
    expect(formatPercent('0.5000')).toBe('%50');
    expect(formatPercent('0.125', 1)).toBe('%12,5');
    expect(formatPercent(null)).toBe('—');
  });
  it('formats dates and Istanbul timestamps', () => {
    expect(formatDate('2026-11-12')).toBe('12.11.2026');
    expect(formatDateTime('2026-11-12T11:32:00Z')).toBe('12.11.2026 14:32');
  });
  it('shifts dates by calendar days', () => {
    expect(shiftDate('2026-11-30', 1)).toBe('2026-12-01');
  });
  it('shows the revision only after R1', () => {
    expect(formatQuoteNo('Q-2026-00042', 1)).toBe('Q-2026-00042');
    expect(formatQuoteNo('Q-2026-00042', 2)).toBe('Q-2026-00042 / R2');
  });
  it('words days left', () => {
    expect(daysLeftText(2)).toBe('2 gün kaldı');
    expect(daysLeftText(-1)).toBe('süresi doldu');
  });
  it('matches Turkish text without accents or case', () => {
    expect(normalizeText('İSTANBUL Çelik')).toBe(normalizeText('istanbul celik'));
  });
});

describe('period ranges', () => {
  it('computes month, last month, week and quarter', () => {
    expect(periodRange('month', '2026-11-12')).toEqual({ from: '2026-11-01', to: '2026-11-30' });
    expect(periodRange('lastMonth', '2026-01-15')).toEqual({ from: '2025-12-01', to: '2025-12-31' });
    expect(periodRange('week', '2026-11-12')).toEqual({ from: '2026-11-09', to: '2026-11-15' });
    expect(periodRange('quarter', '2026-11-12')).toEqual({ from: '2026-10-01', to: '2026-12-31' });
  });
});

describe('B1 formatters', () => {
  it('formats the follow-up discipline percent that the API sends as percentage points', () => {
    expect(formatFollowUpPercent('21.9')).toBe('%21,9');
    expect(formatPercentPoints('17.5')).toBe('%17,5');
    expect(formatPercentPoints('100')).toBe('%100');
    expect(formatPercentPoints(null)).toBe('—');
  });
  it('puts thousands separators on counts', () => {
    expect(formatNumber(4299)).toBe('4.299');
  });
  it('formats a week range', () => {
    expect(formatDayRange('2026-11-10', '2026-11-16')).toBe('10–16 Kasım');
    expect(formatDayRange('2026-11-30', '2026-12-06')).toBe('30 Kasım – 6 Aralık');
  });
});
