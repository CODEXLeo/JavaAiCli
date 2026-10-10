package com.java.ai.cli.security;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import com.java.ai.cli.config.Configuration;
import com.java.ai.cli.config.SecretConfig;
import com.java.ai.cli.exception.ConfigurationException;
import com.java.ai.cli.exception.SecretException;

import io.github.cdimascio.dotenv.Dotenv;
import io.github.cdimascio.dotenv.DotenvEntry;

public final class SecretManager {

	public static final String ENVIRONMENT_PROVIDER = "environment";
	private final SecretConfig configuration;
	private final Map<String, String> environment;

	/**
	 * Loads secrets from the process environment and the project .env file.
	 */
	public SecretManager() {
		this(new Configuration().secret(), loadEnvironment());
	}

	/**
	 * Creates a secret manager using the supplied configuration.
	 */
	public SecretManager(SecretConfig configuration) {
		this(configuration, loadEnvironment());
	}

	/**
	 * Creates a secret manager using the application's secret configuration.
	 */
	public SecretManager(Configuration configuration) {
		this(Objects.requireNonNull(configuration, "configuration must not be null").secret(), loadEnvironment());
	}

	/**
	 * Creates a secret manager with an explicitly supplied environment.
	 *
	 * Useful for deterministic unit tests without reading real secrets.
	 */
	public SecretManager(SecretConfig configuration, Map<String, String> environment) {
		this.configuration = Objects.requireNonNull(configuration, "configuration must not be null");
		Objects.requireNonNull(environment, "environment must not be null");
		this.environment = Map.copyOf(new LinkedHashMap<>(environment));
	}

	/**
	 * Loads .env values first, then overlays the process environment. Actual
	 * environment variables therefore take precedence.
	 */
	private static Map<String, String> loadEnvironment() {
		Map<String, String> values = new LinkedHashMap<>();
		Dotenv dotenv = Dotenv.configure().directory(System.getProperty("user.dir")).ignoreIfMissing().load();
		for (DotenvEntry entry : dotenv.entries()) {
			values.put(entry.getKey(), entry.getValue());
		}
		values.putAll(System.getenv());
		return Map.copyOf(values);
	}

	/**
	 * Finds a configured secret without throwing when its value is absent.
	 */
	public Optional<String> find(String secretName) {
		String normalizedName = normalizeSecretName(secretName);
		validateProvider();
		String environmentVariable = configuration.environmentVariables().get(normalizedName);
		if (environmentVariable == null) {
			return Optional.empty();
		}
		String value = environment.get(environmentVariable);
		if (value == null || value.isBlank()) {
			return Optional.empty();
		}
		return Optional.of(value);
	}

	/**
	 * Returns a configured secret or throws a safe error without exposing it.
	 */
	public String require(String secretName) {
		String normalizedName = normalizeSecretName(secretName);
		validateProvider();
		String environmentVariable = configuration.environmentVariables().get(normalizedName);
		if (environmentVariable == null) {
			throw new SecretException("Secret is not configured: " + normalizedName);
		}
		String value = environment.get(environmentVariable);
		if (value == null || value.isBlank()) {
			throw new SecretException("Configured secret is not available: " + normalizedName);
		}
		return value;
	}

	/**
	 * Checks whether a secret name exists in the configuration. This does not
	 * guarantee that its value is available.
	 */
	public boolean isConfigured(String secretName) {
		String normalizedName = normalizeSecretName(secretName);
		return configuration.environmentVariables().containsKey(normalizedName);
	}

	/**
	 * Returns configured secret names, never their values.
	 */
	public Set<String> configuredSecrets() {
		return configuration.environmentVariables().keySet();
	}

	public String provider() {
		return configuration.provider();
	}

	private void validateProvider() {
		if (!ENVIRONMENT_PROVIDER.equalsIgnoreCase(configuration.provider())) {
			throw new ConfigurationException("Unsupported secret provider: " + configuration.provider());
		}
	}

	private String normalizeSecretName(String secretName) {
		Objects.requireNonNull(secretName, "secretName must not be null");
		String normalizedName = secretName.trim();
		if (normalizedName.isBlank()) {
			throw new IllegalArgumentException("secretName must not be blank");
		}
		return normalizedName;
	}
}
