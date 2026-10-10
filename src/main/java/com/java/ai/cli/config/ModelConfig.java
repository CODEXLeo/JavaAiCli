package com.java.ai.cli.config;

import java.util.Objects;

public record ModelConfig(String defaultModel) {
	public ModelConfig {
		Objects.requireNonNull(defaultModel, "defaultModel must not be null");

		if (defaultModel.isBlank()) {
			throw new IllegalArgumentException("defaultModel must not be blank");
		}
	}
}