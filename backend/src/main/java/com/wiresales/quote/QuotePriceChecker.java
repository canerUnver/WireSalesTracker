package com.wiresales.quote;

import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.pricing.PriceListService;
import com.wiresales.pricing.PriceListService.ListPrice;
import com.wiresales.pricing.PricingSettings;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * The price list check of quote lines (list price, floor, discount) and the approval block on send/revise. The list
 * is an ex-works/FOB basis, so the check is skipped for freight-included Incoterms until a freight table exists.
 */
@Component
class QuotePriceChecker {

	static final String FREIGHT_INCLUDED = "FREIGHT_INCLUDED";
	static final String UNKNOWN_WEIGHT = "UNKNOWN_WEIGHT";
	static final String NO_PRICE_LIST = "NO_PRICE_LIST";
	private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

	/** Result for one line. {@code skipped} is null when the check ran. */
	record LineCheck(BigDecimal pricePerTon, BigDecimal listPricePerTon, BigDecimal floorPricePerTon,
			BigDecimal discountPct, boolean belowFloor, String skipped, LocalDate latestValidFrom) {

		static LineCheck skipped(BigDecimal pricePerTon, String reason) {
			return new LineCheck(pricePerTon, null, null, null, false, reason, null);
		}
	}

	private final PriceListService priceList;
	private final PricingSettings pricing;
	private final PriceApprovalRepository approvals;
	private final BusinessClock clock;

	QuotePriceChecker(PriceListService priceList, PricingSettings pricing, PriceApprovalRepository approvals,
			BusinessClock clock) {
		this.priceList = priceList;
		this.pricing = pricing;
		this.approvals = approvals;
		this.clock = clock;
	}

	/** Checks a line at the given unit price (the line's own price, or a proposed one for an approval request). */
	LineCheck check(Quote q, QuoteLine l, BigDecimal unitPrice) {
		BigDecimal ppt = QuoteMath.pricePerTon(l.unit, unitPrice, l.unitWeightKg);
		if (q.freightIncluded) {
			return LineCheck.skipped(ppt, FREIGHT_INCLUDED);
		}
		if (ppt == null) {
			return LineCheck.skipped(null, UNKNOWN_WEIGHT);
		}
		if (q.currency == null) {
			return LineCheck.skipped(ppt, NO_PRICE_LIST);
		}
		// D29: a quote that is sent (or revised) is checked against the list valid on its sent date, a draft against today.
		LocalDate asOf = q.sentAt != null ? q.sentAt : clock.today();
		Optional<ListPrice> list = priceList.listPrice(l.productCategory, q.currency, asOf, l.diameterMm,
				l.coating, l.zincGsm, l.estimatedTons);
		if (list.isEmpty()) {
			return LineCheck.skipped(ppt, NO_PRICE_LIST);
		}
		BigDecimal listPrice = list.get().listPricePerTon();
		BigDecimal floor = listPrice.multiply(HUNDRED.subtract(pricing.repMaxDiscountPct())).divide(HUNDRED, 2,
				RoundingMode.HALF_UP);
		BigDecimal discount = listPrice.subtract(ppt).multiply(HUNDRED).divide(listPrice, 2, RoundingMode.HALF_UP);
		return new LineCheck(ppt, listPrice, floor, discount, ppt.compareTo(floor) < 0, null, list.get().latestValidFrom());
	}

	/** Live check of a line at its own price (used for DRAFT quotes, whose snapshot is not written yet). */
	LineCheck live(Quote q, QuoteLine l) {
		return check(q, l, l.unitPrice);
	}

	/** True when a price list row used by the check became valid after the quote was created. */
	boolean listChanged(Quote q, List<LineCheck> checks) {
		LocalDate created = LocalDate.ofInstant(q.createdAt, BusinessClock.ZONE);
		return checks.stream().anyMatch(c -> c.latestValidFrom() != null && c.latestValidFrom().isAfter(created));
	}

	/**
	 * Called when a quote is sent or revised, after the other validations: writes the check snapshot on the lines and
	 * {@code priceListChanged} on the quote. When {@code enforce} (the actor is a rep), a line below the floor needs an
	 * APPROVED request of the same quote number whose approved price per line (matched by line number) is at most the
	 * current price; otherwise 409 PRICE_APPROVAL_REQUIRED. A manager's lines below the floor are marked NOT_REQUIRED.
	 */
	void snapshotAtSend(Quote q, boolean enforce) {
		List<LineCheck> checks = new ArrayList<>();
		for (QuoteLine l : q.lines) {
			checks.add(live(q, l));
		}
		Map<Integer, BigDecimal> approved = new HashMap<>();
		if (checks.stream().anyMatch(LineCheck::belowFloor)) {
			// Several approvals: the lowest approved price of a line number counts.
			approvals.findApprovedLines(q.quoteNo).forEach(a -> approved.merge(a.lineNo, a.pricePerTon, BigDecimal::min));
		}
		List<Integer> uncovered = new ArrayList<>();
		for (int i = 0; i < q.lines.size(); i++) {
			QuoteLine l = q.lines.get(i);
			LineCheck c = checks.get(i);
			l.listPricePerTon = c.listPricePerTon();
			l.floorPricePerTon = c.floorPricePerTon();
			l.discountPct = c.discountPct();
			l.belowFloor = c.belowFloor();
			l.listCheckSkipped = c.skipped();
			l.floorApproval = null;
			if (c.belowFloor()) {
				BigDecimal lowest = approved.get(l.lineNo);
				if (!enforce) {
					l.floorApproval = "NOT_REQUIRED";
				}
				else if (lowest != null && lowest.compareTo(c.pricePerTon()) <= 0) {
					l.floorApproval = "APPROVED";
				}
				else {
					uncovered.add(l.lineNo);
				}
			}
		}
		if (!uncovered.isEmpty()) {
			throw new ApiException(HttpStatus.CONFLICT, "PRICE_APPROVAL_REQUIRED",
					"Bir satır taban fiyatın altında. Önce yöneticiden fiyat onayı isteyin.",
					Map.of("lineNos", uncovered));
		}
		q.priceListChanged = listChanged(q, checks);
	}
}
