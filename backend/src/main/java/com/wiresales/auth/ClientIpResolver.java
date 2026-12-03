package com.wiresales.auth;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;

/**
 * Client IP for rate limiting. It is the TCP remote address, unless the request comes from a configured trusted proxy
 * (APP_TRUSTED_PROXIES: IPs or CIDRs, empty by default). Only then is X-Forwarded-For read, taking the right-most
 * address that is not itself a trusted proxy. From any other source the header is ignored.
 */
@Component
public class ClientIpResolver {

	/** Only literal IPv4/IPv6 text reaches the matcher, so it never triggers a DNS lookup. */
	private static final Pattern IP_LITERAL = Pattern.compile("[0-9a-fA-F:.]+");

	private final List<IpAddressMatcher> trusted;

	public ClientIpResolver(@Value("${app.security.trusted-proxies:}") String trustedProxies) {
		this.trusted = trustedProxies == null || trustedProxies.isBlank() ? List.of()
				: Arrays.stream(trustedProxies.split(",")).map(String::trim).filter(s -> !s.isEmpty())
						.map(IpAddressMatcher::new).toList();
	}

	public String resolve(HttpServletRequest request) {
		String remote = request.getRemoteAddr();
		if (trusted.isEmpty() || !isTrusted(remote)) {
			return remote;
		}
		String header = String.join(",", Collections.list(request.getHeaders("X-Forwarded-For")));
		if (header.isBlank()) {
			return remote;
		}
		String[] hops = header.split(",");
		for (int i = hops.length - 1; i >= 0; i--) {
			String hop = hops[i].trim();
			if (!hop.isEmpty() && !isTrusted(hop)) {
				return hop;
			}
		}
		return hops[0].trim();
	}

	private boolean isTrusted(String address) {
		if (address == null || !IP_LITERAL.matcher(address).matches()) {
			return false;
		}
		try {
			return trusted.stream().anyMatch(m -> m.matches(address));
		}
		catch (IllegalArgumentException e) {
			return false;
		}
	}
}
