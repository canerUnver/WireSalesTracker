package com.wiresales.auth;

import com.wiresales.common.ApiException;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Access tokens: HS256 JWT with claims sub (user id), role, iat, exp. The secret comes from APP_JWT_SECRET and must be
 * at least 32 bytes; the constructor fails startup otherwise. The role claim is informational only: the server always
 * reads the role from the database.
 */
@Component
public class JwtService {

	static final int MIN_SECRET_BYTES = 32;

	/** Why a token was rejected. */
	public static class InvalidTokenException extends RuntimeException {
		private final boolean expired;

		InvalidTokenException(boolean expired) {
			super(expired ? "expired" : "invalid", null, false, false);
			this.expired = expired;
		}

		public boolean isExpired() {
			return expired;
		}
	}

	private final byte[] secret;
	private final Clock clock;

	public JwtService(@Value("${app.jwt.secret:}") String secret, Clock clock) {
		byte[] bytes = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
		if (bytes.length < MIN_SECRET_BYTES) {
			throw new IllegalStateException(
					"APP_JWT_SECRET is missing or shorter than 32 bytes. Set it to a random string of at least 32 bytes.");
		}
		this.secret = bytes;
		this.clock = clock;
	}

	public String issue(UUID userId, String role, Duration lifetime) {
		Instant now = clock.instant();
		JWTClaimsSet claims = new JWTClaimsSet.Builder().subject(userId.toString()).claim("role", role)
				.issueTime(Date.from(now)).expirationTime(Date.from(now.plus(lifetime))).build();
		SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
		try {
			jwt.sign(new MACSigner(secret));
		}
		catch (JOSEException e) {
			throw new IllegalStateException("Could not sign the access token", e);
		}
		return jwt.serialize();
	}

	/** Verifies signature, algorithm and expiry and returns the user id. */
	public UUID verify(String token) {
		try {
			SignedJWT jwt = SignedJWT.parse(token);
			if (!JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm()) || !jwt.verify(new MACVerifier(secret))) {
				throw new InvalidTokenException(false);
			}
			JWTClaimsSet claims = jwt.getJWTClaimsSet();
			Date exp = claims.getExpirationTime();
			if (exp == null || claims.getSubject() == null) {
				throw new InvalidTokenException(false);
			}
			if (!exp.toInstant().isAfter(clock.instant())) {
				throw new InvalidTokenException(true);
			}
			return UUID.fromString(claims.getSubject());
		}
		catch (ParseException | JOSEException | IllegalArgumentException e) {
			throw new InvalidTokenException(false);
		}
	}

	public static ApiException toApiException(InvalidTokenException e) {
		return e.isExpired()
				? ApiException.unauthorized("TOKEN_EXPIRED", "Oturumunuzun süresi doldu. Lütfen tekrar giriş yapın.")
				: ApiException.unauthenticated();
	}
}
