package com.java.ai.cli.web;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;

import org.junit.jupiter.api.Test;

class UrlPolicyTest {

	@Test
	void shouldAllowHttpsUrl() {
		URI uri = UrlPolicy.validate("https://example.com/");
		assertDoesNotThrow(() -> UrlPolicy.validate(uri.toString()));
	}

	@Test
	void shouldRejectHttpOtherSchemes() {
		assertThrows(IllegalArgumentException.class, () -> UrlPolicy.validate("ftp://example.com/file"));
	}

	@Test
	void shouldRejectLocalhost() {
		assertThrows(IllegalArgumentException.class, () -> UrlPolicy.validate("http://localhost/"));
	}

	@Test
	void shouldRejectLoopbackIpv4() {
		assertThrows(IllegalArgumentException.class, () -> UrlPolicy.validate("http://127.0.0.1/"));
	}

	@Test
	void shouldRejectPrivateIpv4() {
		assertThrows(IllegalArgumentException.class, () -> UrlPolicy.validate("http://10.0.0.1/"));
		assertThrows(IllegalArgumentException.class, () -> UrlPolicy.validate("http://172.16.0.1/"));
		assertThrows(IllegalArgumentException.class, () -> UrlPolicy.validate("http://192.168.1.1/"));
	}

	@Test
	void shouldRejectLinkLocalIpv4() {
		assertThrows(IllegalArgumentException.class, () -> UrlPolicy.validate("http://169.254.1.1/"));
	}

	@Test
	void shouldRejectIpv6UniqueLocal() {

		assertThrows(IllegalArgumentException.class, () -> UrlPolicy.validate("http://[fc00::1]/"));
	}

	@Test
	void shouldRejectEmbeddedCredentials() {

		assertThrows(IllegalArgumentException.class, () -> UrlPolicy.validate("https://user:password@example.com/"));
	}
}