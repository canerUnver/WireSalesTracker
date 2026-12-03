// Soft warnings of a save (docs/features/date-rules.md): `response.warnings` is a list of { code, message } with a
// Turkish message. They never block; the UI shows them in an amber note after the save. The UI does not know the
// codes: every entry with a message is shown. Warnings the quote detail renders in its own words are skipped.
const RENDERED_BY_DETAIL = ['TRADE_MEASURE', 'MELT_COUNTRY_MISSING'];

/** @returns {{code?: string, message: string}[]} */
export function extractWarnings(response) {
  const list = Array.isArray(response?.warnings) ? response.warnings : [];
  return list
    .filter((w) => w && typeof w.message === 'string' && w.message.trim() && !RENDERED_BY_DETAIL.includes(w.code))
    .map((w) => ({ code: w.code, message: w.message.trim() }));
}

/** Merge lists without repeating the same text. */
export function mergeWarnings(...lists) {
  const seen = new Set();
  const out = [];
  for (const w of lists.flat()) {
    if (!w || seen.has(w.message)) continue;
    seen.add(w.message);
    out.push(w);
  }
  return out;
}
