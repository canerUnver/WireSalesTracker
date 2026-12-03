import { useEffect } from 'react';
import { t } from '../i18n/tr.js';
import { formatNumber } from '../lib/format.js';

/** "1–50 / 3.719 kayıt"; "12 kayıt" when everything fits on one page. */
export function rangeText(page, size, total) {
  if (total <= size) return t.paging.only(total);
  const from = (page - 1) * size + 1;
  return t.paging.range(from, Math.min(total, page * size), total);
}

/** Range line above the list. */
export function RangeLine({ page, size, total }) {
  if (!total) return null;
  return <p className="range-line small">{rangeText(page, size, total)}</p>;
}

/** Up to 7 page buttons with gaps: 1 … 4 5 6 … 75 (spec 8). */
export function pageList(current, last) {
  if (last <= 7) return Array.from({ length: last }, (_, i) => i + 1);
  if (current <= 4) return [1, 2, 3, 4, 5, '…a', last];
  if (current >= last - 3) return [1, '…a', last - 4, last - 3, last - 2, last - 1, last];
  return [1, '…a', current - 1, current, current + 1, '…b', last];
}

/**
 * Numbered pages for a server-paged list (decision Q63). `page` is 1-based. `onPage(n)` / `onSize(n)` update the URL.
 * `listId` is the id of the list wrapper (tabIndex -1): after a page change the list is scrolled into view and gets
 * focus so a screen reader starts at the new rows. A page beyond the last one (old link) jumps to the last page.
 * Previous/next are hidden, not greyed, on the first/last page. Phone: "‹ Önceki · Sayfa 3 / 75 · Sonraki ›".
 *
 * @param {{page:number,size:number,total:number,onPage:(n:number)=>void,onSize?:(n:number)=>void,sizes?:number[],label:string,listId?:string}} props
 */
export default function Pagination({ page, size, total, onPage, onSize, sizes = [25, 50, 100], label, listId }) {
  const last = Math.max(1, Math.ceil(total / size));
  useEffect(() => {
    if (total > 0 && page > last) onPage(last);
  }, [total, page, last]);
  if (!total) return null;
  const cur = Math.min(page, last);

  const go = (n) => {
    onPage(n);
    const el = listId ? document.getElementById(listId) : null;
    if (el) {
      el.scrollIntoView?.({ block: 'start' });
      el.focus?.({ preventScroll: true });
    }
  };
  const showSizes = onSize && sizes && total > Math.min(...sizes);

  return (
    <div className="pager-wrap">
      <p className="range-line small" data-testid="range-bottom">{rangeText(cur, size, total)}</p>
      {last > 1 && (
        <nav className="pager" aria-label={t.paging.nav(label)}>
          {cur > 1 && (
            <button type="button" className="pg-btn pg-prev" onClick={() => go(cur - 1)}>{t.paging.prev}</button>
          )}
          <span className="pg-phone" aria-hidden="true">{t.paging.pageOf(cur, last)}</span>
          <ul className="pg-nums">
            {pageList(cur, last).map((p) => (
              <li key={p}>
                {typeof p === 'string' ? (
                  <span className="pg-gap" aria-hidden="true">…</span>
                ) : (
                  <button
                    type="button"
                    className={p === cur ? 'pg-btn pg-num on' : 'pg-btn pg-num'}
                    aria-current={p === cur ? 'page' : undefined}
                    aria-label={t.paging.goTo(p)}
                    onClick={() => p !== cur && go(p)}
                  >
                    {formatNumber(p)}
                  </button>
                )}
              </li>
            ))}
          </ul>
          {cur < last && (
            <button type="button" className="pg-btn pg-next" onClick={() => go(cur + 1)}>{t.paging.next}</button>
          )}
        </nav>
      )}
      {showSizes && (
        <label className="pg-size">
          {t.paging.perPage}
          <select className="in" value={size} onChange={(e) => onSize(Number(e.target.value))}>
            {sizes.map((s) => (
              <option key={s} value={s}>{s}</option>
            ))}
          </select>
        </label>
      )}
    </div>
  );
}
