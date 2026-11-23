package com.java.ai.cli.version;

import java.util.List;
import java.util.Objects;

/**
 * The product a question is about.
 *
 * @param profile     the registered profile, or null for a product without one
 *                    (handled by the generic rules)
 * @param productName the subject phrase from the question ("spring boot",
 *                    "pandas", "windows terminal"); empty when the question
 *                    names no product
 */
public record VersionSubject(VersionProfile profile, String productName) {

	public static final VersionSubject NONE = new VersionSubject(null, "");

	public VersionSubject {
		productName = Objects.requireNonNullElse(productName, "").trim();
	}

	public boolean isKnown() {
		return profile != null;
	}

	public boolean is(String profileId) {
		return profile != null && profile.is(profileId);
	}

	/** Alphanumeric tokens of the product name, for generic matching. */
	public List<String> productTokens() {
		if (productName.isBlank()) {
			return List.of();
		}
		return java.util.Arrays.stream(productName.toLowerCase(java.util.Locale.ROOT).split("[^\\p{L}\\p{N}+#]+")).filter(token -> !token.isBlank()).distinct().toList();
	}
}
