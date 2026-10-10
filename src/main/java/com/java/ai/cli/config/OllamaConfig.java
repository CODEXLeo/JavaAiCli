package com.java.ai.cli.config;

import java.util.Objects;

public record OllamaConfig(String localBaseUrl, String localModel) {
	public OllamaConfig {
		Objects.requireNonNull(localBaseUrl, "localBaseUrl must not be null");
		Objects.requireNonNull(localModel, "localModel must not be null");
		if (localBaseUrl.isBlank()) {
			throw new IllegalArgumentException("localBaseUrl must not be blank");
		}

		if (localModel.isBlank()) {
			throw new IllegalArgumentException("localModel must not be blank");
		}
	}
}