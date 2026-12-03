package com.wiresales.report;

import com.wiresales.quote.QuoteEnums.InquirySource;
import com.wiresales.report.SalesReportDtos.Figures;
import com.wiresales.report.SalesReportDtos.Period;
import com.wiresales.report.SalesReportDtos.Tons;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Response bodies of R18 Inquiry response and R19 Lead source. */
public final class InquiryReportDtos {

	private InquiryReportDtos() {
	}

	/** Business days (Mon-Fri) from inquiryReceivedAt to the first sentAt; shares are 0..1 with 4 decimals, null when n = 0. */
	public record ResponseTime(String medianBusinessDays, int n, String shareWithin1, String shareWithin2) {
	}

	/** Open drafts by business days since the inquiry (snapshot of today). */
	public record OpenDrafts(int days0to1, int days2to3, int days4plus) {
	}

	public record NotQuotedGroup(String key, int count, Tons tons) {
	}

	public record NotQuotedFigures(int count, Tons tons, List<NotQuotedGroup> byReason,
			List<NotQuotedGroup> byCategory, List<NotQuotedGroup> byCountry) {
	}

	/** Win rate (R1 rule, null under 5 decided) of the quotes answered within the time bucket "0-1", "2-3" or "4+". */
	public record TimeToQuoteWin(String bucket, int decided, int won, String winRate) {
	}

	public record InquiryRow(UUID repId, String repName, boolean active, ResponseTime responseTime, OpenDrafts openDrafts,
			NotQuotedFigures notQuoted, List<TimeToQuoteWin> winRateByTimeToQuote) {
	}

	public record ResponseBucket(LocalDate bucketStart, ResponseTime responseTime) {
	}

	/** {@code overall} has no repId. {@code buckets} cover the scoped quotes by inquiry week or month. */
	public record InquiryResponseReport(Period period, InquiryRow overall, List<InquiryRow> reps,
			List<ResponseBucket> buckets) {
	}

	// ------------------------------------------------------------------------- R19

	/** One source (and detail, e.g. the fair name); {@code source} is null for records without one. */
	public record SourceRow(InquirySource source, String sourceDetail, int newLeads, int convertedLeads, int quotesSent,
			Figures won, int decided, String winRate) {
	}

	public record SourceBucket(LocalDate bucketStart, int newLeads, int convertedLeads, int quotesSent, int wonCount) {
	}

	public record LeadSourceReport(Period period, List<SourceRow> sources, List<SourceBucket> buckets) {
	}
}
