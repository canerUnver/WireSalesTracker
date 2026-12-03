// "Son açılanlar": the last 5 records opened (record page or side panel), kept per user in localStorage.
const key = (userId) => `app.recent.${userId}`;

/** @returns {{type: 'customer'|'quote', id: string, label: string, sub?: string}[]} */
export function readRecent(userId) {
  try {
    const v = JSON.parse(localStorage.getItem(key(userId)) || '[]');
    return Array.isArray(v) ? v : [];
  } catch {
    return [];
  }
}

/** Puts a record first; the same record is never listed twice. Cheap enough to call on every render of a record. */
export function rememberRecent(userId, item) {
  if (!userId || !item?.id) return;
  const list = readRecent(userId);
  if (list[0]?.id === item.id && list[0]?.type === item.type) return;
  const next = [item, ...list.filter((x) => !(x.id === item.id && x.type === item.type))].slice(0, 5);
  try {
    localStorage.setItem(key(userId), JSON.stringify(next));
  } catch {
    /* storage full or blocked: the list is a convenience only */
  }
}
