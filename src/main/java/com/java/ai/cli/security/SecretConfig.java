package com.java.ai.cli.security;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public record SecretConfig(String provider, Map<String, String> environmentVariables) {

	public SecretConfig {
		Objects.requireNonNull(provider, "provider must not be null");
		Objects.requireNonNull(environmentVariables, "environmentVariables must not be null");
		provider = provider.trim();
		if (provider.isBlank()) {
			throw new IllegalArgumentException("provider must not be blank");
		}
		LinkedHashMap<String, String> normalizedVariables = new LinkedHashMap<>();
		for (Map.Entry<String, String> entry : environmentVariables.entrySet()) {
			Objects.requireNonNull(entry.getKey(), "environmentVariables must not contain null names");
			Objects.requireNonNull(entry.getValue(), "environmentVariables must not contain null variable names");
			String secretName = entry.getKey().trim();
			String environmentVariable = entry.getValue().trim();
			if (secretName.isBlank()) {
				throw new IllegalArgumentException("environmentVariables must not contain blank secret names");
			}
			if (environmentVariable.isBlank()) {
				throw new IllegalArgumentException("environmentVariables must not contain blank environment variable names");
			}
			normalizedVariables.put(secretName, environmentVariable);
		}

		environmentVariables = Map.copyOf(normalizedVariables);
	}
}