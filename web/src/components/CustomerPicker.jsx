import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { apiWithHeaders } from '../lib/api.js';
import { useDebounced } from '../lib/hooks.js';
import { label, t } from '../i18n/tr.js';
import { countryName } from '../lib/format.js';
import { Sheet } from './Sheet.jsx';
import CustomerForm from './CustomerForm.jsx';
import { Button, Field, TextInput } from './ui.jsx';

/**
 * Customer search for the quote form: min 2 letters, debounce 300 ms, up to 20 results. "+ Yeni müşteri ekle" opens
 * the customer form in a Sheet with the typed name prefilled; the new customer is selected on success.
 * @param {{value: object|null, onPick: (customer: object|null) => void, readOnly?: boolean}} props
 */
export default function CustomerPicker({ value, onPick, readOnly }) {
  const [text, setText] = useState('');
  const [sheet, setSheet] = useState(false);
  const [sheetDirty, setSheetDirty] = useState(false);
  const term = useDebounced(text.trim(), 300);
  const enabled = term.length >= 2;
  const q = useQuery({
    queryKey: ['customers', 'search', term],
    queryFn: () => apiWithHeaders('/customers', { params: { q: term } }),
    enabled,
  });
  const results = q.data?.data || [];

  if (value) {
    return (
      <div className="row-btns" style={{ alignItems: 'center' }}>
        <div className="grow" style={{ flex: 1 }}>
          <div className="t"><strong>{value.name}</strong></div>
          <div className="small">{countryName(value.countryCode)}{value.segment ? ` · ${label('segment', value.segment)}` : ''}</div>
        </div>
        {!readOnly && (
          <Button small onClick={() => { onPick(null); setText(''); }}>
            {t.form.changeCustomer}
          </Button>
        )}
      </div>
    );
  }

  return (
    <div>
      <Field label={t.form.customerSearch} render={(p) => (
        <TextInput {...p} value={text} autoComplete="off" onChange={(e) => setText(e.target.value)} />
      )} />
      {enabled && q.isSuccess && (
        <ul className="rows" style={{ listStyle: 'none', padding: 0, margin: 0 }}>
          {results.map((c) => (
            <li key={c.id}>
              <button type="button" className="row" style={{ width: '100%', background: 'none', border: 0, textAlign: 'left', minHeight: 44 }} onClick={() => onPick(c)}>
                <div className="grow">
                  <div className="t">{c.name}</div>
                  <div className="m">{countryName(c.countryCode)}{c.segment ? ` · ${label('segment', c.segment)}` : ''}</div>
                </div>
              </button>
            </li>
          ))}
          {results.length === 0 && <li className="small">{t.form.noCustomerFound}</li>}
        </ul>
      )}
      {enabled && q.isSuccess && (
        <Button variant="ghost" onClick={() => setSheet(true)}>
          {t.form.addCustomer}
        </Button>
      )}
      {sheet && (
        <Sheet title={t.titles.newCustomer} onClose={() => setSheet(false)} dirty={sheetDirty}>
          <CustomerForm
            defaultName={text.trim()}
            onDirty={setSheetDirty}
            onCancel={() => setSheet(false)}
            onSaved={(c) => {
              setSheet(false);
              onPick(c);
            }}
          />
        </Sheet>
      )}
    </div>
  );
}
