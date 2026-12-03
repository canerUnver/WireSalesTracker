import { describe, expect, it } from 'vitest';
import { backdateDaysFrom, boundsFor, boundsHint } from './dateRules.js';
import { extractWarnings, mergeWarnings } from './warnings.js';

const today = '2026-11-14';

describe('dateRules', () => {
  it('D3: sentAt may be back-dated 7 days by default, never into the future', () => {
    const b = boundsFor('sentAt', { today });
    expect(b.min).toBe('2026-11-07');
    expect(b.max).toBe(today);
    expect(b.minReason).toMatch(/7 gün/);
  });

  it('D2: the inquiry date raises the lower bound and is named as the reason', () => {
    const b = boundsFor('sentAt', { today, inquiryReceivedAt: '2026-11-12' });
    expect(b.min).toBe('2026-11-12');
    expect(b.minReason).toBe('talep tarihinden önce olamaz');
    expect(boundsHint(b, today)).toBe('En erken 12.11.2026 (talep tarihi), en geç bugün.');
  });

  it('D5: a revision cannot be sent before the previous revision', () => {
    const b = boundsFor('sentAt', { today, inquiryReceivedAt: '2026-11-01', previousSentAt: '2026-11-10' });
    expect(b.min).toBe('2026-11-10');
    expect(b.minReason).toMatch(/önceki revizyon/);
  });

  it('uses the back-dating setting of the backend when it is exposed, within 1-21 days', () => {
    expect(backdateDaysFrom(undefined)).toBe(7);
    expect(backdateDaysFrom({ maxBackdateDays: 14 })).toBe(14);
    expect(backdateDaysFrom({ maxBackdateDays: 40 })).toBe(7);
    expect(boundsFor('sentAt', { today, backdateDays: 14 }).min).toBe('2026-10-31');
  });

  it('D1, D8, D10, D17 and the report range', () => {
    expect(boundsFor('inquiryReceivedAt', { today }).min).toBe('2026-10-31');
    expect(boundsFor('inquiryReceivedAt', { today, createdOn: '2026-11-10' }).min).toBe('2026-10-27');
    expect(boundsFor('nextFollowUpDate', { today, validUntil: '2026-11-22' })).toMatchObject({ min: today, max: '2026-11-22' });
    expect(boundsFor('nextFollowUpDate', { today }).max).toBeUndefined();
    expect(boundsFor('freightValidUntil', { today, sentAt: '2026-11-12' }).min).toBe('2026-11-12');
    expect(boundsFor('freightValidUntil', { today }).min).toBe(today);
    expect(boundsFor('piDate', { today, inquiryReceivedAt: '2026-10-20' })).toMatchObject({ min: '2026-10-20', max: today });
    expect(boundsFor('advanceReceivedAt', { today }).min).toBe('2025-11-14');
    expect(boundsFor('reportRange').maxYears).toBe(5);
    expect(boundsFor('unknownField')).toEqual({});
  });
});

describe('warnings', () => {
  it('takes every warning with a message, without knowing the codes', () => {
    const res = { warnings: [{ code: 'PAYMENT_BEFORE_PI', message: ' Avans/akreditif tarihi proforma tarihinden önce. ' }, { code: 'NEW_CODE', message: 'Yeni uyarı' }] };
    expect(extractWarnings(res)).toEqual([
      { code: 'PAYMENT_BEFORE_PI', message: 'Avans/akreditif tarihi proforma tarihinden önce.' },
      { code: 'NEW_CODE', message: 'Yeni uyarı' },
    ]);
  });

  it('ignores missing lists, empty texts and the warnings the detail renders itself', () => {
    expect(extractWarnings(null)).toEqual([]);
    expect(extractWarnings({})).toEqual([]);
    expect(extractWarnings({ warnings: [{ code: 'X', message: '' }, { code: 'TRADE_MEASURE', message: 'Önlem' }, { code: 'Y' }] })).toEqual([]);
  });

  it('does not repeat the same text', () => {
    expect(mergeWarnings([{ message: 'a' }], [{ message: 'a' }, { message: 'b' }]).map((w) => w.message)).toEqual(['a', 'b']);
  });
});
