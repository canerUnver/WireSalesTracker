package com.wiresales.quote;

import com.wiresales.auth.CurrentUserProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the order auto-close every day at 06:15 Istanbul time (after the quote expiry job) as the SYSTEM actor. */
@Component
class QuoteOrderAutoCloseJob {

	private static final Logger log = LoggerFactory.getLogger(QuoteOrderAutoCloseJob.class);

	private final QuoteOrderAutoCloseService autoClose;
	private final CurrentUserProvider currentUser;

	QuoteOrderAutoCloseJob(QuoteOrderAutoCloseService autoClose, CurrentUserProvider currentUser) {
		this.autoClose = autoClose;
		this.currentUser = currentUser;
	}

	@Scheduled(cron = "0 15 6 * * *", zone = "Europe/Istanbul")
	void run() {
		currentUser.runAsSystem(() -> log.info("Auto-closed {} stale orders", autoClose.closeStale()));
	}
}
