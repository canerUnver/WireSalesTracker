import { describe, expect, it } from 'vitest';
import { addMonths, dayCount, isoToText, maskTyping, monthWeeks, parseDateText, weekdayIndex } from './dateText.js';

describe('parseDateText', () => {
  it.each([
    ['14112026', '2026-11-14'],
    ['14/11/2026', '2026-11-14'],
    ['14-11-2026', '2026-11-14'],
    ['14.11.2026', '2026-11-14'],
    ['14.11.26', '2026-11-14'],
    ['141126', '2026-11-14'],
    ['1.2.2026', '2026-02-01'],
  ])('reads %s', (text, iso) => {
    expect(parseDateText(text)).toEqual({ iso });
  });

  it('reports a day that does not exist, with the normalised text', () => {
    expect(parseDateText('31.02.2026')).toEqual({ error: 'impossible', text: '31.02.2026' });
    expect(parseDateText('29.02.2026')).toMatchObject({ error: 'impossible' });
    expect(parseDateText('29.02.2028')).toEqual({ iso: '2028-02-29' });
  });

  it('reports unreadable text and treats blank as empty', () => {
    expect(parseDateText('abc')).toEqual({ error: 'format' });
    expect(parseDateText('14.11')).toEqual({ error: 'format' });
    expect(parseDateText('  ')).toEqual({ empty: true });
  });
});

describe('maskTyping', () => {
  const typeAll = (s) => [...s].reduce((text, ch) => maskTyping(text + ch, text), '');

  it('adds the dots by itself while typing digits', () => {
    expect(typeAll('14112026')).toBe('14.11.2026');
    expect(maskTyping('1', '')).toBe('1');
    expect(maskTyping('14', '1')).toBe('14.');
    expect(maskTyping('14.1', '14.')).toBe('14.1');
    expect(maskTyping('14.11', '14.1')).toBe('14.11.');
  });

  it('formats a pasted value and normalises separators', () => {
    expect(maskTyping('14112026', '')).toBe('14.11.2026');
    expect(maskTyping('14/11/2026', '')).toBe('14.11.2026');
    expect(maskTyping('1.2.2026', '')).toBe('1.2.2026');
  });

  it('does not put a dot back while deleting', () => {
    expect(maskTyping('14', '14.')).toBe('14');
    expect(maskTyping('14.11', '14.11.')).toBe('14.11');
  });

  it('drops letters and extra digits', () => {
    expect(maskTyping('14a', '14')).toBe('14.');
    expect(maskTyping('14.11.20267', '14.11.2026')).toBe('14.11.2026');
  });
});

describe('calendar helpers', () => {
  it('starts weeks on Monday', () => {
    expect(weekdayIndex('2026-11-16')).toBe(0); // Monday
    expect(weekdayIndex('2026-11-14')).toBe(5); // Saturday
    const weeks = monthWeeks(2026, 11); // 1 November 2026 is a Sunday
    expect(weeks[0]).toEqual([null, null, null, null, null, null, '2026-11-01']);
    expect(weeks[1][0]).toBe('2026-11-02');
    expect(weeks.every((w) => w.length === 7)).toBe(true);
  });

  it('moves months and cuts the day', () => {
    expect(addMonths('2026-01-31', 1)).toBe('2026-02-28');
    expect(addMonths('2026-12-15', 1)).toBe('2027-01-15');
    expect(addMonths('2026-01-15', -1)).toBe('2025-12-15');
  });

  it('formats and counts', () => {
    expect(isoToText('2026-11-14')).toBe('14.11.2026');
    expect(isoToText('')).toBe('');
    expect(dayCount('2026-11-01', '2026-11-30')).toBe(30);
  });
});
