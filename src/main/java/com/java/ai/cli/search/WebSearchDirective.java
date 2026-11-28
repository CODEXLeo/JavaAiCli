package com.java.ai.cli.search;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A user's instruction to search the web ("search web", "web search", "search
 * online"), including the typos people make typing it fast. It authorises
 * research, and it is not part of what to search for.
 *
 * <p>
 * 2026-11-25: "Father of computer. web search" was answered from memory ("Ada
 * Lovelace") because only "search web" was recognised; "Rust latest version. eb
 * earch" sent "eb earch" to the search engines, which found a 2020 Rust blog post.
 * (D-45)
 */
public final class WebSearchDirective {

	private static final String WEB = "(?:web|eb|wb|wev|weeb|wbe|internet|online|google)";
	/* Common misspellings of "search", so the directive is removed from the query instead of searched for. (D-46) */
	private static final String SEARCH = "(?:search|serach|seach|searh|sarch|serch|saerch|searc|earch|srch|sreach)";

	/** The directive, matched as whole words, with an optional "the" and trailing punctuation. */
	public static final Pattern DIRECTIVE = Pattern.compile("(?i)\\b(?:(?:do\\s+(?:a\\s+)?)?" + WEB + "\\s+" + SEARCH + "|" + SEARCH + "\\s+(?:on\\s+|in\\s+)?(?:the\\s+)?" + WEB
			+ "|deep\\s+" + SEARCH + "(?:\\s+(?:the\\s+)?" + WEB + ")?|" + SEARCH + "\\s+again|look\\s+(?:it\\s+)?up\\s+online|browse\\s+the\\s+web)\\b[.!?,;:]*");

	private WebSearchDirective() {
	}

	public static boolean isPresent(String text) {
		return text != null && DIRECTIVE.matcher(text).find();
	}

	/** The text without the directive: "Rust latest version. eb earch" becomes "Rust latest version". */
	public static String strip(String text) {
		String stripped = DIRECTIVE.matcher(Objects.requireNonNullElse(text, "")).replaceAll(" ");
		return stripped.replaceAll("\\s+", " ").replaceAll("\\s+([.!?,;:])", "$1").replaceAll("[\\s.,;:]+$", "").trim();
	}
}
