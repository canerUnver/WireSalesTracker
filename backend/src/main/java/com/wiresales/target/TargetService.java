package com.wiresales.target;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.target.TargetDtos.TargetRequest;
import com.wiresales.target.TargetDtos.TargetResponse;
import com.wiresales.trade.TradeDtos.Warning;
import com.wiresales.user.AppUser;
import com.wiresales.user.Role;
import com.wiresales.user.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Monthly targets. The manager sets them (PUT is an upsert); a rep reads own targets, the manager all. Assumption: a
 * target can be set for a REP user only (a manager has no sales target), and for any month, also in the past.
 */
@Service
public class TargetService {

	private final SalesTargetRepository targets;
	private final UserRepository users;
	private final CurrentUserProvider currentUser;
	private final BusinessClock clock;

	public TargetService(SalesTargetRepository targets, UserRepository users, CurrentUserProvider currentUser,
			BusinessClock clock) {
		this.targets = targets;
		this.users = users;
		this.currentUser = currentUser;
		this.clock = clock;
	}

	@Transactional
	public TargetResponse put(UUID repId, String month, TargetRequest r) {
		currentUser.requireManager();
		LocalDate first = parseMonth(month);
		LocalDate today = clock.today();
		// D27: a month between January of (this year - 2) and December of (this year + 1).
		if (first.getYear() < today.getYear() - 2 || first.getYear() > today.getYear() + 1) {
			throw ApiException.validation("month", "Hedef ayı " + (today.getYear() - 2) + " ile " + (today.getYear() + 1)
					+ " arasında olmalıdır.");
		}
		List<Warning> warnings = first.isBefore(today.withDayOfMonth(1))
				? List.of(new Warning("TARGET_PAST_MONTH",
						"Geçmiş bir ayın hedefini değiştiriyorsunuz; hedef gerçekleşme raporu değişecek.", null))
				: List.<Warning>of();
		AppUser rep = users.findById(repId).orElseThrow(ApiException::notFound);
		if (rep.getRole() != Role.REP) {
			throw ApiException.validation("repId", "Hedefler yalnızca satış temsilcileri için belirlenir.");
		}
		SalesTarget t = targets.findByRepIdAndMonth(repId, first)
				.orElseGet(() -> new SalesTarget(repId, first, clock.now()));
		t.tons = r.tons();
		t.valueUsd = r.valueUsd();
		t.valueEur = r.valueEur();
		t.valueTry = r.valueTry();
		t.updatedAt = clock.now();
		return response(targets.saveAndFlush(t), rep.getFullName(), warnings);
	}

	@Transactional(readOnly = true)
	public List<TargetResponse> list(Integer yearParam, UUID repId) {
		int year = yearParam == null ? clock.today().getYear() : yearParam;
		if (year < 2000 || year > 2100) {
			throw ApiException.validation("year", "Dört haneli bir yıl girin.");
		}
		boolean manager = currentUser.isManager();
		if (!manager && repId != null && !repId.equals(currentUser.id())) {
			throw ApiException.forbidden();
		}
		UUID scoped = manager ? repId : currentUser.id();
		Map<UUID, String> names = users.findAll().stream()
				.collect(Collectors.toMap(AppUser::getId, AppUser::getFullName));
		return targets.findByMonthBetween(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 1)).stream()
				.filter(t -> scoped == null || t.getRepId().equals(scoped))
				.sorted(Comparator.comparing(SalesTarget::getMonth)
						.thenComparing(t -> names.getOrDefault(t.getRepId(), "")).thenComparing(SalesTarget::getRepId))
				.map(t -> response(t, names.get(t.getRepId()), List.of())).toList();
	}

	static LocalDate parseMonth(String month) {
		try {
			return YearMonth.parse(month).atDay(1);
		}
		catch (DateTimeParseException e) {
			throw ApiException.validation("month", "yyyy-MM biçimini kullanın (örn. 2026-11).");
		}
	}

	private static TargetResponse response(SalesTarget t, String repName, List<Warning> warnings) {
		return new TargetResponse(t.getRepId(), repName, t.getMonth(), scale(t.getTons(), 3), scale(t.getValueUsd(), 2),
				scale(t.getValueEur(), 2), scale(t.getValueTry(), 2), t.getVersion(), warnings);
	}

	private static String scale(BigDecimal v, int scale) {
		return v == null ? null : v.setScale(scale, RoundingMode.HALF_UP).toPlainString();
	}
}
