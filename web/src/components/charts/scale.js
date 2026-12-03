// Drawing helpers of the in-house charts. Width and height arithmetic (value / max) is display scaling, not a business number.

/** Percentage width for a bar: value / max, 0 when either is missing. */
export function widthPct(value, max) {
  const v = Number(value);
  const m = Number(max);
  if (!m || Number.isNaN(v)) return 0;
  return (v / m) * 100;
}

/** Clamp a drawing percentage to 0..100. */
export const clampPct = (p) => Math.max(0, Math.min(100, Number.isFinite(p) ? p : 0));

/** Largest of several number-like strings (display scaling only). */
export const maxOf = (values) => values.reduce((m, v) => (Number(v) > m ? Number(v) : m), 0);
