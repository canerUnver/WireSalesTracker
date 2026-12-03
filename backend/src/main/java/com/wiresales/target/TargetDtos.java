package com.wiresales.target;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public final class TargetDtos {

	private TargetDtos() {
	}

	/** Tons are required; a value target is optional per currency (null = no value target in that currency). */
	public record TargetRequest(
			@NotNull @DecimalMin("0") BigDecimal tons,
			@DecimalMin("0") BigDecimal valueUsd,
			@DecimalMin("0") BigDecimal valueEur,
			@DecimalMin("0") BigDecimal valueTry) {
	}

	/** Amounts are strings. */
	public record TargetResponse(UUID repId, String repName, LocalDate month, String tons, String valueUsd,
			String valueEur, String valueTry, int version,
			java.util.List<com.wiresales.trade.TradeDtos.Warning> warnings) {
	}
}
