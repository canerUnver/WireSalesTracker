package com.wiresales.report;

import com.wiresales.common.ApiException;
import com.wiresales.common.CsvResponse;
import com.wiresales.quote.QuoteEnums.CompetitorOrigin;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.Incoterm;
import com.wiresales.quote.QuoteEnums.LostReason;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import com.wiresales.report.InquiryReportDtos.InquiryResponseReport;
import com.wiresales.report.InquiryReportDtos.LeadSourceReport;
import com.wiresales.report.PriceReportDtos.PriceDisciplineReport;
import com.wiresales.report.PriceReportDtos.PriceMapReport;
import com.wiresales.report.ReorderRadarDtos.ReorderRadarReport;
import com.wiresales.report.ReportDtos.OpenPipelineReport;
import com.wiresales.report.ReorderRadarDtos.RadarItem;
import com.wiresales.report.DigestDtos.WeeklyDigest;
import com.wiresales.report.TargetReportDtos.TargetAttainmentReport;
import com.wiresales.report.SalesReportDtos.FollowUpReport;
import com.wiresales.report.SalesReportDtos.AwaitingItem;
import com.wiresales.report.SalesReportDtos.MissedItem;
import com.wiresales.report.SalesReportDtos.WonItem;
import com.wiresales.report.SalesReportDtos.MissedReport;
import com.wiresales.report.SalesReportDtos.OrderConfirmationReport;
import com.wiresales.report.SalesReportDtos.RepPerformanceReport;
import com.wiresales.report.SalesReportDtos.WonReport;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reports")
@Tag(name = "Reports")
public class ReportController {

	private static final String SORT_WON = " Sorting: sort = date (default, newest first) | customer | rep | tons | value | incoterm, dir = asc | desc. "
			+ "Text keys use Turkish collation; value orders by currency first, then amount (amounts in different currencies are never compared); "
			+ "an unknown key is 400. The CSV export honours the same sort and filters.";
	private static final String SORT_MISSED = " Sorting: sort = date (default, newest first) | customer | rep | status | reason | competitor | tons | value, dir = asc | desc. "
			+ "Text keys use Turkish collation (status, reason and competitor sort by code); value orders by currency first, then amount "
			+ "(amounts in different currencies are never compared); an unknown key is 400. The CSV export honours the same sort and filters.";
	private static final String PERIOD = " Period: from/to are inclusive ISO dates (default: current Istanbul month). "
			+ "A rep sees own data only (another repId is 403); a manager sees all reps and may filter by repId.";

	private final ReportQueryService reports;
	private final FollowUpReportService followUps;
	private final WonReportService won;
	private final MissedReportService missed;
	private final RepPerformanceReportService repPerformance;
	private final InquiryReportService inquiries;
	private final OrderReportService orders;
	private final PriceReportService prices;
	private final TradeExposureService exposure;
	private final ReorderRadarService radar;
	private final TargetAttainmentService targetReports;
	private final WeeklyDigestService digestService;
	private final ChartReportService charts;

	public ReportController(ReportQueryService reports, FollowUpReportService followUps, WonReportService won,
			MissedReportService missed, RepPerformanceReportService repPerformance, InquiryReportService inquiries,
			OrderReportService orders, PriceReportService prices,
			TradeExposureService exposure, ReorderRadarService radar, TargetAttainmentService targetReports,
			WeeklyDigestService digestService, ChartReportService charts) {
		this.charts = charts;
		this.targetReports = targetReports;
		this.digestService = digestService;
		this.radar = radar;
		this.exposure = exposure;
		this.prices = prices;
		this.inquiries = inquiries;
		this.orders = orders;
		this.reports = reports;
		this.followUps = followUps;
		this.won = won;
		this.missed = missed;
		this.repPerformance = repPerformance;
	}

	@Operation(summary = "R2 Open pipeline: SENT + NEGOTIATING snapshot. A rep sees own quotes only (ownerId of another "
			+ "user is 403); a manager sees all and may filter by ownerId.")
	@GetMapping("/open-pipeline")
	public OpenPipelineReport openPipeline(@RequestParam(required = false) UUID ownerId,
			@RequestParam(required = false) QuoteStatus status, @RequestParam(required = false) String countryCode,
			@RequestParam(required = false) ProductCategory productCategory,
			@RequestParam(required = false) Currency currency) {
		return reports.openPipeline(ownerId, status, countryCode, productCategory, currency);
	}

