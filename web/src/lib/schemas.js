// zod checks of the API responses that the screens rely on (spec: validate responses where it protects the UI).
// Schemas are loose (passthrough): they check the fields a screen cannot render without.
import { z } from 'zod';
import { ApiError } from './errors.js';

const customerRef = z.object({ id: z.string(), name: z.string(), countryCode: z.string().nullable().optional() }).passthrough();

export const quoteSummarySchema = z
  .object({
    id: z.string(),
    quoteNo: z.string(),
    revisionNo: z.number(),
    status: z.string(),
    customer: customerRef,
    currency: z.string(),
    quoteTotal: z.string().nullable().optional(),
    totalTons: z.string().nullable().optional(),
  })
  .passthrough();

export const quotePageSchema = z.object({ items: z.array(quoteSummarySchema), totalItems: z.number() }).passthrough();

export const followUpListsSchema = z
  .object({
    due: z.array(quoteSummarySchema),
    recentlyExpired: z.array(quoteSummarySchema),
    expiringSoon: z.array(quoteSummarySchema),
  })
  .passthrough();

export const awaitingSchema = z.object({ items: z.array(z.object({ id: z.string(), quoteNo: z.string() }).passthrough()) }).passthrough();

export const quoteDetailSchema = z
  .object({
    id: z.string(),
    quoteNo: z.string(),
    status: z.string(),
    customer: customerRef,
    owner: z.object({ id: z.string(), fullName: z.string() }).passthrough(),
    currency: z.string(),
    version: z.number(),
    lines: z.array(z.object({ id: z.string(), lineNo: z.number() }).passthrough()),
    activities: z.array(z.object({ id: z.string() }).passthrough()),
  })
  .passthrough();

export const customerSchema = z.object({ id: z.string(), name: z.string(), countryCode: z.string() }).passthrough();
// GET /price-approvals returns a page envelope { items, page, size, totalItems }.
export const approvalListSchema = z.object({
  items: z.array(z.object({ id: z.string(), quoteId: z.string(), status: z.string() }).passthrough()),
  totalItems: z.number(),
}).passthrough();

/** Parse an API response; a malformed body becomes a BAD_RESPONSE error (shown as the generic message). */
export function parse(schema, data) {
  const r = schema.safeParse(data);
  if (!r.success) {
    console.error('Unexpected API response', r.error.issues);
    throw new ApiError(200, 'BAD_RESPONSE');
  }
  return r.data;
}

const focusItemSchema = quoteSummarySchema.extend({
  version: z.number().optional(),
  reason: z.object({ code: z.string(), days: z.number().nullable().optional(), date: z.string().nullable().optional() }).passthrough().optional(),
  consecutivePostpones: z.number().optional(),
});
/** GET /quotes/my-focus (BE-12): the three work groups, recently expired, full counts. */
export const focusSchema = z
  .object({
    overdue: z.array(focusItemSchema),
    today: z.array(focusItemSchema),
    thisWeek: z.array(focusItemSchema),
    recentlyExpired: z.array(focusItemSchema).optional(),
    counts: z.object({}).passthrough().optional(),
  })
  .passthrough();
