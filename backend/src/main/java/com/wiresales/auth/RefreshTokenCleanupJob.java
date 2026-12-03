package com.wiresales.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Daily cleanup of old refresh token rows. Runs as the SYSTEM actor (no current user). */
@Component
class RefreshTokenCleanupJob {

	private static final Logger log = LoggerFactory.getLogger(RefreshTokenCleanupJob.class);

	private final AuthService auth;
	private final CurrentUserProvider currentUser;

	RefreshTokenCleanupJob(AuthService auth, CurrentUserProvider currentUser) {
		this.auth = auth;
		this.currentUser = currentUser;
	}

	@Scheduled(cron = "0 30 3 * * *", zone = "Europe/Istanbul")
	void run() {
		currentUser.runAsSystem(() -> log.info("Deleted {} stale refresh tokens", auth.deleteStaleTokens()));
	}
}
