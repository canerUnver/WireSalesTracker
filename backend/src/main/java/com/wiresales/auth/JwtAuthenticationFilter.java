package com.wiresales.auth;

import com.wiresales.common.ApiException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Turns a Bearer access token into a {@link CurrentUser}. The user (role, active, mustChangePassword) always comes from
 * the database/cache, never from the token. A bad token does not stop the request here: the reason is stored as a request
 * attribute and the authentication entry point answers 401 with the right code. Created by SecurityConfig, not a bean,
 * so the servlet container does not register it a second time.
 */
class JwtAuthenticationFilter extends OncePerRequestFilter {

	static final String ERROR_ATTRIBUTE = JwtAuthenticationFilter.class.getName() + ".error";

	private static final Set<String> PUBLIC_AUTH_PATHS = Set.of("/api/auth/login", "/api/auth/refresh",
			"/api/auth/logout");

	private final JwtService jwt;
	private final CurrentUserCache cache;
	private final ErrorWriter errors;

	JwtAuthenticationFilter(JwtService jwt, CurrentUserCache cache, ErrorWriter errors) {
		this.jwt = jwt;
		this.cache = cache;
		this.errors = errors;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return PUBLIC_AUTH_PATHS.contains(path(request));
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String header = request.getHeader("Authorization");
		if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
			chain.doFilter(request, response);
			return;
		}
		CurrentUser user;
		try {
			UUID userId = jwt.verify(header.substring(7).trim());
			user = cache.load(userId).orElseThrow(ApiException::unauthenticated);
			if (!user.active()) {
				throw ApiException.unauthorized("ACCOUNT_DISABLED", "Hesabınız devre dışı. Lütfen yöneticinizle görüşün.");
			}
		}
		catch (JwtService.InvalidTokenException e) {
			request.setAttribute(ERROR_ATTRIBUTE, JwtService.toApiException(e));
			chain.doFilter(request, response);
			return;
		}
		catch (ApiException e) {
			request.setAttribute(ERROR_ATTRIBUTE, e);
			chain.doFilter(request, response);
			return;
		}

		if (user.mustChangePassword() && !allowedWhileMustChange(request)) {
			errors.write(response, new ApiException(HttpStatus.FORBIDDEN, "PASSWORD_CHANGE_REQUIRED",
					"Önce şifrenizi değiştirmeniz gerekiyor."));
			return;
		}
		var authentication = new UsernamePasswordAuthenticationToken(user, null,
				List.of(new SimpleGrantedAuthority("ROLE_" + user.role().name())));
		SecurityContextHolder.getContext().setAuthentication(authentication);
		chain.doFilter(request, response);
	}

	/** Request path without the context path (getServletPath is empty in some setups, e.g. MockMvc). */
	private static String path(HttpServletRequest request) {
		String uri = request.getRequestURI();
		String context = request.getContextPath();
		return context != null && !context.isEmpty() && uri.startsWith(context) ? uri.substring(context.length()) : uri;
	}

	/** While mustChangePassword is true only these calls work. */
	private static boolean allowedWhileMustChange(HttpServletRequest request) {
		String path = path(request);
		String method = request.getMethod();
		return ("GET".equals(method) && path.equals("/api/me"))
				|| ("POST".equals(method) && (path.equals("/api/me/password") || path.equals("/api/auth/refresh")
						|| path.equals("/api/auth/logout")));
	}
}
