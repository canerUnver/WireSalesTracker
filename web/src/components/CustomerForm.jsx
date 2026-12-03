import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { patch, post } from '../lib/api.js';
import { describeError, parseFieldKey } from '../lib/errors.js';
import { COUNTRY_OPTIONS } from '../i18n/countries.js';
import { enums, t } from '../i18n/tr.js';
import { Banner, Button, ErrorBanner, Field, Select, TextInput } from './ui.jsx';

const opts = (group) => Object.entries(enums[group]).map(([value, label]) => ({ value, label }));

/**
 * S10 form: create or edit a customer. Used as a page and inside a Sheet (from the quote form).
 * Edit sends only changed fields plus `version`. On create, an optional first contact is created as primary contact.
 * @param {{initial?: object, defaultName?: string, onSaved: (customer: object) => void, onCancel: () => void, onDirty?: (d: boolean) => void}} props
 */
export default function CustomerForm({ initial, defaultName = '', onSaved, onCancel, onDirty }) {
  const qc = useQueryClient();
  const editing = !!initial;
  const start = {
    name: initial?.name ?? defaultName,
    countryCode: initial?.countryCode ?? '',
    segment: initial?.segment ?? '',
    groupName: initial?.groupName ?? '',
    source: '',
    sourceDetail: initial?.sourceDetail ?? '',
    cName: '',
    cEmail: '',
    cPhone: '',
  };
  const [f, setF] = useState(start);
  const [errors, setErrors] = useState({});
  const set = (k, v) => {
    setF((s) => ({ ...s, [k]: v }));
    onDirty?.(true);
  };

  const mutation = useMutation({
    mutationFn: async () => {
      if (editing) {
        const body = { version: initial.version };
        if (f.name !== initial.name) body.name = f.name.trim();
        if (f.countryCode !== initial.countryCode) body.countryCode = f.countryCode;
        if (f.segment && f.segment !== (initial.segment ?? '')) body.segment = f.segment;
        if (f.groupName !== (initial.groupName ?? '')) body.groupName = f.groupName;
        return patch(`/customers/${initial.id}`, body);
      }
      const body = { name: f.name.trim(), countryCode: f.countryCode };
      if (f.segment) body.segment = f.segment;
      if (f.groupName.trim()) body.groupName = f.groupName.trim();
      if (f.source) body.source = f.source;
      if (f.sourceDetail.trim()) body.sourceDetail = f.sourceDetail.trim();
      const customer = await post('/customers', body);
      if (f.cName.trim()) {
        // The new contacts table is the only place the web app writes contact data (decision Q23).
        await post(`/customers/${customer.id}/contacts`, {
          name: f.cName.trim(),
          email: f.cEmail.trim() || undefined,
          phone: f.cPhone.trim() || undefined,
          primary: true,
        });
      }
      return customer;
    },
    onSuccess: (customer) => {
      qc.invalidateQueries({ queryKey: ['customers'] });
      qc.invalidateQueries({ queryKey: ['customer', customer.id] });
      onSaved(customer);
    },
    onError: (err) => {
      const d = describeError(err);
      setErrors(Object.fromEntries(Object.keys(d.fields).map((k) => [parseFieldKey(k).field, d.fields[k]])));
    },
  });

  const submit = (e) => {
    e.preventDefault();
    const errs = {};
    if (!f.name.trim()) errs.name = t.customers.nameRequired;
    if (!f.countryCode) errs.countryCode = t.customers.countryRequired;
    setErrors(errs);
    if (Object.keys(errs).length) return;
    mutation.mutate();
  };

  const err = mutation.error ? describeError(mutation.error) : null;
  const countryOptions = COUNTRY_OPTIONS.map((c) => ({ value: c.code, label: c.name }));

  return (
    <form onSubmit={submit} noValidate id="customer-form">
      {mutation.error && err.action !== 'existingCustomer' && <ErrorBanner error={mutation.error} />}
      {err?.action === 'existingCustomer' && (
        <Banner
          tone="error"
          action={
            <Link className="btn sm secondary" to={`/customers/${mutation.error.details.existingCustomerId}`} onClick={onCancel}>
              {t.customers.openExisting}
            </Link>
          }
        >
          {err.message}
        </Banner>
      )}
      <Field label={t.customers.formName} error={errors.name} render={(p) => (
        <TextInput {...p} maxLength={200} value={f.name} onChange={(e) => set('name', e.target.value)} error={errors.name} autoFocus />
      )} />
      <Field label={t.customers.formCountry} error={errors.countryCode} render={(p) => (
        <Select {...p} options={countryOptions} value={f.countryCode} onChange={(v) => set('countryCode', v)} placeholder={t.customers.chooseCountry} error={errors.countryCode} />
      )} />
      <Field label={t.customers.formSegment} hint={editing && initial.segment ? t.customers.segmentHint : undefined} render={(p) => (
        <Select {...p} options={opts('segment')} value={f.segment} onChange={(v) => set('segment', v)} placeholder={editing && initial.segment ? undefined : t.customers.none} />
      )} />
      <Field label={t.customers.formGroup} render={(p) => (
        <TextInput {...p} maxLength={120} value={f.groupName} onChange={(e) => set('groupName', e.target.value)} />
      )} />
      {!editing && (
        <>
          <Field label={t.customers.formSource} render={(p) => (
            <Select {...p} options={opts('source')} value={f.source} onChange={(v) => set('source', v)} placeholder={t.customers.none} />
          )} />
          {f.source && (
            <Field label={t.customers.formSourceDetail} render={(p) => (
              <TextInput {...p} maxLength={100} value={f.sourceDetail} onChange={(e) => set('sourceDetail', e.target.value)} />
            )} />
          )}
          <h3 className="mt">{t.customers.firstContact}</h3>
          <Field label={t.customers.contactName} render={(p) => (
            <TextInput {...p} maxLength={120} value={f.cName} onChange={(e) => set('cName', e.target.value)} />
          )} />
          <div className="grid2">
            <Field label={t.customers.contactEmail} render={(p) => (
              <TextInput {...p} type="email" maxLength={200} value={f.cEmail} onChange={(e) => set('cEmail', e.target.value)} />
            )} />
            <Field label={t.customers.contactPhone} render={(p) => (
              <TextInput {...p} type="tel" maxLength={40} value={f.cPhone} onChange={(e) => set('cPhone', e.target.value)} />
            )} />
          </div>
        </>
      )}
      <div className="row-btns mt">
        <Button type="submit" variant="primary" busy={mutation.isPending}>
          {t.common.save}
        </Button>
        <Button variant="ghost" onClick={onCancel}>
          {t.common.cancel}
        </Button>
      </div>
    </form>
  );
}
