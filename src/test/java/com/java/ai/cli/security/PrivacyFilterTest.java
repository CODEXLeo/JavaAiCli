package com.java.ai.cli.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.security.PrivacyConfig;

class PrivacyFilterTest {

	@Test
	void secretAssignmentShouldBeRedacted() {
		PrivacyFilter filter = new PrivacyFilter();
		String result = filter.filter("api_key=super-secret-value");
		assertEquals("[REDACTED]", result);
		assertTrue(filter.containsSensitiveData("api_key=super-secret-value"));
	}

	@Test
	void passwordAssignmentShouldBeRedacted() {
		PrivacyFilter filter = new PrivacyFilter();
		String result = filter.filter("password='myPassword123'");
		assertEquals("[REDACTED]", result);
	}

	@Test
	void bearerTokenShouldBeRedacted() {
		PrivacyFilter filter = new PrivacyFilter();
		String result = filter.filter("Authorization: Bearer abc.def.ghi");
		assertEquals("Authorization: [REDACTED]", result);
	}

	@Test
	void jwtShouldBeRedacted() {
		PrivacyFilter filter = new PrivacyFilter();
		String jwt = "eyJhbGciOiJIUzI1NiJ9." + "eyJzdWIiOiIxMjMifQ." + "very-long-signature";
		String result = filter.filter("token=" + jwt);
		assertEquals("[REDACTED]", result);
	}

	@Test
	void privateKeyShouldBeRedacted() {
		PrivacyFilter filter = new PrivacyFilter();
		String value = """
				-----BEGIN PRIVATE KEY-----
				very-secret-key-material
				-----END PRIVATE KEY-----
				""";
		String result = filter.filter(value);
		assertEquals("[REDACTED]", result);
	}

	@Test
	void awsAccessKeyShouldBeRedacted() {
		PrivacyFilter filter = new PrivacyFilter();
		String result = filter.filter("AKIAIOSFODNN7EXAMPLE");

		assertEquals("[REDACTED]", result);
	}

	@Test
	void ordinaryTextShouldRemainUnchanged() {
		PrivacyFilter filter = new PrivacyFilter();
		String value = "Java Spring Boot web application";
		assertEquals(value, filter.filter(value));
		assertFalse(filter.containsSensitiveData(value));
	}

	@Test
	void disabledFilterShouldReturnOriginalValue() {
		PrivacyFilter filter = new PrivacyFilter(new PrivacyConfig(false, "[HIDDEN]"));
		String value = "password=my-secret";
		assertEquals(value, filter.filter(value));
		assertFalse(filter.containsSensitiveData(value));
	}

	@Test
	void customRedactionTextShouldBeUsed() {
		PrivacyFilter filter = new PrivacyFilter(new PrivacyConfig(true, "<secret>"));

		assertEquals("<secret>", filter.filter("token=abc123"));
	}
}