import { useEffect, useId, useMemo, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { apiWithHeaders, get } from '../lib/api.js';
import { useAuth, isManager } from '../lib/auth.jsx';
import { useDebounced, useIsPhone } from '../lib/hooks.js';
import { readRecent } from '../lib/recent.js';
import { label, t } from '../i18n/tr.js';
import { countryName, formatMoney, formatQuoteNo } from '../lib/format.js';
import { Button, StatusDot } from './ui.jsx';
import { Icon } from './ListToolbar.jsx';

const SEARCH_ICON = 'M11 19a8 8 0 1 0 0-16 8 8 0 0 0 0 16zM21 21l-4.3-4.3';

/** Two parallel reads (customers, quotes), 5 rows each, after 250 ms and 2+ characters (web-redesign 2.4). */
function useSearchResults(term, manager) {
  const enabled = term.length >= 2;
  const customers = useQuery({
    queryKey: ['search', 'customers', term],
    enabled,
    staleTime: 30000,
    queryFn: () => apiWithHeaders('/customers', { params: { q: term, size: 5 } }),
  });
  const quotes = useQuery({
    queryKey: ['search', 'quotes', manager, term],
    enabled,
    staleTime: 30000,
    queryFn: () => get(manager ? '/quotes/team' : '/quotes/mine', { q: term, size: 5 }),
  });
  return { customers, quotes };
}

/**
 * Global search (Q71): a combobox in the top bar with Ctrl/Cmd+K and "/" shortcuts. Results come in two groups; arrows move,
 * Enter opens the record, Ctrl+Enter opens it in a new tab, Esc closes and gives the focus back. On a phone it is a full-screen
 * sheet opened by the "Ara" button.
 */
export default function GlobalSearch() {
  const phone = useIsPhone();
  const [sheet, setSheet] = useState(false);
  const inputRef = useRef(null);

  useEffect(() => {
    const onKey = (e) => {
      const k = e.key.toLowerCase();
      const typing = /^(input|textarea|select)$/i.test(e.target.tagName) || e.target.isContentEditable;
      if ((e.ctrlKey || e.metaKey) && k === 'k') {
        e.preventDefault();
        if (phone) setSheet(true);
        else inputRef.current?.focus();
      } else if (e.key === '/' && !typing && !e.ctrlKey && !e.metaKey) {
        e.preventDefault();
        if (phone) setSheet(true);
        else inputRef.current?.focus();
      }
    };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [phone]);

  if (phone) {
    return (
      <>
        <button type="button" className="search-open" onClick={() => setSheet(true)}>
          <Icon d={SEARCH_ICON} className="i" /> {t.search.open}
        </button>
        {sheet && (
          <div className="overlay open">
            <div className="sheet search-sheet" role="dialog" aria-modal="true" aria-label={t.search.placeholder}>
              <div className="sheet-h">
                <h2>{t.search.open}</h2>
                <button type="button" className="icon-btn" aria-label={t.drawer.close} onClick={() => setSheet(false)}>✕</button>
              </div>
              <div className="sheet-b"><SearchBox fullscreen onDone={() => setSheet(false)} /></div>
            </div>
          </div>
        )}
      </>
    );
  }
  return <SearchBox inputRef={inputRef} />;
}

function SearchBox({ inputRef: outerRef, fullscreen, onDone }) {
  const { user } = useAuth();
  const manager = isManager(user);
  const navigate = useNavigate();
  const listId = useId();
  const innerRef = useRef(null);
  const inputRef = outerRef || innerRef;
  const wrap = useRef(null);
  const returnTo = useRef(null);
  const [text, setText] = useState('');
  const [focused, setFocused] = useState(false);
  const [active, setActive] = useState(-1);
  const term = useDebounced(text.trim(), 250);
  const { customers, quotes } = useSearchResults(term, manager);
  const typed = text.trim();
  const open = fullscreen || focused;

  useEffect(() => {
    if (fullscreen) inputRef.current?.focus();
  }, [fullscreen]);
  useEffect(() => {
    const onDown = (e) => {
      if (wrap.current && !wrap.current.contains(e.target)) setFocused(false);
    };
    document.addEventListener('mousedown', onDown);
    return () => document.removeEventListener('mousedown', onDown);
  }, []);

  const custRows = customers.data?.data || [];
  const quoteRows = quotes.data?.items || [];
  const custTotal = customers.data?.total ?? 0;
  const quoteTotal = quotes.data?.totalItems ?? 0;
  const recent = useMemo(() => (open ? readRecent(user.id) : []), [open, user.id]);
  const searching = term.length >= 2 && typed.length >= 2;

  // Flat list of everything the arrow keys can reach.
  const flat = useMemo(() => {
    if (!open) return [];
    if (!searching) {
      return typed.length === 0 ? recent.map((r) => ({ key: `r-${r.type}-${r.id}`, to: r.type === 'quote' ? `/quotes/${r.id}` : `/customers/${r.id}`, recent: r })) : [];
    }
    const rows = [];
    custRows.forEach((c) => rows.push({ key: `c-${c.id}`, to: `/customers/${c.id}`, customer: c }));
    if (custTotal > 5) rows.push({ key: 'c-all', to: `/customers?q=${encodeURIComponent(term)}`, more: t.search.allCustomers(term, custTotal) });
    quoteRows.forEach((x) => rows.push({ key: `q-${x.id}`, to: `/quotes/${x.id}`, quote: x }));
    if (quoteTotal > 5) rows.push({ key: 'q-all', to: `/quotes?view=all&q=${encodeURIComponent(term)}`, more: t.search.allQuotes(term, quoteTotal) });
    return rows;
  }, [open, searching, typed.length, recent, custRows, quoteRows, custTotal, quoteTotal, term]);

  const finish = () => {
    setFocused(false);
    setText('');
    setActive(-1);
    onDone?.();
  };
  const go = (row, newTab) => {
    if (newTab) window.open(row.to, '_blank', 'noopener');
    else {
      navigate(row.to);
      finish();
    }
  };
  const onKeyDown = (e) => {
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      if (!flat.length) return;
      e.preventDefault();
      setActive((a) => (e.key === 'ArrowDown' ? (a + 1) % flat.length : (a - 1 + flat.length) % flat.length));
    } else if (e.key === 'Enter' && active >= 0 && flat[active]) {
      e.preventDefault();
      go(flat[active], e.ctrlKey || e.metaKey);
    } else if (e.key === 'Escape') {
      e.stopPropagation();
      setFocused(false);
      setActive(-1);
      if (!fullscreen) {
        inputRef.current?.blur();
        returnTo.current?.focus?.();
      } else onDone?.();
    } else if (e.key === 'Tab') {
      setFocused(false);
    }
  };

  let idx = -1;
  const next = () => {
    idx += 1;
    return idx;
  };
  const rowProps = (i) => ({ id: `${listId}-${i}`, role: 'option', 'aria-selected': active === i, className: `sr-row${active === i ? ' on' : ''}`, onMouseEnter: () => setActive(i), onClick: finish });

  const group = (title, q, rows, renderRow, moreRow) => (
    <div className="sr-group" role="group" aria-label={title}>
      <h3>{title}</h3>
      {q.isError && (
        <p className="sr-msg">
          {t.search.error} <Button variant="ghost" small onClick={() => q.refetch()}>{t.common.retry}</Button>
        </p>
      )}
      {q.isFetching && !rows.length && <p className="sr-msg">{t.search.loading}</p>}
      {rows.map((r) => renderRow(r))}
      {moreRow && moreRow()}
    </div>
  );

  const moreLink = (key, text) => {
    const i = next();
    const row = flat.find((f) => f.key === key);
    return row ? (
      <Link key={key} to={row.to} {...rowProps(i)}>{text}</Link>
    ) : null;
  };

  return (
    <div className={`gsearch${fullscreen ? ' full' : ''}`} ref={wrap}>
      <div className="gs-field">
        <Icon d={SEARCH_ICON} className="i sm lsearch-i" />
        <input
          ref={inputRef}
          className="in ctl"
          type="search"
          role="combobox"
          aria-expanded={open}
          aria-controls={listId}
          aria-autocomplete="list"
          aria-activedescendant={active >= 0 ? `${listId}-${active}` : undefined}
          aria-label={t.search.placeholder}
          placeholder={t.search.placeholder}
          value={text}
          autoComplete="off"
          onFocus={(e) => {
            if (!focused) returnTo.current = e.relatedTarget;
            setFocused(true);
          }}
          onChange={(e) => {
            setText(e.target.value);
            setActive(-1);
          }}
          onKeyDown={onKeyDown}
        />
        {!fullscreen && <span className="kbd" aria-hidden="true">{t.search.hint}</span>}
      </div>
      {open && (
        <div id={listId} role="listbox" aria-label={t.search.results} className="sr-pop">
          {typed.length === 0 && recent.length > 0 && (
            <div className="sr-group" role="group" aria-label={t.search.recent}>
              <h3>{t.search.recent}</h3>
              {recent.map((r) => {
                const i = next();
                return (
                  <Link key={`${r.type}-${r.id}`} to={r.type === 'quote' ? `/quotes/${r.id}` : `/customers/${r.id}`} {...rowProps(i)}>
                    <span className="sr-main">{r.label}</span>
                    {r.sub && <span className="m">{r.sub}</span>}
                  </Link>
                );
              })}
            </div>
          )}
          {typed.length === 1 && <p className="sr-msg">{t.search.min}</p>}
          {searching && (
            <>
              {group(
                t.search.customers,
                customers,
                custRows,
                (c) => {
                  const i = next();
                  return (
                    <Link key={c.id} to={`/customers/${c.id}`} {...rowProps(i)}>
                      <span className="sr-main">{c.name}</span>
                      <span className="m">{[countryName(c.countryCode), c.segment ? label('segment', c.segment) : '', manager ? c.ownerName : ''].filter(Boolean).join(' · ')}</span>
                    </Link>
                  );
                },
                custTotal > 5 ? () => moreLink('c-all', t.search.allCustomers(term, custTotal)) : null,
              )}
              {customers.isSuccess && !custRows.length && (
                <p className="sr-msg">{t.search.none(term)} <Link to={`/customers/new?name=${encodeURIComponent(term)}`} onClick={finish}>{t.search.addCustomer}</Link></p>
              )}
              {group(
                t.search.quotes,
                quotes,
                quoteRows,
                (x) => {
                  const i = next();
                  return (
                    <Link key={x.id} to={`/quotes/${x.id}`} {...rowProps(i)}>
                      <span className="sr-main">{formatQuoteNo(x.quoteNo, x.revisionNo)} · {x.customer.name}</span>
                      <StatusDot status={x.status} />
                      <span className="num">{formatMoney(x.quoteTotal, x.currency)}</span>
                    </Link>
                  );
                },
                quoteTotal > 5 ? () => moreLink('q-all', t.search.allQuotes(term, quoteTotal)) : null,
              )}
              {quotes.isSuccess && !quoteRows.length && <p className="sr-msg">{t.search.none(term)}</p>}
            </>
          )}
        </div>
      )}
    </div>
  );
}
