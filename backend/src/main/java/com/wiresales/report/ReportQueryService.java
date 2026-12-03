package com.wiresales.report;

import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import com.wiresales.report.ReportDtos.AgeBuckets;
import com.wiresales.report.ReportDtos.CategoryTons;
import com.wiresales.report.ReportDtos.MoneyAmount;
import com.wiresales.report.ReportDtos.OpenPipelineReport;
import com.wiresales.report.ReportRepository.CategoryRow;
import com.wiresales.report.ReportRepository.DateCounts;
import com.wiresales.report.ReportRepository.QuoteFilter;
import com.wiresales.report.ReportRepository.StatusCurrencyRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reports. SUPERSEDED is never read; DRAFT only feeds a separate draftCount. */
@Service
public class ReportQueryService {

	private static final List<QuoteStatus> LIVE = List.of(QuoteStatus.SENT, QuoteStatus.NEGOTIATING);

	private final ReportRepository repository;
	private final ReportScope scope;
	private final BusinessClock clock;

	public ReportQueryService(ReportRepository repository, ReportScope scope, BusinessClock clock) {
		this.repository = repository;
		this.scope = scope;
		this.clock = clock;
	}

	/**
	 * R2. Open pipeline: SENT + NEGOTIATING right now, within the caller's scope and the optional filters. Assumption:
	 * with a productCategory filter a quote matches if it has at least one line in it, and tonsByCategory still lists
	 * every category of the matching quotes (always per line). The status filter does not affect draftCount.
	 */
	@Transactional(readOnly = true)
	public OpenPipelineReport openPipeline(UUID ownerId, QuoteStatus status, String countryCode,
			ProductCategory productCategory, Currency currency) {
		if (status != null && !LIVE.contains(status)) {
			throw ApiException.validation("status", "Geçersiz durum; SENT veya NEGOTIATING olmalıdır.");
		}
		QuoteFilter filter = new QuoteFilter(scope.ownerScope(ownerId).orElse(null), currency,
				normalizeCountry(countryCode), productCategory);
		List<QuoteStatus> statuses = status == null ? LIVE : List.of(status);
		LocalDate today = clock.today();

		Map<QuoteStatus, Integer> countByStatus = new LinkedHashMap<>();
		countByStatus.put(QuoteStatus.SENT, 0);
		countByStatus.put(QuoteStatus.NEGOTIATING, 0);
		Map<Currency, BigDecimal> valueByCurrency = new EnumMap<>(Currency.class);
		BigDecimal tons = BigDecimal.ZERO;
		int incomplete = 0;
		int open = 0;
		for (StatusCurrencyRow row : repository.openByStatusAndCurrency(filter, statuses)) {
			countByStatus.merge(row.status(), (int) row.quotes(), Integer::sum);
			open += (int) row.quotes();
			if (row.currency() != null) {
				valueByCurrency.merge(row.currency(), row.value(), BigDecimal::add);
			}
			tons = tons.add(row.tons());
			incomplete += (int) row.incompleteQuotes();
		}
		List<MoneyAmount> openValue = valueByCurrency.entrySet().stream()
				.map(e -> new MoneyAmount(e.getKey(), e.getValue().setScale(2).toPlainString())).toList();

		DateCounts d = repository.dateCounts(filter, statuses, today);
		AgeBuckets age = new AgeBuckets((int) d.age0to3(), (int) d.age4to7(), (int) d.age8to14(), (int) d.age15to30(),
				(int) d.age30plus());
		int draftCount = (int) repository.countByStatus(filter, QuoteStatus.DRAFT);

		List<CategoryTons> byCategory = repository.tonsByCategory(filter, statuses).stream()
				.sorted(Comparator.comparing(CategoryRow::category))
				.map(r -> new CategoryTons(r.category(),
						(r.tons() == null ? BigDecimal.ZERO : r.tons()).setScale(3).toPlainString(),
						r.unknownLines() > 0, (int) r.lines(), (int) r.unknownLines()))
				.toList();

		return new OpenPipelineReport(today, open, countByStatus, tons.setScale(3).toPlainString(), incomplete > 0,
				incomplete, openValue, (int) d.expiringSoon(), (int) d.followUpOverdue(), (int) d.freightExpired(), age,
				draftCount, byCategory);
	}

	static String normalizeCountry(String countryCode) {
		if (countryCode == null || countryCode.isBlank()) {
			return null;
		}
		String code = countryCode.trim().toUpperCase(Locale.ROOT);
		if (code.length() != 2) {
			throw ApiException.validation("countryCode", "İki harfli ülke kodu olmalıdır.");
		}
		return code;
	}
}