	@Operation(summary = "R5 Follow-up discipline per rep. Granularity DAY (default), WEEK or MONTH." + PERIOD)
	@GetMapping("/follow-up")
	public FollowUpReport followUp(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) Granularity granularity, @RequestParam(required = false) UUID repId) {
		return followUps.followUp(from, to, granularity, repId);
	}

	@Operation(summary = "R3 Won sales by wonAt. Granularity DAY (default), WEEK, MONTH or YEAR." + PERIOD + SORT_WON)
	@GetMapping("/won")
	public ResponseEntity<?> won(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) Granularity granularity, @RequestParam(required = false) UUID repId,
			@RequestParam(required = false) String country, @RequestParam(required = false) ProductCategory category,
			@RequestParam(required = false) Currency currency, @RequestParam(required = false) Incoterm incoterm,
			@RequestParam(defaultValue = "false") boolean partialOnly, @RequestParam(required = false) String sort,
			@RequestParam(required = false) String dir, @RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "50") int size,
			@RequestParam(required = false) String format) {
		if (csv(format)) {
			return CsvResponse.of("won.csv", won.wonRows(from, to, granularity, repId, country, category, currency, incoterm, partialOnly, sort, dir), WonItem.class);
		}
		return ResponseEntity.ok(won.won(from, to, granularity, repId, country, category, currency, incoterm, partialOnly, sort, dir, page, size));
	}

	@Operation(summary = "R4 Missed sales (LOST + EXPIRED) by missedAt; re-quoted quotes are counted apart. "
			+ "Granularity DAY (default), WEEK, MONTH or YEAR. competitor = competitor origin code." + PERIOD + SORT_MISSED)
	@GetMapping("/missed")
	public ResponseEntity<?> missed(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) Granularity granularity, @RequestParam(required = false) UUID repId,
			@RequestParam(required = false) QuoteStatus status, @RequestParam(required = false) LostReason reason,
			@RequestParam(required = false) CompetitorOrigin competitor,
			@RequestParam(required = false) String country, @RequestParam(required = false) ProductCategory category,
			@RequestParam(required = false) Currency currency, @RequestParam(required = false) String sort,
			@RequestParam(required = false) String dir, @RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "50") int size, @RequestParam(required = false) String format) {
		if (csv(format)) {
			return CsvResponse.of("missed.csv", missed.missedRows(from, to, granularity, repId, status, reason, competitor, country, category, currency, sort, dir), MissedItem.class);
		}
		return ResponseEntity.ok(missed.missed(from, to, granularity, repId, status, reason, competitor, country, category, currency, sort, dir, page, size));
	}

	@Operation(summary = "R1 Rep performance, one row per rep. Granularity WEEK, MONTH (default) or YEAR; win rates "
			+ "only for MONTH/YEAR buckets and the overall row." + PERIOD)
	@GetMapping("/rep-performance")
	public RepPerformanceReport repPerformance(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) Granularity granularity, @RequestParam(required = false) UUID repId) {
		return repPerformance.repPerformance(from, to, granularity, repId);
	}

	@Operation(summary = "R18 Inquiry response, period on inquiryReceivedAt: business days to the first quote, open drafts "
			+ "by age, not-quoted by reason/category/country, win rate by time to quote. Granularity WEEK or MONTH "
			+ "(default)." + PERIOD)
	@GetMapping("/inquiry-response")
	public InquiryResponseReport inquiryResponse(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) Granularity granularity, @RequestParam(required = false) UUID repId) {
		return inquiries.inquiryResponse(from, to, granularity, repId);
	}

	@Operation(summary = "R19 Lead source (manager only): per source and detail new and converted leads, quotes sent, "
			+ "won, win rate. Granularity MONTH (default), QUARTER or YEAR. from/to are inclusive ISO dates.")
	@GetMapping("/lead-source")
	public LeadSourceReport leadSource(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) Granularity granularity) {
		return inquiries.leadSource(from, to, granularity);
	}

	@Operation(summary = "R23 Order confirmation, period on wonAt: wins, confirmed orders and share, median days to "
			+ "confirm, awaiting list with age and what is missing (PROFORMA, ADVANCE, LC), cancelled orders by reason. "
			+ "Granularity WEEK or MONTH (default). ownerId is an alias of repId. The awaiting list is paged (page 0-based, "
			+ "size default 50, max 100) and sorted by sort (wonAt default, days, customer, rep, missing, tons, value, "
			+ "piNo) and dir (asc, desc); the CSV holds the whole sorted list." + PERIOD)
	@GetMapping("/order-confirmation")
	public ResponseEntity<?> orderConfirmation(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) Granularity granularity, @RequestParam(required = false) UUID repId,
			@RequestParam(required = false) UUID ownerId, @RequestParam(required = false) String sort,
			@RequestParam(required = false) String dir, @RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "50") int size, @RequestParam(required = false) String format) {
		boolean csv = csv(format);
		OrderConfirmationReport report = orders.orderConfirmation(from, to, granularity, repId != null ? repId : ownerId,
				sort, dir, page, csv ? null : Math.min(100, Math.max(1, size)));
		if (csv) {
			return CsvResponse.of("awaiting-confirmation.csv", report.awaiting(), AwaitingItem.class);
		}
		return ResponseEntity.ok(report);
	}

	@Operation(summary = "R21 Price discipline (manager only), period on sentAt: median and p80 discount against the "
			+ "price list per rep, category and country, lines below floor by approval status, win rate of discounted "
			+ "vs other lines, quotes sent after a price list change. Granularity MONTH. from/to are inclusive ISO dates.")
	@GetMapping("/price-discipline")
	public PriceDisciplineReport priceDiscipline(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) Granularity granularity) {
		return prices.priceDiscipline(from, to, granularity);
	}

	@Operation(summary = "R22 Price map: quoted (sentAt) and won (wonAt) price per ton per category, country, currency, "
			+ "Incoterm group, diameter band and coating, with median, min, max, IQR and a spread flag. Granularity "
			+ "MONTH (default) or QUARTER. A rep sees own lines plus the anonymised group median.")
	@GetMapping("/price-map")
	public PriceMapReport priceMap(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) Granularity granularity) {
		return prices.priceMap(from, to, granularity);
	}

	@Operation(summary = "R41 Trade-measure exposure (manager only, snapshot): per active measure open tons and value, "
			+ "won orders awaiting confirmation and confirmed, recent orders with lines lacking a melt country and "
			+ "losses tagged to the measure per month. Matching is line-level.")
	@GetMapping("/trade-measure-exposure")
	public TradeExposureService.TradeMeasureExposureReport tradeMeasureExposure() {
		return exposure.exposure();
	}

	@Operation(summary = "R30 Reorder radar (snapshot, scoped by customer owner): per customer wins and tons in the last 12 "
			+ "months, median days between wins, expected next order, days late and a status (LATE, SEASONAL_LATE, "
			+ "DORMANT, ON_TRACK, IRREGULAR), plus the repeat rate. Filters repId (manager), country, segment, category, "
			+ "status (the count chips). Sort: expectedNextOrder, lastWonAt, wonTons12m, customer with dir asc/desc "
			+ "(default order: status, days late, customer). Paged: page (0-based), size (default 50, max 100); counts "
			+ "and repeatRate cover all customers in scope. CSV is not paged.")
	@GetMapping("/reorder-radar")
	public ResponseEntity<?> reorderRadar(@RequestParam(required = false) UUID repId,
			@RequestParam(required = false) String country, @RequestParam(required = false) String segment,
			@RequestParam(required = false) ProductCategory category,
			@RequestParam(required = false) ReorderRadarDtos.RadarStatus status, @RequestParam(required = false) String sort,
			@RequestParam(required = false) String dir, @RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "50") int size, @RequestParam(required = false) String format) {
		boolean csv = csv(format);
		ReorderRadarReport report = radar.radar(repId, country, segment, category, status, sort, dir, page,
				csv ? null : Math.min(100, Math.max(1, size)));
		if (csv) {
			return CsvResponse.of("reorder-radar.csv", report.items(), RadarItem.class);
		}
		return ResponseEntity.ok(report);
	}

	@Operation(summary = "R20 Target attainment per rep: won tons and value per currency against the monthly targets, confirmed tons, attainment, year to date and the run-rate of the current month. Granularity MONTH (default), QUARTER or YEAR." + PERIOD)
	@GetMapping("/target-attainment")
	public TargetAttainmentReport targetAttainment(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) Granularity granularity, @RequestParam(required = false) UUID repId) {
		return targetReports.targetAttainment(from, to, granularity, repId);
	}

	@Operation(summary = "R38 Weekly digest. Manager: the week against the previous week and the same week last year, open pipeline, expiring quotes, overdue follow-ups, top 5 open deals, won not confirmed, late reorders, pending price approvals. Rep: own overdue follow-ups, expiring quotes, late reorders and orders awaiting confirmation. weekStart is moved to its Monday; default is the last completed ISO week.")
	@GetMapping("/weekly-digest")
	public WeeklyDigest weeklyDigest(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart) {
		return digestService.weeklyDigest(weekStart);
	}

	@Operation(summary = "BE-15 Tons per month: for every month of from/to (default: current month) the won tons (R3, by wonAt) and the "
			+ "missed tons (R4, by missedAt, re-quoted excluded); empty months are zero. Filters repId, country, category." + PERIOD)
	@GetMapping("/monthly-tons")
	public ChartReportDtos.MonthlyTonsReport monthlyTons(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) UUID repId, @RequestParam(required = false) String country,
			@RequestParam(required = false) ProductCategory category) {
		return charts.monthlyTons(from, to, repId, country, category);
	}

	@Operation(summary = "BE-16 Where did the quoted tons go: quotes sent in from/to (default: current month) split into won, missed "
			+ "(incl. the unwon part of partial wins, shown as partialShortfall), open and other; the four add up to quoted." + PERIOD)
	@GetMapping("/quoted-outcome")
	public ChartReportDtos.QuotedOutcomeReport quotedOutcome(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
			@RequestParam(required = false) UUID repId) {
		return charts.quotedOutcome(from, to, repId);
	}

	static boolean csv(String format) {
		return CsvResponse.isCsv(format);
	}
}
