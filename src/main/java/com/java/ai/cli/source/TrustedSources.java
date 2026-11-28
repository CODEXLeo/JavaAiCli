package com.java.ai.cli.source;

import com.java.ai.cli.json.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Named lists of trusted sites, read from {@value #RESOURCE}. The lists are data
 * so that trusting a new site is an edit to the resource, not to the code.
 */
public final class TrustedSources {

	public static final String RESOURCE = "trusted-sources.json";

	/** Sites whose search results rank as trusted. */
	public static final String SEARCH = "search";
	/** Sites that may establish a person's birth date. */
	public static final String BIOGRAPHY = "biography";
	/** Established tech-news and reference sites. */
	public static final String TECH_NEWS = "techNews";
	/** Sites whose match reports may establish a sports result. */
	public static final String SPORTS_RESULTS = "sportsResults";

	private static volatile Map<String, Set<String>> lists;

	private TrustedSources() {
	}

	/** The named list; empty when the resource does not define it. */
	public static Set<String> list(String name) {
		return lists().getOrDefault(name, Set.of());
	}

	/** True when the host equals an entry of the list or is a subdomain of one. */
	public static boolean hostMatches(String name, String host) {
		if (host == null || host.isBlank()) {
			return false;
		}
		String lower = host.toLowerCase(Locale.ROOT);
		return list(name).stream().anyMatch(entry -> lower.equals(entry) || lower.endsWith("." + entry));
	}

	/** True when the URL's host matches the list; false for a malformed URL. */
	public static boolean urlMatches(String name, String url) {
		try {
			return hostMatches(name, URI.create(Objects.requireNonNullElse(url, "").trim()).getHost());
		} catch (IllegalArgumentException exception) {
			return false;
		}
	}

	private static Map<String, Set<String>> lists() {
		Map<String, Set<String>> loaded = lists;
		if (loaded == null) {
			synchronized (TrustedSources.class) {
				if (lists == null) {
					lists = load();
				}
				loaded = lists;
			}
		}
		return loaded;
	}

	@SuppressWarnings("unchecked")
	static Map<String, Set<String>> parse(String json) {
		Map<String, Object> root = JsonParser.parseObject(json);
		Map<String, Set<String>> result = new LinkedHashMap<>();
		Map<String, Object> named = (Map<String, Object>) root.getOrDefault("lists", Map.of());
		for (Map.Entry<String, Object> entry : named.entrySet()) {
			Set<String> domains = new LinkedHashSet<>();
			for (Object domain : (List<Object>) entry.getValue()) {
				domains.add(((String) domain).trim().toLowerCase(Locale.ROOT));
			}
			result.put(entry.getKey(), Set.copyOf(domains));
		}
		return Map.copyOf(result);
	}

	private static Map<String, Set<String>> load() {
		try (InputStream input = TrustedSources.class.getClassLoader().getResourceAsStream(RESOURCE)) {
			if (input == null) {
				throw new IllegalStateException(RESOURCE + " not found on the classpath");
			}
			return parse(new String(input.readAllBytes(), StandardCharsets.UTF_8));
		} catch (IOException exception) {
			throw new IllegalStateException("Cannot read " + RESOURCE, exception);
		}
	}
}
