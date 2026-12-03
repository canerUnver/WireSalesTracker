import { Link, useLocation, useNavigate } from 'react-router-dom';
import { t } from '../i18n/tr.js';
import { useIsPhone } from '../lib/hooks.js';

/** Eight skeleton rows of the first load (web-redesign 3.1). */
export function TableSkeleton({ rows = 8 }) {
  return (
    <div aria-busy="true" aria-label={t.common.loading}>
      {Array.from({ length: rows }, (_, i) => (
        <div key={i} className="skel row-skel" />
      ))}
    </div>
  );
}

const interactive = (el) => !!el.closest('a,button,input,select,textarea,[role="menu"],[role="dialog"]');

/**
 * Dense table of the list pattern (docs/features/web-redesign.md 3.1) with phone cards (3.2).
 * columns: [{ key, header, render(row), align: 'right', priority: 1|2|3, sortKey, width, title(row), className }]
 * The first column holds a real link (`rowHref`) so Ctrl/middle click opens the full page in a new tab; a plain click calls
 * `onRowOpen(row)` (the side panel). On a phone the rows are cards: `phoneCard(row)` returns the body of the card, which
 * links to the full page (or calls `onRowOpen` when `phoneOpen`).
 * `rowActions(row)` renders in the last column, visible on hover / focus-within (CSS). `sortState` (useSort) makes headers with a `sortKey` sortable.
 */
export default function DataTable({
  id,
  label,
  columns,
  rows,
  rowKey = (r) => r.id,
  rowHref,
  onRowOpen,
  selectedId,
  rowActions,
  sortState,
  phoneCard,
  phoneOpen,
  className = '',
}) {
  const phone = useIsPhone();
  const navigate = useNavigate();
  const loc = useLocation();
  const from = { from: loc.pathname + loc.search };
  const open = (row) => (onRowOpen ? onRowOpen(row) : rowHref && navigate(rowHref(row)));

  if (phone && phoneCard) {
    return (
      <ul className="pcards" aria-label={label}>
        {rows.map((r) => {
          const key = rowKey(r);
          return (
            <li key={key}>
              {phoneOpen || !rowHref ? (
                <button type="button" className="pcard" data-row-link={key} onClick={() => open(r)}>
                  {phoneCard(r)}
                </button>
              ) : (
                <Link className="pcard" to={rowHref(r)} state={from} data-row-link={key}>
                  {phoneCard(r)}
                </Link>
              )}
            </li>
          );
        })}
      </ul>
    );
  }

  return (
    <table id={id} className={`dt ${className}`} aria-label={label}>
      <thead>
        <tr>
          {columns.map((c) => {
            const sortable = c.sortKey && sortState;
            const active = sortable && sortState.sort === c.sortKey;
            return (
              <th
                key={c.key}
                scope="col"
                className={`p${c.priority || 1} ${c.align === 'right' ? 'rt' : ''}`}
                style={c.width ? { width: c.width } : undefined}
                aria-sort={sortable ? (active ? (sortState.dir === 'asc' ? 'ascending' : 'descending') : 'none') : undefined}
              >
                {sortable ? (
                  <button type="button" className="th-sort" aria-pressed={active} onClick={() => sortState.toggle(c.sortKey)}>
                    {c.header}
                    <span aria-hidden="true">{active ? (sortState.dir === 'asc' ? '▲' : '▼') : ''}</span>
                  </button>
                ) : (
                  c.header
                )}
              </th>
            );
          })}
          {rowActions && (
            <th scope="col" className="p1 act-col">
              <span className="sr-only">{t.listx.colActions}</span>
            </th>
          )}
        </tr>
      </thead>
      <tbody>
        {rows.map((r) => {
          const key = rowKey(r);
          const selected = selectedId != null && selectedId === key;
          return (
            <tr
              key={key}
              className={selected ? 'sel' : undefined}
              aria-selected={selected || undefined}
              onClick={(e) => {
                if (!interactive(e.target)) open(r);
              }}
            >
              {columns.map((c, i) => {
                const content = c.render(r);
                const title = c.title ? c.title(r) : typeof content === 'string' ? content : undefined;
                return (
                  <td key={c.key} className={`p${c.priority || 1} ${c.align === 'right' ? 'rt' : ''} ${c.className || ''}`} title={title}>
                    {i === 0 && rowHref ? (
                      <Link
                        to={rowHref(r)}
                        state={from}
                        className="row-link"
                        data-row-link={key}
                        onClick={(e) => {
                          if (e.metaKey || e.ctrlKey || e.shiftKey || e.button !== 0) return;
                          if (onRowOpen) {
                            e.preventDefault();
                            onRowOpen(r);
                          }
                        }}
                      >
                        {content}
                      </Link>
                    ) : (
                      content
                    )}
                  </td>
                );
              })}
              {rowActions && (
                <td className="p1 act-col">
                  <div className="row-act">{rowActions(r)}</div>
                </td>
              )}
            </tr>
          );
        })}
      </tbody>
    </table>
  );
}
