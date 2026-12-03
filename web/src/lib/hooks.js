import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { useSearchParams } from 'react-router-dom';
import { get } from './api.js';

export function useDebounced(value, ms = 300) {
  const [v, setV] = useState(value);
  useEffect(() => {
    const id = setTimeout(() => setV(value), ms);
    return () => clearTimeout(id);
  }, [value, ms]);
  return v;
}

/** Users for pickers and owner names. Inactive users stay in so old quotes still show their owner. */
export function useRepOptions(enabled = true) {
  return useQuery({
    queryKey: ['users-options'],
    queryFn: () => get('/users/options', { includeInactive: true }),
    enabled,
    staleTime: 10 * 60 * 1000,
  });
}

/** Quote form defaults (validity days, follow-up business days, default places per Incoterm). */
export function useQuoteDefaults() {
  return useQuery({ queryKey: ['quote-defaults'], queryFn: () => get('/quotes/defaults'), staleTime: 10 * 60 * 1000 });
}

/**
 * Filters kept in the URL query (back button and shared links restore them).
 * Returns [values, setValue(key, v), setMany(obj), clear()].
 */
export function useUrlFilters(defaults = {}) {
  const [params, setParams] = useSearchParams();
  const values = useMemo(() => {
    const o = { ...defaults };
    params.forEach((v, k) => {
      o[k] = v;
    });
    return o;
  }, [params]);
  const setMany = useCallback(
    (obj) => {
      setParams(
        (prev) => {
          const next = new URLSearchParams(prev);
          // Any change except the page itself returns to page 1 (spec 3 and 8).
          if (!('page' in obj)) next.delete('page');
          for (const [k, v] of Object.entries(obj)) {
            if (v === '' || v === null || v === undefined || v === defaults[k]) next.delete(k);
            else next.set(k, v);
          }
          return next;
        },
        { replace: true },
      );
    },
    [setParams],
  );
  const setValue = useCallback((k, v) => setMany({ [k]: v }), [setMany]);
  const clear = useCallback(() => setParams({}, { replace: true }), [setParams]);
  return [values, setValue, setMany, clear];
}

/**
 * Paging kept in the URL: `page` is 1-based (people read it), `size` only when it is not the default. The API gets
 * `page - 1`. The setMany of useUrlFilters resets the page whenever another key changes.
 */
export function usePaging(filters, setMany, defaultSize = 50) {
  const page = Math.max(1, parseInt(filters.page, 10) || 1);
  const sz = parseInt(filters.size, 10);
  const size = sz >= 1 && sz <= 100 ? sz : defaultSize;
  return {
    page,
    size,
    apiPage: page - 1,
    setPage: (p) => setMany({ page: p > 1 ? String(p) : '' }),
    setSize: (n) => setMany({ size: n === defaultSize ? '' : String(n) }),
  };
}

/** Ask the browser before leaving the page with unsaved input. */
export function useBeforeUnload(active) {
  useEffect(() => {
    if (!active) return undefined;
    const h = (e) => {
      e.preventDefault();
      e.returnValue = '';
    };
    window.addEventListener('beforeunload', h);
    return () => window.removeEventListener('beforeunload', h);
  }, [active]);
}

const KEY = (route) => `app.form.${route}`;
export const loadDraft = (route) => {
  try {
    return JSON.parse(sessionStorage.getItem(KEY(route)) || 'null');
  } catch {
    return null;
  }
};
export const clearDraft = (route) => sessionStorage.removeItem(KEY(route));

/**
 * Keeps a form in sessionStorage per route until it is saved, so a session expiry or reload never loses
 * typed data (spec 2.5 and S5). Writes are debounced a little to stay cheap while typing.
 */
export function useDraftPersistence(route, value, enabled = true) {
  const latest = useRef(value);
  latest.current = value;
  useEffect(() => {
    if (!enabled) return undefined;
    const id = setTimeout(() => sessionStorage.setItem(KEY(route), JSON.stringify(latest.current)), 200);
    return () => clearTimeout(id);
  }, [route, value, enabled]);
}

/** Live `matchMedia` result; false where matchMedia does not exist (tests), so the desktop layout renders. */
export function useMediaQuery(query) {
  const read = () => (typeof window !== 'undefined' && window.matchMedia ? window.matchMedia(query).matches : false);
  const [matches, setMatches] = useState(read);
  useEffect(() => {
    if (typeof window === 'undefined' || !window.matchMedia) return undefined;
    const mq = window.matchMedia(query);
    const h = () => setMatches(mq.matches);
    mq.addEventListener?.('change', h);
    h();
    return () => mq.removeEventListener?.('change', h);
  }, [query]);
  return matches;
}
/** Phone layout (< 768 px): cards instead of tables, no drawer. */
export const useIsPhone = () => useMediaQuery('(max-width: 767px)');

/**
 * The side panel's record id lives in `?open=` (replace, so it does not fill the history). Other URL keys,
 * including the page, are kept. Closing returns focus to the row's link.
 */
export function useOpenParam() {
  const [params, setParams] = useSearchParams();
  const openId = params.get('open') || '';
  const open = useCallback(
    (id) =>
      setParams(
        (prev) => {
          const next = new URLSearchParams(prev);
          if (id) next.set('open', id);
          else next.delete('open');
          return next;
        },
        { replace: true },
      ),
    [setParams],
  );
  const close = useCallback(
    (id) => {
      open('');
      if (id) setTimeout(() => document.querySelector(`[data-row-link="${id}"]`)?.focus(), 0);
    },
    [open],
  );
  return { openId, open, close };
}
