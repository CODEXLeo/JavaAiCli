package com.java.ai.cli.config;

import java.util.Objects;

public record WebFetchConfig(String userAgent, int timeoutSeconds, int maxResponseBytes, int maxExtractedCharacters, int maxRedirects) {

	public WebFetchConfig {
		Objects.requireNonNull(userAgent, "userAgent must not be null");
		if (userAgent.isBlank()) {
			throw new IllegalArgumentException("userAgent must not be blank");
		}
		if (timeoutSeconds < 1) {
			throw new IllegalArgumentException("timeoutSeconds must be at least 1");
		}
		if (maxResponseBytes < 1) {
			throw new IllegalArgumentException("maxResponseBytes must be at least 1");
		}

		if (maxExtractedCharacters < 1) {
			throw new IllegalArgumentException("maxExtractedCharacters must be at least 1");
		}

		if (maxRedirects < 0) {
			throw new IllegalArgumentException("maxRedirects must not be negative");
		}
	}
}