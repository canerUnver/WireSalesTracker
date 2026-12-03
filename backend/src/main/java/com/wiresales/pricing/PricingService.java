package com.wiresales.pricing;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.cache.CacheNames;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.pricing.PricingDtos.BaseRequest;
import com.wiresales.pricing.PricingDtos.BaseResponse;
import com.wiresales.pricing.PricingDtos.ExtraRequest;
import com.wiresales.pricing.PricingDtos.ExtraResponse;
import com.wiresales.trade.TradeDtos.Warning;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manager CRUD of the price list (base prices and extras); everyone may read. Every write evicts the cached price list
 * snapshot (see {@link PriceListCache}) after the transaction commits.
 */
@Service
public class PricingService {

	private static final BigDecimal MAX_AMOUNT = new BigDecimal("10000000");

	private final PriceBaseRepository bases;
	private final PriceExtraRepository extras;
	private final CurrentUserProvider currentUser;
	private final BusinessClock clock;

	public PricingService(PriceBaseRepository bases, PriceExtraRepository extras, CurrentUserProvider currentUser,
			BusinessClock clock) {
		this.bases = bases;
		this.extras = extras;
		this.currentUser = currentUser;
		this.clock = clock;
	}

	// ------------------------------------------------------------------ base prices

	/** All rows, history included; {@code current} marks the row in force today for its category and currency. */
	@Transactional(readOnly = true)
	public List<BaseResponse> listBases() {
		LocalDate today = clock.today();
		List<PriceBase> all = bases.findAllByOrderByProductCategoryAscCurrencyAscValidFromDesc();
		Set<String> seen = new HashSet<>();
		return all.stream().map(b -> {
			boolean current = !b.validFrom.isAfter(today) && seen.add(b.productCategory + "|" + b.currency);
			return baseResponse(b, current, List.of());
		}).toList();
	}

	@Transactional
	@CacheEvict(cacheNames = CacheNames.PRICE_LIST, key = CacheNames.ALL)
	public BaseResponse createBase(BaseRequest r) {
		currentUser.requireManager();
		PriceBase b = new PriceBase(clock.now());
		applyBase(b, r);
		return save(b);
	}

	@Transactional
	@CacheEvict(cacheNames = CacheNames.PRICE_LIST, key = CacheNames.ALL)
	public BaseResponse updateBase(UUID id, BaseRequest r) {
		currentUser.requireManager();
		PriceBase b = bases.findById(id).orElseThrow(ApiException::notFound);
		applyBase(b, r);
		b.updatedAt = clock.now();
		return save(b);
	}

	@Transactional
	@CacheEvict(cacheNames = CacheNames.PRICE_LIST, key = CacheNames.ALL)
	public void deleteBase(UUID id) {
		currentUser.requireManager();
		bases.delete(bases.findById(id).orElseThrow(ApiException::notFound));
	}

	private BaseResponse save(PriceBase b) {
		try {
			return baseResponse(bases.saveAndFlush(b), false, warnings(b.validFrom));
		}
		catch (org.springframework.dao.DataIntegrityViolationException e) {
			throw ApiException.conflict("DUPLICATE_PRICE", "Bu kategori ve para birimi için aynı tarihte başlayan bir baz fiyat zaten var.");
		}
	}

	private void applyBase(PriceBase b, BaseRequest r) {
		checkAmount("basePricePerTon", r.basePricePerTon(), false);
		b.productCategory = r.productCategory();
		b.currency = r.currency();
		b.basePricePerTon = r.basePricePerTon().setScale(2);
		b.validFrom = validFrom(r.validFrom());
	}

	// ----------------------------------------------------------------------- extras

	@Transactional(readOnly = true)
	public List<ExtraResponse> listExtras() {
		return extras.findAllByOrderByValidFromDescTypeAscIdAsc().stream().map(e -> extraResponse(e, List.of())).toList();
	}

	@Transactional
	@CacheEvict(cacheNames = CacheNames.PRICE_LIST, key = CacheNames.ALL)
	public ExtraResponse createExtra(ExtraRequest r) {
		currentUser.requireManager();
		PriceExtra e = new PriceExtra(clock.now());
		applyExtra(e, r);
		return extraResponse(extras.saveAndFlush(e), warnings(e.validFrom));
	}

