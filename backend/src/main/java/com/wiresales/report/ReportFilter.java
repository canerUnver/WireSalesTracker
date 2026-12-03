package com.wiresales.report;

import com.wiresales.quote.QuoteEnums.CompetitorOrigin;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.Incoterm;
import com.wiresales.quote.QuoteEnums.LostReason;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import java.util.Map;
import java.util.UUID;

/** Optional filters of the sales reports (null = off). Rendered as native SQL conditions on the quote aliased q. */
public record ReportFilter(UUID ownerId, String country, ProductCategory category, Currency currency, Incoterm incoterm,
		boolean partialOnly, QuoteStatus status, LostReason reason, CompetitorOrigin competitorOrigin) {

	static ReportFilter owner(UUID ownerId) {
		return new ReportFilter(ownerId, null, null, null, null, false, null, null, null);
	}

	/** SQL conditions, each starting with " and ". */
	String sql() {
		StringBuilder sb = new StringBuilder();
		if (ownerId != null) {
			sb.append(" and q.owner_id = :ownerId");
		}
		if (country != null) {
			sb.append(" and q.customer_id in (select c.id from customer c where c.country_code = :country)");
		}
		if (category != null) {
			sb.append(" and exists (select 1 from quote_line fl where fl.quote_id = q.id and fl.product_category = :category)");
		}
		if (currency != null) {
			sb.append(" and q.currency = :currency");
		}
		if (incoterm != null) {
			sb.append(" and q.incoterm = :incoterm");
		}
		if (partialOnly) {
			sb.append(" and q.won_total < q.quote_total");
		}
		if (status != null) {
			sb.append(" and q.status = :status");
		}
		if (reason != null) {
			sb.append(" and q.lost_reason = :reason");
		}
		if (competitorOrigin != null) {
			sb.append(" and q.competitor_origin = :competitorOrigin");
		}
		return sb.toString();
	}

	void bindTo(Map<String, Object> params) {
		put(params, "ownerId", ownerId);
		put(params, "country", country);
		put(params, "category", category == null ? null : category.name());
		put(params, "currency", currency == null ? null : currency.name());
		put(params, "incoterm", incoterm == null ? null : incoterm.name());
		put(params, "status", status == null ? null : status.name());
		put(params, "reason", reason == null ? null : reason.name());
		put(params, "competitorOrigin", competitorOrigin == null ? null : competitorOrigin.name());
	}

	private static void put(Map<String, Object> params, String key, Object value) {
		if (value != null) {
			params.put(key, value);
		}
	}
}
