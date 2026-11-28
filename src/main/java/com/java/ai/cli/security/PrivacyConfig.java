package com.java.ai.cli.security;

import java.util.Objects;

public record PrivacyConfig(boolean enabled, String redactionText) {

	public PrivacyConfig {
		Objects.requireNonNull(redactionText, "redactionText must not be null");

		if (redactionText.isBlank()) {
			throw new IllegalArgumentException("redactionText must not be blank");
		}

		redactionText = redactionText.trim();
	}
}