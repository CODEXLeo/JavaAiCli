package com.java.ai.cli.config;

import java.util.Objects;

public record OpenAIConfig(
		String baseUrl,
		String model) {

	public OpenAIConfig {

		Objects.requireNonNull(
				baseUrl,
				"baseUrl must not be null");

		Objects.requireNonNull(
				model,
				"model must not be null");

		baseUrl = baseUrl.trim();
		model = model.trim();

		if (baseUrl.isBlank()) {

			throw new IllegalArgumentException(
					"baseUrl must not be blank");
		}

		if (model.isBlank()) {

			throw new IllegalArgumentException(
					"model must not be blank");
		}
	}
}