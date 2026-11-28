package com.java.ai.cli.config;

import com.java.ai.cli.security.SecretConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;

import org.junit.jupiter.api.Test;

class SecretConfigTest {

	@Test
	void validConfigurationShouldBeAccepted() {
		SecretConfig configuration = new SecretConfig("environment", Map.of("openai.api-key", "OPENAI_API_KEY"));
		assertEquals("environment", configuration.provider());
		assertEquals("OPENAI_API_KEY", configuration.environmentVariables().get("openai.api-key"));
	}

	@Test
	void blankProviderShouldBeRejected() {
		assertThrows(IllegalArgumentException.class, () -> new SecretConfig(" ", Map.of()));
	}

	@Test
	void blankSecretNameShouldBeRejected() {
		assertThrows(IllegalArgumentException.class, () -> new SecretConfig("environment", Map.of(" ", "OPENAI_API_KEY")));
	}

	@Test
	void blankEnvironmentVariableShouldBeRejected() {

		assertThrows(IllegalArgumentException.class, () -> new SecretConfig("environment", Map.of("openai.api-key", " ")));
	}

	@Test
	void applicationConfigurationShouldExposeSecretMappings() {
		SecretConfig configuration = new Configuration().secret();
		assertEquals("environment", configuration.provider());
		assertEquals("OPENAI_API_KEY", configuration.environmentVariables().get("openai.api-key"));

		assertEquals("OLLAMA_API_KEY", configuration.environmentVariables().get("ollama-cloud.api-key"));
	}
}