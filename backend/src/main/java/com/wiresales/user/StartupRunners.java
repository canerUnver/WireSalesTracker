package com.wiresales.user;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

/** Startup hooks: manager recovery (runs first and exits), first-manager bootstrap, dev seed users. */
@Configuration
class StartupRunners {

	/**
	 * One-shot recovery: {@code --recover-manager=<email>} or APP_RECOVER_MANAGER_EMAIL. Prints the temporary password
	 * once to the console (System.out, not the logger) and exits the process. The web server is briefly up while this
	 * runs; the command is meant to run on the server where the backend is stopped.
	 */
	@Bean
	@Order(Ordered.HIGHEST_PRECEDENCE)
	ApplicationRunner managerRecoveryRunner(UserBootstrapService service, ApplicationContext context,
			@Value("${app.recover-manager-email:}") String envEmail) {
		return args -> {
			String email = recoveryEmail(args, envEmail);
			if (email == null || email.isBlank()) {
				return;
			}
			int exitCode;
			var temporary = service.recoverManager(email);
			if (temporary.isPresent()) {
				System.out.println("Manager recovery done for " + email.trim());
				System.out.println("Temporary password (shown once, the user must change it at login): " + temporary.get());
				exitCode = 0;
			}
			else {
				System.err.println("Manager recovery failed: no user with email " + email.trim() + ". Nothing was changed.");
				exitCode = 1;
			}
			System.exit(SpringApplication.exit(context, () -> exitCode));
		};
	}

	@Bean
	@Order(10)
	ApplicationRunner bootstrapRunner(UserBootstrapService service,
			@Value("${app.bootstrap.email:}") String email, @Value("${app.bootstrap.name:}") String name,
			@Value("${app.bootstrap.password:}") String password) {
		return args -> service.bootstrapIfEmpty(email, name, password);
	}

	@Bean
	@Order(20)
	@Profile("dev")
	ApplicationRunner devSeedRunner(UserBootstrapService service) {
		return args -> service.seedDevUsers().forEach((email, password) -> System.out
				.println("Dev seed user " + email + " password: " + password));
	}

	private static String recoveryEmail(ApplicationArguments args, String envEmail) {
		List<String> values = args.getOptionValues("recover-manager");
		return values != null && !values.isEmpty() ? values.get(0) : envEmail;
	}
}
