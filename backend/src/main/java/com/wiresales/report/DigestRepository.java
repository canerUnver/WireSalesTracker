package com.wiresales.report;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/** Native snapshot queries of the weekly digest (open deals and pending price approvals). */
@Repository
public class DigestRepository {

	public record DealRow(UUID id, String quoteNo, String status, String customer, String country, UUID ownerId,
			String rep, LocalDate validUntil, BigDecimal tons, boolean tonsIncomplete, BigDecimal value, String currency) {
	}

	public record PipelineRow(String currency, long count, BigDecimal tons, long incomplete, BigDecimal value) {
	}

	public record ApprovalRow(UUID id, UUID quoteId, String quoteNo, UUID ownerId, String rep, LocalDate requestedAt,
			String reason) {
	}

	private static final String DEALS = "select q.id, q.quote_no, q.status, c.name, c.country_code, q.owner_id, u.full_name, "
			+ "q.valid_until, q.total_tons, q.tons_incomplete, q.quote_total, q.currency from quote q "
			+ "join customer c on c.id = q.customer_id join app_user u on u.id = q.owner_id "
			+ "where q.status in ('SENT', 'NEGOTIATING')";

	private final EntityManager em;

	public DigestRepository(EntityManager em) {
		this.em = em;
	}

	/** Open deals whose validity ends in [from, to], soonest first. */
	@SuppressWarnings("unchecked")
	public List<DealRow> expiring(UUID ownerId, LocalDate from, LocalDate to) {
		String sql = DEALS + " and q.valid_until between :from and :to" + (ownerId == null ? "" : " and q.owner_id = :ownerId")
				+ " order by q.valid_until, q.quote_no, q.id";
		Query q = em.createNativeQuery(sql).setParameter("from", from).setParameter("to", to);
		if (ownerId != null) {
			q.setParameter("ownerId", ownerId);
		}
		return ((List<Object[]>) q.getResultList()).stream().map(DigestRepository::deal).toList();
	}

	/** The open deals with the most tons (quotes with unknown tons count as 0 t). */
	@SuppressWarnings("unchecked")
	public List<DealRow> topByTons(UUID ownerId, int limit) {
		String sql = DEALS + (ownerId == null ? "" : " and q.owner_id = :ownerId")
				+ " order by q.total_tons desc, q.quote_no, q.id limit :limit";
		Query q = em.createNativeQuery(sql).setParameter("limit", limit);
		if (ownerId != null) {
			q.setParameter("ownerId", ownerId);
		}
		return ((List<Object[]>) q.getResultList()).stream().map(DigestRepository::deal).toList();
	}

	@SuppressWarnings("unchecked")
	public List<PipelineRow> openPipeline() {
		String sql = "select q.currency, count(*), coalesce(sum(q.total_tons), 0), count(*) filter (where q.tons_incomplete), "
				+ "coalesce(sum(q.quote_total), 0) from quote q where q.status in ('SENT', 'NEGOTIATING') group by 1";
		return ((List<Object[]>) em.createNativeQuery(sql).getResultList()).stream()
				.map(r -> new PipelineRow((String) r[0], ((Number) r[1]).longValue(), dec(r[2]),
						((Number) r[3]).longValue(), dec(r[4])))
				.toList();
	}

	@SuppressWarnings("unchecked")
	public List<ApprovalRow> pendingApprovals() {
		String sql = "select a.id, q.id, q.quote_no, a.requested_by, u.full_name, "
				+ "cast(a.created_at at time zone 'Europe/Istanbul' as date), a.reason from price_approval a "
				+ "join quote q on q.id = a.quote_id join app_user u on u.id = a.requested_by "
				+ "where a.status = 'PENDING' order by a.created_at, a.id";
		return ((List<Object[]>) em.createNativeQuery(sql).getResultList()).stream()
				.map(r -> new ApprovalRow((UUID) r[0], (UUID) r[1], (String) r[2], (UUID) r[3], (String) r[4], date(r[5]),
						(String) r[6]))
				.toList();
	}

	private static DealRow deal(Object[] r) {
		return new DealRow((UUID) r[0], (String) r[1], (String) r[2], (String) r[3], (String) r[4], (UUID) r[5],
				(String) r[6], date(r[7]), dec(r[8]), (Boolean) r[9], dec(r[10]), (String) r[11]);
	}

	private static BigDecimal dec(Object o) {
		return o == null ? BigDecimal.ZERO : o instanceof BigDecimal b ? b : new BigDecimal(o.toString());
	}

	private static LocalDate date(Object o) {
		if (o == null) {
			return null;
		}
		if (o instanceof LocalDate d) {
			return d;
		}
		if (o instanceof java.sql.Date d) {
			return d.toLocalDate();
		}
		if (o instanceof java.util.Date d) {
			return d.toInstant().atOffset(ZoneOffset.UTC).toLocalDate();
		}
		return LocalDate.parse(o.toString());
	}
}
