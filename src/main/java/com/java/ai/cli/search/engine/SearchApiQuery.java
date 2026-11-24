package com.java.ai.cli.search.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits "site:python.org/downloads latest Python release" into the domains
 * ("python.org") and the remaining words, for search APIs that take domains as
 * a separate parameter (Tavily's include_domains) instead of a site: operator.
 */
record SearchApiQuery(String text, List<String> domains) {

	private static final Pattern SITE = Pattern.compile("(?i)(?<![\\p{L}\\p{N}])site:(\\S+)");

	SearchApiQuery {
		domains = List.copyOf(domains);
	}

	static SearchApiQuery parse(String query) {
		String value = query == null ? "" : query;
		List<String> domains = new ArrayList<>();
		List<String> pathWords = new ArrayList<>();
		Matcher matcher = SITE.matcher(value);
		while (matcher.find()) {
			String target = matcher.group(1).replaceFirst("(?i)^https?://", "");
			int slash = target.indexOf('/');
			String host = (slash < 0 ? target : target.substring(0, slash)).toLowerCase(Locale.ROOT);
			if (!host.isBlank() && !domains.contains(host)) {
				domains.add(host);
			}
			if (slash >= 0) {
				// Keep the path's words ("downloads", "maven-metadata") as search terms.
				for (String word : target.substring(slash + 1).split("[/._-]+")) {
					if (word.length() > 2) {
						pathWords.add(word);
					}
				}
			}
		}
		String text = SITE.matcher(value).replaceAll(" ").replaceAll("\\s+", " ").trim();
		if (text.isBlank()) {
			text = String.join(" ", pathWords).trim();
		}
		if (text.isBlank()) {
			text = String.join(" ", domains);
		}
		return new SearchApiQuery(text, domains);
	}

	/** JSON string literal for a request body. */
	static String json(String value) {
		StringBuilder out = new StringBuilder("\"");
		for (char c : (value == null ? "" : value).toCharArray()) {
			switch (c) {
			case '"' -> out.append("\\\"");
			case '\\' -> out.append("\\\\");
			case '\n' -> out.append("\\n");
			case '\r' -> out.append("\\r");
			case '\t' -> out.append("\\t");
			default -> {
				if (c < 0x20) {
					out.append(String.format("\\u%04x", (int) c));
				} else {
					out.append(c);
				}
			}
			}
		}
		return out.append('"').toString();
	}
}
