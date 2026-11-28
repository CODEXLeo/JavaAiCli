package com.java.ai.cli.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.security.SecretConfig;
import com.java.ai.cli.exception.ConfigurationException;
import com.java.ai.cli.exception.SecretException;

class SecretManagerTest {

	@Test
	void configuredEnvironmentSecretShouldBeResolved() {
		SecretConfig configuration = new SecretConfig("environment", Map.of("openai.api-key", "OPENAI_API_KEY"));
		SecretManager manager = new SecretManager(configuration, Map.of("OPENAI_API_KEY", "test-secret-value"));
		assertEquals("test-secret-value", manager.require("openai.api-key"));
	}

	@Test
	void findShouldReturnConfiguredSecret() {
		SecretConfig configuration = new SecretConfig("environment", Map.of("openai.api-key", "OPENAI_API_KEY"));
		SecretManager manager = new SecretManager(configuration, Map.of("OPENAI_API_KEY", "test-secret-value"));
		assertEquals(Optional.of("test-secret-value"), manager.find("openai.api-key"));
	}

	@Test
	void missingSecretShouldReturnEmptyOptional() {
		SecretConfig configuration = new SecretConfig("environment", Map.of("openai.api-key", "OPENAI_API_KEY"));
		SecretManager manager = new SecretManager(configuration, Map.of());
		assertEquals(Optional.empty(), manager.find("openai.api-key"));
	}

	@Test
	void missingRequiredSecretShouldFail() {
		SecretConfig configuration = new SecretConfig("environment", Map.of("openai.api-key", "OPENAI_API_KEY"));
		SecretManager manager = new SecretManager(configuration, Map.of());
		SecretException exception = assertThrows(SecretException.class, () -> manager.require("openai.api-key"));
		assertEquals("Configured secret is not available: openai.api-key", exception.getMessage());
	}

	@Test
	void unknownSecretShouldFailWithoutExposingSecretValue() {
		SecretConfig configuration = new SecretConfig("environment", Map.of());
		SecretManager manager = new SecretManager(configuration, Map.of());
		SecretException exception = assertThrows(SecretException.class, () -> manager.require("openai.api-key"));
		assertEquals("Secret is not configured: openai.api-key", exception.getMessage());
	}

	@Test
	void configuredSecretNamesShouldBeExposedWithoutValues() {
		SecretConfig configuration = new SecretConfig("environment", Map.of("openai.api-key", "OPENAI_API_KEY", "ollama-cloud.api-key", "OLLAMA_API_KEY"));
		SecretManager manager = new SecretManager(configuration, Map.of("OPENAI_API_KEY", "openai-secret", "OLLAMA_API_KEY", "ollama-secret"));
		assertEquals(Set.of("openai.api-key", "ollama-cloud.api-key"), manager.configuredSecrets());
		assertTrue(manager.isConfigured("openai.api-key"));
		assertFalse(manager.isConfigured("unknown"));
	}

	@Test
	void unsupportedProviderShouldFail() {
		SecretConfig configuration = new SecretConfig("vault", Map.of("openai.api-key", "OPENAI_API_KEY"));
		SecretManager manager = new SecretManager(configuration, Map.of("OPENAI_API_KEY", "test-secret-value"));
		ConfigurationException exception = assertThrows(ConfigurationException.class, () -> manager.require("openai.api-key"));
		assertEquals("Unsupported secret provider: vault", exception.getMessage());
	}

	@Test
	void blankSecretNameShouldBeRejected() {
		SecretManager manager = new SecretManager(new SecretConfig("environment", Map.of()), Map.of());

		assertThrows(IllegalArgumentException.class, () -> manager.find(" "));
	}
}