import { useIsPhone, useOpenParam } from '../lib/hooks.js';
import DataTable from './DataTable.jsx';
import { CustomerDrawer, QuoteDrawer } from './RecordDrawers.jsx';

/**
 * Record table of a report on the list pattern (web-redesign 3.1, V3): `DataTable` rows that open the side panel
 * (`?open=` in the URL, reload reopens it; Ctrl/middle click opens the full page). `kind` says what a row is:
 * 'quote' rows open the quote drawer, 'customer' rows the customer drawer. On a phone the rows are cards that link to the page.
 * `idOf(row)` is the record id (quoteId / customerId); `hrefOf` defaults to the record page.
 * @param {{kind: 'quote'|'customer', rows: object[], columns: object[], idOf: (r: object) => string, label: string, sortState?: object, phoneCard?: (r: object) => import('react').ReactNode, rowActions?: (r: object) => import('react').ReactNode}} props
 */
export default function ReportTable({ kind = 'quote', rows, columns, idOf, label, sortState, phoneCard, rowActions }) {
  const phone = useIsPhone();
  const { openId, open, close } = useOpenParam();
  const base = kind === 'customer' ? '/customers' : '/quotes';
  const Drawer = kind === 'customer' ? CustomerDrawer : QuoteDrawer;
  return (
    <div className={openId && !phone ? 'has-drawer' : undefined}>
      <DataTable
        label={label}
        columns={columns}
        rows={rows}
        rowKey={idOf}
        rowHref={(r) => `${base}/${idOf(r)}`}
        onRowOpen={(r) => open(idOf(r))}
        selectedId={openId}
        sortState={sortState}
        phoneCard={phoneCard}
        rowActions={rowActions}
      />
      {openId && !phone && <Drawer id={openId} ids={rows.map(idOf)} onOpen={open} onClose={() => close(openId)} />}
    </div>
  );
}
