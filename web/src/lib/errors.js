// Error code -> plain Turkish message (spec 2.6). The app switches on `code`, never on `message`.
import { t } from '../i18n/tr.js';

export class ApiError extends Error {
  /**
   * @param {number} status HTTP status, 0 for a network failure
   * @param {string} code backend problem code, or NETWORK
   * @param {object} [details] backend `details`
   * @param {string} [message] backend message (Turkish since the backend returns Turkish texts)
   */
  constructor(status, code, details = {}, message = '') {
    super(message || code);
    this.status = status;
    this.code = code;
    this.details = details || {};
  }
}

export const isNetworkError = (e) => e instanceof ApiError && (e.code === 'NETWORK' || e.status >= 500 || e.status === 429);

/** Codes that end the session. */
export const SESSION_CODES = ['SESSION_EXPIRED', 'SESSION_REVOKED', 'ACCOUNT_DISABLED'];

/**
 * Describe an error for the UI.
 * @returns {{message: string, fields: Record<string,string>, action: null|'existingCustomer'|'refresh'|'approval', code: string, network: boolean}}
 */
export function describeError(err) {
  if (!(err instanceof ApiError)) {
    return { message: t.errors.fallback, fields: {}, action: null, code: 'UNKNOWN', network: false };
  }
  const { code, details } = err;
  const out = { message: t.errors.fallback, fields: {}, action: null, code, network: false };
  if (code === 'NETWORK') {
    out.message = t.states.networkError;
    out.network = true;
    return out;
  }
  switch (code) {
    case 'VALIDATION_ERROR':
      out.message = t.errors.VALIDATION_ERROR;
      // The backend sends Turkish field texts; only a missing or non-string text falls back to the generic Turkish one.
      for (const [key, text] of Object.entries(details?.fields || {})) out.fields[key] = typeof text === 'string' && text ? text : t.common.fieldCheck;
      return out;
    case 'WEAK_PASSWORD':
      out.message = t.errors.WEAK_PASSWORD[details?.reason] || t.errors.WEAK_PASSWORD.fallback;
      return out;
    case 'DUPLICATE_CUSTOMER':
      if (details?.existingCustomerId) {
        out.message = t.errors.DUPLICATE_CUSTOMER_EXISTING;
        out.action = 'existingCustomer';
      } else if (details?.ownerName) {
        out.message = t.errors.DUPLICATE_CUSTOMER_OWNER(details.ownerName);
      } else {
        out.message = t.errors.DUPLICATE_CUSTOMER;
      }
      return out;
    case 'CUSTOMER_HAS_OPEN_TRY_QUOTES': {
      const nos = details?.quoteNumbers;
      out.message = t.errors.CUSTOMER_HAS_OPEN_TRY_QUOTES(Array.isArray(nos) ? nos.join(', ') : nos || '');
      return out;
    }
    case 'PRICE_APPROVAL_REQUIRED': {
      const nos = details?.lineNos;
      out.message = t.errors.PRICE_APPROVAL_REQUIRED(Array.isArray(nos) ? nos.join(', ') : nos || '');
      out.action = 'approval';
      return out;
    }
    case 'TOO_MANY_ATTEMPTS': {
      const min = Math.max(1, Math.ceil((details?.retryAfterSeconds || 60) / 60));
      out.message = t.errors.TOO_MANY_ATTEMPTS(min);
      return out;
    }
    case 'CONFLICT':
    case 'INVALID_STATUS_TRANSITION':
    case 'INVALID_STATE':
      out.message = t.errors[code];
      out.action = 'refresh';
      return out;
    default:
      break;
  }
  const text = t.errors[code];
  if (typeof text === 'string') {
    out.message = text;
  } else {
    // Unknown codes show the generic text and are logged for developers (spec 2.6).
    console.error('Unknown error code', code);
    out.network = err.status >= 500 || err.status === 429;
  }
  return out;
}

/** Map a backend field key like `lines[0].unitPrice` to a short key; returns {lineIndex, field} or {field}. */
export function parseFieldKey(key) {
  const m = /^lines\[(\d+)\]\.(.+)$/.exec(key);
  if (m) return { lineIndex: Number(m[1]), field: m[2] };
  return { field: key };
}
