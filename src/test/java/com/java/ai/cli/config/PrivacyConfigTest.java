package com.java.ai.cli.config;

import com.java.ai.cli.security.PrivacyConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class PrivacyConfigTest {

	@Test
	void validConfigurationShouldBeAccepted() {
		PrivacyConfig configuration = new PrivacyConfig(true, "[REDACTED]");

		assertEquals(true, configuration.enabled());
		assertEquals("[REDACTED]", configuration.redactionText());
	}

	@Test
	void blankRedactionTextShouldBeRejected() {
		assertThrows(IllegalArgumentException.class, () -> new PrivacyConfig(true, " "));
	}

	@Test
	void nullRedactionTextShouldBeRejected() {

		assertThrows(NullPointerException.class, () -> new PrivacyConfig(true, null));
	}
}