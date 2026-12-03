import { useState } from 'react';
import { t } from '../i18n/tr.js';
import { useIsPhone } from '../lib/hooks.js';
import { Button } from './ui.jsx';
import { Popover } from './Popover.jsx';
import { Sheet } from './Sheet.jsx';

const SEARCH_ICON = 'M11 19a8 8 0 1 0 0-16 8 8 0 0 0 0 16zM21 21l-4.3-4.3';
const FILTER_ICON = 'M3 5h18M6 12h12M10 19h4';
export const Icon = ({ d, className = 'i sm' }) => (
  <svg className={className} viewBox="0 0 24 24" aria-hidden="true">
    <path d={d} />
  </svg>
);

/**
 * View tabs (desktop) or a "Görünüm: X" selector with a bottom sheet (phone), see docs/features/web-redesign.md 3.1-3.3.
 * views: [{ value, label, count? }]. `hidden`: { label, onRemove } shows the chip "Bugün'den: …" instead of an active tab.
 * Assumption: the tabs are buttons with role="tab" (not links); the view is in the URL either way.
 */
export function ViewTabs({ views, view, onView, hidden, ariaLabel = t.listx.viewsLabel }) {
  const phone = useIsPhone();
  const [sheet, setSheet] = useState(false);
  const active = views.find((v) => v.value === view);
  if (phone) {
    return (
      <>
        <Button block onClick={() => setSheet(true)} aria-haspopup="dialog">
          {t.listx.viewButton(hidden ? hidden.label : active?.label || '')} <span aria-hidden="true">▾</span>
        </Button>
        {sheet && (
          <Sheet title={t.listx.view} onClose={() => setSheet(false)}>
            <div role="radiogroup" aria-label={t.listx.view}>
              {views.map((v) => (
                <label key={v.value} className="view-radio">
                  <input
                    type="radio"
                    name="view"
                    checked={!hidden && v.value === view}
                    onChange={() => {
                      onView(v.value);
                      setSheet(false);
                    }}
                  />
                  <span>{v.label}</span>
                  {v.count != null && <span className="pill">{v.count}</span>}
                </label>
              ))}
            </div>
          </Sheet>
        )}
      </>
    );
  }
  return (
    <div className="vtabs" role="tablist" aria-label={ariaLabel}>
      {views.map((v) => (
        <button key={v.value} type="button" role="tab" aria-selected={!hidden && v.value === view} className="vtab" onClick={() => onView(v.value)}>
          {v.label}
          {v.count != null && <span className="pill">{v.count}</span>}
        </button>
      ))}
      {hidden && (
        <button type="button" className="fchip" aria-label={t.listx.removeFromToday} onClick={hidden.onRemove}>
          {t.listx.fromToday(hidden.label)} <span aria-hidden="true">✕</span>
        </button>
      )}
    </div>
  );
}

/**
 * One list toolbar: view tabs, search, Filtre popover/sheet, active-filter chips and the range line.
 * Props: views/view/onView/hiddenView, search {value,onChange,placeholder,label}, filter {count,fields,phoneExtra,chips,onClear,total},
 * range (text). Title and count are rendered by the page header.
 */
export default function ListToolbar({ views, view, onView, hiddenView, search, filter, range }) {
  const phone = useIsPhone();
  const [sheet, setSheet] = useState(false);
  const count = filter?.count || 0;
  const chips = filter?.chips || [];
  const filterBtn = (p = {}) => (
    <Button variant="secondary" aria-haspopup="dialog" {...p}>
      <Icon d={FILTER_ICON} /> {t.listx.filterN(count)}
    </Button>
  );
  return (
    <div className="ltool">
      <div className="ltool-row">
        {views && <ViewTabs views={views} view={view} onView={onView} hidden={hiddenView} />}
        <div className="ltool-right">
          {search && (
            <div className="lsearch">
              <Icon d={SEARCH_ICON} className="i sm lsearch-i" />
              <input
                className="in ctl"
                type="search"
                aria-label={search.label || search.placeholder}
                placeholder={search.placeholder}
                value={search.value}
                onChange={(e) => search.onChange(e.target.value)}
              />
            </div>
          )}
          {filter && !phone && (
            <Popover
              label={t.listx.filters}
              width={320}
              align="right"
              trigger={({ ref, onClick, open, id }) => filterBtn({ ref, onClick, 'aria-expanded': open, 'aria-controls': open ? id : undefined })}
            >
              {({ close }) => (
                <div className="filter-pop">
                  <div className="filter-pop-h">
                    <h2>{t.listx.filters}</h2>
                    <button type="button" className="btn ghost sm" onClick={() => close()}>{t.listx.closeFilters}</button>
                  </div>
                  {filter.fields}
                  {count > 0 && filter.onClear && (
                    <button type="button" className="btn ghost sm" onClick={filter.onClear}>{t.lists.clearAll}</button>
                  )}
                </div>
              )}
            </Popover>
          )}
          {filter && phone && filterBtn({ onClick: () => setSheet(true) })}
        </div>
      </div>
      {(chips.length > 0 || range) && (
        <div className="ltool-chips">
          <div className="fchips" role="group" aria-label={t.lists.activeFilters}>
            {chips.map((c) => (
              <button key={c.key} type="button" className="fchip" aria-label={t.lists.removeFilter(c.text)} onClick={c.onRemove}>
                {c.text} <span aria-hidden="true">✕</span>
              </button>
            ))}
            {chips.length > 0 && filter?.onClear && (
              <button type="button" className="btn ghost sm" onClick={filter.onClear}>{t.lists.clearAll}</button>
            )}
          </div>
          {range && <p className="range-line small" data-testid="range-top">{range}</p>}
        </div>
      )}
      {sheet && filter && (
        <Sheet
          title={t.listx.filters}
          onClose={() => setSheet(false)}
          footer={<Button variant="primary" onClick={() => setSheet(false)}>{t.lists.showResults(filter.total)}</Button>}
        >
          {filter.phoneExtra}
          {filter.fields}
        </Sheet>
      )}
    </div>
  );
}
