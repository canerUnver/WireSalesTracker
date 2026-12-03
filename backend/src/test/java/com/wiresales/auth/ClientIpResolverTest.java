package com.wiresales.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientIpResolverTest {

	private MockHttpServletRequest request(String remote, String... forwardedFor) {
		MockHttpServletRequest r = new MockHttpServletRequest();
		r.setRemoteAddr(remote);
		for (String v : forwardedFor) {
			r.addHeader("X-Forwarded-For", v);
		}
		return r;
	}

	@Test
	void ignoresForwardedForWhenNoProxyIsTrusted() {
		ClientIpResolver resolver = new ClientIpResolver("");
		assertThat(resolver.resolve(request("9.9.9.9", "1.2.3.4"))).isEqualTo("9.9.9.9");
	}

	@Test
	void ignoresForwardedForFromAnUntrustedSource() {
		ClientIpResolver resolver = new ClientIpResolver("10.0.0.0/8");
		assertThat(resolver.resolve(request("9.9.9.9", "1.2.3.4"))).isEqualTo("9.9.9.9");
	}

	@Test
	void usesTheRightMostAddressThatIsNotATrustedProxy() {
		ClientIpResolver resolver = new ClientIpResolver("10.0.0.0/8, 192.168.1.5");
		// A client may prepend fake entries; the proxies append the real one on the right.
		assertThat(resolver.resolve(request("10.1.1.1", "6.6.6.6, 203.0.113.7, 192.168.1.5"))).isEqualTo("203.0.113.7");
		assertThat(resolver.resolve(request("10.1.1.1", "6.6.6.6", "203.0.113.8, 10.2.2.2"))).isEqualTo("203.0.113.8");
	}

	@Test
	void fallsBackToTheRemoteAddressWithoutAHeaderOrWithGarbage() {
		ClientIpResolver resolver = new ClientIpResolver("10.0.0.1");
		assertThat(resolver.resolve(request("10.0.0.1"))).isEqualTo("10.0.0.1");
		assertThat(resolver.resolve(request("10.0.0.1", "not-an-ip.example.com"))).isEqualTo("not-an-ip.example.com");
	}
}
