
package com.java.ai.cli.routing;

import java.util.Locale;
import java.util.Objects;

public final class SearchPolicy {

    public static final String GOOGLE = "google";
    public static final String BING = "bing";
    public static final String SEARXNG = "searxng";

    private SearchPolicy() {
    }

    public static boolean supports(String engine) {
		Objects.requireNonNull(engine, "engine must not be null");

        return switch (engine.trim().toLowerCase(Locale.ROOT)) {
            case GOOGLE, BING, SEARXNG -> true;
            default -> false;
        };
    }

    public static String normalize(String engine) {
		Objects.requireNonNull(engine, "engine must not be null");

		String normalized = engine.trim().toLowerCase(Locale.ROOT);

        if (normalized.isBlank()) {
			throw new IllegalArgumentException("Search engine must not be blank");
        }

        return normalized;
    }
}
