package com.wiresales.auth;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

	Optional<RefreshToken> findByTokenHash(String tokenHash);

	/** Revokes every still-active token of the user. Already rotated tokens keep their revokedAt and replacedById. */
	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("update RefreshToken t set t.revokedAt = :now where t.userId = :userId and t.revokedAt is null")
	int revokeAllActive(@Param("userId") UUID userId, @Param("now") Instant now);

	/** Same, but keeps the session identified by {@code keepTokenHash} (the caller's current refresh token). */
	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("""
			update RefreshToken t set t.revokedAt = :now
			where t.userId = :userId and t.revokedAt is null and t.tokenHash <> :keepTokenHash
			""")
	int revokeAllActiveExcept(@Param("userId") UUID userId, @Param("keepTokenHash") String keepTokenHash,
			@Param("now") Instant now);

	/** Daily cleanup: rows that expired or were revoked before the cutoff. */
	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("delete from RefreshToken t where t.expiresAt < :cutoff or t.revokedAt < :cutoff")
	int deleteStale(@Param("cutoff") Instant cutoff);
}
