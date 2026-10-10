package com.java.ai.cli.config;

import java.net.URI;
import java.util.Objects;

public record SearchConfig(String defaultEngine, String googleUrl, String bingUrl, String searxngUrl, String userAgent, int timeoutSeconds, int maxResults) {

	public SearchConfig {
		Objects.requireNonNull(defaultEngine, "defaultEngine must not be null");
		Objects.requireNonNull(googleUrl, "googleUrl must not be null");
		Objects.requireNonNull(bingUrl, "bingUrl must not be null");
		Objects.requireNonNull(searxngUrl, "searxngUrl must not be null");
		Objects.requireNonNull(userAgent, "userAgent must not be null");
		if (defaultEngine.isBlank()) {
			throw new IllegalArgumentException("defaultEngine must not be blank");
		}
		validateHttpUrl(googleUrl, "googleUrl");
		validateHttpUrl(bingUrl, "bingUrl");
		validateHttpUrl(searxngUrl, "searxngUrl");
		if (userAgent.isBlank()) {
			throw new IllegalArgumentException("userAgent must not be blank");
		}
		if (timeoutSeconds < 1) {
			throw new IllegalArgumentException("timeoutSeconds must be at least 1");
		}
		if (maxResults < 1 || maxResults > 20) {
			throw new IllegalArgumentException("maxResults must be between 1 and 20");
		}
	}

	private static void validateHttpUrl(String value, String property) {
		try {
			URI uri = URI.create(value);
			String scheme = uri.getScheme();
			if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
				throw new IllegalArgumentException(property + " must use http or https");
			}
			if (uri.getHost() == null) {
				throw new IllegalArgumentException(property + " must contain a valid host");
			}

		} catch (IllegalArgumentException exception) {
			throw new IllegalArgumentException(property + " must be a valid HTTP URL", exception);
		}
	}
}