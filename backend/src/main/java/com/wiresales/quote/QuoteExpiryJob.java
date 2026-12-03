package com.wiresales.quote;

import com.wiresales.auth.CurrentUserProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the auto-expiry every day at 06:00 Istanbul time as the SYSTEM actor. */
@Component
class QuoteExpiryJob {

	private static final Logger log = LoggerFactory.getLogger(QuoteExpiryJob.class);

	private final QuoteExpiryService expiry;
	private final CurrentUserProvider currentUser;

	QuoteExpiryJob(QuoteExpiryService expiry, CurrentUserProvider currentUser) {
		this.expiry = expiry;
		this.currentUser = currentUser;
	}

	@Scheduled(cron = "0 0 6 * * *", zone = "Europe/Istanbul")
	void run() {
		currentUser.runAsSystem(() -> log.info("Auto-expired {} quotes", expiry.expireOverdue()));
	}
}
