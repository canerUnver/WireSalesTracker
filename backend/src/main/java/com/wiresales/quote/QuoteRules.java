package com.wiresales.quote;

import com.wiresales.quote.QuoteDtos.LineRequest;
import com.wiresales.quote.QuoteDtos.QuoteRequest;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.Incoterm;
import com.wiresales.quote.QuoteEnums.Unit;
import java.math.BigDecimal;

/**
 * Validation rules, split in two like the spec:
 * <ul>
 * <li>{@link #validateDraft}: sanity checks every save must pass (limits table, ranges, freight and payment
 * consistency). A draft may still be incomplete.</li>
 * <li>{@link #validateForSend}: completeness and cross-field rules for DRAFT to SENT ("Validations on DRAFT to
 * SENT").</li>
 * </ul>
 * Problems are collected in {@link Violations}; the caller throws one 400 VALIDATION_ERROR.
 */
final class QuoteRules {

	private static final BigDecimal MAX_DIAMETER_MM = BigDecimal.valueOf(20);

	private QuoteRules() {
	}

	static void validateDraft(QuoteRequest r, Violations v) {
		Incoterm incoterm = r.incoterm();
		if (r.freightValidUntil() != null && (incoterm == null || !incoterm.freightIncluded())) {
			v.add("freightValidUntil", "Yalnızca navlunu içeren Incoterm'lerde (CFR, CIF, CPT, CIP, DAP, DPU, DDP) girilebilir.");
		}
		Integer advance = r.advancePercent();
		if (advance != null && (advance < 0 || advance > 100)) {
			v.add("advancePercent", "0 ile 100 arasında olmalıdır.");
		}
		if (advance != null && advance == 100 && r.balanceMethod() != null) {
			v.add("balanceMethod", "Peşinat yüzde 100 ise boş bırakılmalıdır (bakiye yok).");
		}
		checkLeadTime(r.leadTimeWeeksMin(), r.leadTimeWeeksMax(), false, v);
		if (r.lines() != null) {
			for (int i = 0; i < r.lines().size(); i++) {
				LineRequest l = r.lines().get(i);
				checkLine(v, "lines[" + i + "]", l.unit(), l.quantity(), l.unitPrice(), l.unitWeightKg(), l.diameterMm(),
						l.zincGsm(), r.currency());
			}
		}
	}

	static void validateForSend(Quote q, String customerCountry, Violations v) {
		if (q.lines.isEmpty()) {
			v.add("lines", "En az 1 satır gereklidir.");
		}
		for (int i = 0; i < q.lines.size(); i++) {
			QuoteLine l = q.lines.get(i);
			String p = "lines[" + i + "]";
			checkLine(v, p, l.unit, l.quantity, l.unitPrice, l.unitWeightKg, l.diameterMm, l.zincGsm, q.currency);
			if (!l.hasSpecification()) {
				v.add(p + ".specification", "Bir şartname girin veya en az bir teknik özellik alanını doldurun.");
			}
		}
		if (q.currency == null) {
			v.add("currency", "Bu alan zorunlu.");
		}
		else if (q.currency == Currency.TRY && !"TR".equals(customerCountry)) {
			v.add("currency", "TL yalnızca Türkiye'deki müşteriler için kullanılabilir.");
		}
		if (q.incoterm == null) {
			v.add("incoterm", "Bu alan zorunlu.");
		}
		else if (q.freightValidUntil != null && !q.incoterm.freightIncluded()) {
			v.add("freightValidUntil", "Yalnızca navlunu içeren Incoterm'lerde girilebilir.");
		}
		if (q.namedPlace == null || q.namedPlace.isBlank()) {
			v.add("namedPlace", "Her Incoterm için zorunludur (Incoterms 2020).");
		}

		if (q.advancePercent == null) {
			v.add("advancePercent", "Bu alan zorunlu.");
		}
		else if (q.advancePercent < 0 || q.advancePercent > 100) {
			v.add("advancePercent", "0 ile 100 arasında olmalıdır.");
		}
		else if (q.advancePercent < 100 && q.balanceMethod == null) {
			v.add("balanceMethod", "Peşinat yüzde 100'den azsa zorunludur.");
		}
		else if (q.advancePercent == 100 && q.balanceMethod != null) {
			v.add("balanceMethod", "Peşinat yüzde 100 ise boş bırakılmalıdır (bakiye yok).");
		}
		checkLeadTime(q.leadTimeWeeksMin, q.leadTimeWeeksMax, true, v);
	}

	private static void checkLeadTime(Integer min, Integer max, boolean required, Violations v) {
		if (required && min == null) {
			v.add("leadTimeWeeksMin", "Bu alan zorunlu.");
		}
		if (required && max == null) {
			v.add("leadTimeWeeksMax", "Bu alan zorunlu.");
		}
		if (min != null && (min < 1 || min > 52)) {
			v.add("leadTimeWeeksMin", "1 ile 52 arasında olmalıdır.");
		}
		if (max != null && (max < 1 || max > 52)) {
			v.add("leadTimeWeeksMax", "1 ile 52 arasında olmalıdır.");
		}
		if (min != null && max != null && min > max) {
			v.add("leadTimeWeeksMin", "En uzun termin süresinden büyük olamaz.");
		}
	}

	/** Limits table plus the structured spec ranges. {@code currency} may be null on a draft. */
	private static void checkLine(Violations v, String p, Unit unit, BigDecimal quantity, BigDecimal unitPrice,
			BigDecimal unitWeightKg, BigDecimal diameterMm, Integer zincGsm, Currency currency) {
		if (unit != null && quantity != null) {
			QuoteMath.checkQuantity(v, p + ".quantity", unit, quantity, false);
		}
		if (unit != null && unitPrice != null) {
			QuoteMath.checkUnitPrice(v, p + ".unitPrice", unit, unitPrice, currency);
		}
		// unitWeightKg is ignored for TON and KG, so it is not validated there.
		if (unitWeightKg != null && unit != null && unit != Unit.TON && unit != Unit.KG) {
			QuoteMath.checkUnitWeight(v, p + ".unitWeightKg", unitWeightKg);
		}
		if (diameterMm != null && (diameterMm.signum() <= 0 || diameterMm.compareTo(MAX_DIAMETER_MM) > 0
				|| QuoteMath.decimals(diameterMm) > 2)) {
			v.add(p + ".diameterMm", "0'dan büyük ve en fazla 20 mm olmalıdır; en fazla 2 ondalık basamak girilebilir.");
		}
		if (zincGsm != null && (zincGsm <= 0 || zincGsm > 1000)) {
			v.add(p + ".zincGsm", "1 ile 1000 arasında olmalıdır.");
		}
	}
}
