package com.java.ai.cli.search.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.java.ai.cli.config.SearchConfig;
import com.java.ai.cli.exception.SearchException;
import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.search.SearchEngine;
import com.java.ai.cli.search.SearchRequest;
import com.java.ai.cli.search.SearchResponse;
import com.java.ai.cli.search.SearchResult;

/**
 * Brave Search API: GET https://api.search.brave.com/res/v1/web/search?q=...
 * with header "X-Subscription-Token: &lt;key&gt;". Results are in web.results
 * (title, url, description). "site:" operators work inside q. Brave bills per
 * request and includes monthly free credits; a card is required to sign up.
 */
public final class BraveSearchEngine implements SearchEngine {

	public static final String NAME = "brave";
	public static final String DEFAULT_ENDPOINT = "https://api.search.brave.com/res/v1/web/search";

	private final HttpSearchSupport http;
	private final String apiKey;
	private final String endpoint;

	public BraveSearchEngine(SearchConfig configuration, String apiKey) {
		this(configuration, apiKey, DEFAULT_ENDPOINT);
	}

	public BraveSearchEngine(SearchConfig configuration, String apiKey, String endpoint) {
		this.http = new HttpSearchSupport(Objects.requireNonNull(configuration, "configuration must not be null"));
		this.apiKey = Objects.requireNonNull(apiKey, "apiKey must not be null").trim();
		this.endpoint = Objects.requireNonNull(endpoint, "endpoint must not be null");
		if (this.apiKey.isBlank()) {
			throw new IllegalArgumentException("Brave Search API key must not be blank");
		}
	}

	@Override
	public String name() {
		return NAME;
	}

	@Override
	public SearchResponse search(SearchRequest request) {
		String url = HttpSearchSupport.queryUrl(endpoint, "q", request.query());
		url = HttpSearchSupport.appendParameter(url, "count", Integer.toString(Math.max(1, Math.min(20, request.maxResults()))));
		String responseBody = http.api("GET", url, Map.of("X-Subscription-Token", apiKey), null);
		return new SearchResponse(NAME, request.query(), parse(responseBody, request.maxResults()));
	}

	static List<SearchResult> parse(String responseBody, int maxResults) {
		Map<String, Object> root;
		try {
			root = JsonParser.parseObject(responseBody);
		} catch (RuntimeException exception) {
			throw new SearchException("Failed to parse Brave Search response.", exception);
		}
		List<SearchResult> results = new ArrayList<>();
		// A query with no web hits has no "web" object at all; that is an empty result, not an error.
		if (!(root.get("web") instanceof Map<?, ?> web) || !(web.get("results") instanceof List<?> rawResults)) {
			return results;
		}
		for (Object raw : rawResults) {
			if (results.size() >= maxResults) {
				break;
			}
			if (raw instanceof Map<?, ?> item) {
				String title = HttpSearchSupport.stripHtml(text(item.get("title")));
				String url = text(item.get("url"));
				if (!title.isBlank() && !url.isBlank()) {
					// Brave marks matched words with <strong> in descriptions.
					results.add(new SearchResult(title, url, HttpSearchSupport.stripHtml(text(item.get("description")))));
				}
			}
		}
		return results;
	}

	private static String text(Object value) {
		return value instanceof String string ? string.trim() : "";
	}
}