	@Transactional
	@CacheEvict(cacheNames = CacheNames.PRICE_LIST, key = CacheNames.ALL)
	public ExtraResponse updateExtra(UUID id, ExtraRequest r) {
		currentUser.requireManager();
		PriceExtra e = extras.findById(id).orElseThrow(ApiException::notFound);
		applyExtra(e, r);
		e.updatedAt = clock.now();
		return extraResponse(extras.saveAndFlush(e), warnings(e.validFrom));
	}

	@Transactional
	@CacheEvict(cacheNames = CacheNames.PRICE_LIST, key = CacheNames.ALL)
	public void deleteExtra(UUID id) {
		currentUser.requireManager();
		extras.delete(extras.findById(id).orElseThrow(ApiException::notFound));
	}

	private void applyExtra(PriceExtra e, ExtraRequest r) {
		checkAmount("amountPerTon", r.amountPerTon(), true);
		if (r.diameterMinMm() != null && r.diameterMaxMm() != null && r.diameterMinMm().compareTo(r.diameterMaxMm()) > 0) {
			throw ApiException.validation("diameterMinMm", "En büyük çaptan büyük olamaz.");
		}
		if (r.zincGsmMin() != null && r.zincGsmMax() != null && r.zincGsmMin() > r.zincGsmMax()) {
			throw ApiException.validation("zincGsmMin", "En büyük çinko değerinden büyük olamaz.");
		}
		if (r.maxTons() != null && r.maxTons().signum() <= 0) {
			throw ApiException.validation("maxTons", "0'dan büyük olmalıdır.");
		}
		e.productCategory = r.productCategory();
		e.currency = r.currency();
		e.type = r.type();
		e.diameterMinMm = scale(r.diameterMinMm(), 2);
		e.diameterMaxMm = scale(r.diameterMaxMm(), 2);
		e.coating = r.coating();
		e.zincGsmMin = r.zincGsmMin();
		e.zincGsmMax = r.zincGsmMax();
		e.maxTons = scale(r.maxTons(), 3);
		e.amountPerTon = r.amountPerTon().setScale(2);
		e.validFrom = validFrom(r.validFrom());
		if (r.active() != null) {
			e.active = r.active();
		}
	}

	// --------------------------------------------------------------------- helpers

	/** D28: defaults to today; at most 365 days ahead. A past date is allowed (correction) but warned about. */
	private LocalDate validFrom(LocalDate requested) {
		LocalDate today = clock.today();
		if (requested != null && requested.isAfter(today.plusDays(365))) {
			throw ApiException.validation("validFrom", "En fazla 1 yıl sonrası olabilir.");
		}
		return requested != null ? requested : today;
	}

	private List<Warning> warnings(LocalDate validFrom) {
		return validFrom.isBefore(clock.today())
				? List.of(new Warning("PRICE_BACKDATED",
						"Geçmiş tarihli fiyat; gönderilmiş tekliflerin fiyat kontrolü değişmez, yalnızca raporlar etkilenir.", null))
				: List.of();
	}

	private static void checkAmount(String field, BigDecimal amount, boolean signed) {
		if (!signed && amount.signum() <= 0) {
			throw ApiException.validation(field, "0'dan büyük olmalıdır.");
		}
		if (amount.abs().compareTo(MAX_AMOUNT) > 0 || amount.stripTrailingZeros().scale() > 2) {
			throw ApiException.validation(field, "En fazla 2 ondalık basamak olabilir ve 10.000.000'dan küçük olmalıdır.");
		}
	}

	private static BigDecimal scale(BigDecimal v, int scale) {
		return v == null ? null : v.setScale(scale, java.math.RoundingMode.HALF_UP);
	}

	private static BaseResponse baseResponse(PriceBase b, boolean current, List<Warning> warnings) {
		return new BaseResponse(b.id, b.productCategory, b.currency, b.basePricePerTon.toPlainString(), b.validFrom, current,
				b.updatedAt, warnings);
	}

	private static ExtraResponse extraResponse(PriceExtra e, List<Warning> warnings) {
		return new ExtraResponse(e.id, e.productCategory, e.currency, e.type, str(e.diameterMinMm), str(e.diameterMaxMm),
				e.coating, e.zincGsmMin, e.zincGsmMax, str(e.maxTons), e.amountPerTon.toPlainString(), e.validFrom, e.active,
				e.updatedAt, warnings);
	}

	private static String str(BigDecimal v) {
		return v == null ? null : v.toPlainString();
	}
}
