import { useState } from 'react';
import { t } from '../i18n/tr.js';
import { Button } from './ui.jsx';
import { Sheet } from './Sheet.jsx';

/**
 * Wrapper of a paged list. `id` is the focus target of Pagination; `busy` shows the thin loading bar while the next
 * page loads and the old rows stay on screen (no blank flash, spec 3).
 */
export function ListBox({ id, label, busy, children }) {
  return (
    <div id={id} tabIndex={-1} aria-label={label} aria-busy={busy ? 'true' : undefined} className={busy ? 'list-box busy' : 'list-box'}>
      {children}
    </div>
  );
}

/** Removable chips for the active filters: [{ key, text, onRemove }]. */
export function FilterChips({ chips }) {
  if (!chips.length) return null;
  return (
    <div className="fchips" role="group" aria-label={t.lists.activeFilters}>
      {chips.map((c) => (
        <button key={c.key} type="button" className="fchip" aria-label={t.lists.removeFilter(c.text)} onClick={c.onRemove}>
          {c.text} <span aria-hidden="true">×</span>
        </button>
      ))}
    </div>
  );
}

/**
 * Filter area of a list or report. Desktop (>= 768 px): the fields in a grid. Phone: one button "Filtrele (n)" that opens
 * a sheet with the same fields and "Sonuçları göster (N)", plus the active filters as removable chips (F11, F15 B6).
 * `count` = number of active filters, `total` = result count for the sheet button (optional).
 */
export function FilterPanel({ children, count, chips = [], onClear, total, title = t.lists.sheetTitle }) {
  const [open, setOpen] = useState(false);
  return (
    <div>
      <div className="desk-only-block">{children}</div>
      <Button className="mobile-only" onClick={() => setOpen(true)}>{t.lists.filterBtn(count)}</Button>
      <FilterChips chips={chips} />
      {count > 0 && onClear && (
        <p className="mb0">
          <button type="button" className="link-btn" onClick={onClear}>{t.lists.clearAll}</button>
        </p>
      )}
      {open && (
        <Sheet title={title} onClose={() => setOpen(false)} footer={<Button variant="primary" onClick={() => setOpen(false)}>{t.lists.showResults(total)}</Button>}>
          {children}
        </Sheet>
      )}
    </div>
  );
}

/** Chips for the keys that are set: defs = [{ key, label, text?(value) }]. */
export function chipsFor(defs, filters, setMany) {
  return defs
    .filter((d) => filters[d.key])
    .map((d) => ({ key: d.key, text: `${d.label}: ${d.text ? d.text(filters[d.key]) : filters[d.key]}`, onRemove: () => setMany({ [d.key]: '' }) }));
}
