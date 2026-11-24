package com.java.ai.cli.search.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import com.java.ai.cli.config.SearchConfig;
import com.java.ai.cli.exception.SearchException;
import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.search.SearchEngine;
import com.java.ai.cli.search.SearchRequest;
import com.java.ai.cli.search.SearchResponse;
import com.java.ai.cli.search.SearchResult;

/**
 * Tavily Search API (https://docs.tavily.com): POST https://api.tavily.com/search
 * with "Authorization: Bearer &lt;key&gt;". Free plan: 1,000 credits a month, no
 * card; a basic search costs 1 credit.
 *
 * <p>
 * Unlike scraping google.com or bing.com, an API returns structured results
 * and is not answered with a challenge page. "site:" operators in the query are
 * sent as include_domains, which Tavily supports as a separate parameter.
 */
public final class TavilySearchEngine implements SearchEngine {

	public static final String NAME = "tavily";
	public static final String DEFAULT_ENDPOINT = "https://api.tavily.com/search";

	private final HttpSearchSupport http;
	private final String apiKey;
	private final String endpoint;

	public TavilySearchEngine(SearchConfig configuration, String apiKey) {
		this(configuration, apiKey, DEFAULT_ENDPOINT);
	}

	public TavilySearchEngine(SearchConfig configuration, String apiKey, String endpoint) {
		this.http = new HttpSearchSupport(Objects.requireNonNull(configuration, "configuration must not be null"));
		this.apiKey = Objects.requireNonNull(apiKey, "apiKey must not be null").trim();
		this.endpoint = Objects.requireNonNull(endpoint, "endpoint must not be null");
		if (this.apiKey.isBlank()) {
			throw new IllegalArgumentException("Tavily API key must not be blank");
		}
	}

	@Override
	public String name() {
		return NAME;
	}

	@Override
	public SearchResponse search(SearchRequest request) {
		SearchApiQuery query = SearchApiQuery.parse(request.query());
		StringBuilder body = new StringBuilder("{");
		body.append("\"query\":").append(SearchApiQuery.json(query.text()));
		body.append(",\"max_results\":").append(Math.max(1, Math.min(20, request.maxResults())));
		body.append(",\"search_depth\":\"basic\",\"topic\":\"general\"");
		// Tavily's own extracted text of each result page. Used by web_fetch only when the
		// app's fetch of the same URL has no readable text (pages built by JavaScript).
		body.append(",\"include_raw_content\":\"text\"");
		if (!query.domains().isEmpty()) {
			body.append(",\"include_domains\":[").append(query.domains().stream().map(SearchApiQuery::json).collect(Collectors.joining(","))).append(']');
		}
		body.append('}');
		String responseBody = http.api("POST", endpoint, Map.of("Authorization", "Bearer " + apiKey), body.toString());
		return new SearchResponse(NAME, request.query(), parse(responseBody, request.maxResults()));
	}

	static List<SearchResult> parse(String responseBody, int maxResults) {
		Map<String, Object> root;
		try {
			root = JsonParser.parseObject(responseBody);
		} catch (RuntimeException exception) {
			throw new SearchException("Failed to parse Tavily response.", exception);
		}
		if (!(root.get("results") instanceof List<?> rawResults)) {
			throw new SearchException("Tavily response does not contain a results array.");
		}
		List<SearchResult> results = new ArrayList<>();
		for (Object raw : rawResults) {
			if (results.size() >= maxResults) {
				break;
			}
			if (raw instanceof Map<?, ?> item) {
				String title = text(item.get("title"));
				String url = text(item.get("url"));
				if (!title.isBlank() && !url.isBlank()) {
					results.add(new SearchResult(title, url, text(item.get("content"))));
					com.java.ai.cli.search.ExtractedPageText.put(url, title, text(item.get("raw_content")), "Tavily");
				}
			}
		}
		return results;
	}

	private static String text(Object value) {
		return value instanceof String string ? string.trim() : "";
	}
}
