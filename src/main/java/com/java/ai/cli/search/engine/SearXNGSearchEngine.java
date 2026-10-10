package com.java.ai.cli.search.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.java.ai.cli.config.SearchConfig;
import com.java.ai.cli.exception.SearchException;
import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.search.SearchEngine;
import com.java.ai.cli.search.SearchRequest;
import com.java.ai.cli.search.SearchResponse;
import com.java.ai.cli.search.SearchResult;

public final class SearXNGSearchEngine implements SearchEngine {

	private final SearchConfig configuration;
	private final HttpSearchSupport http;

	public SearXNGSearchEngine(SearchConfig configuration) {
		this.configuration = configuration;
		this.http = new HttpSearchSupport(configuration);
	}

	@Override
	public String name() {
		return "searxng";
	}

	@Override
	public SearchResponse search(SearchRequest request) {
		String url = HttpSearchSupport.queryUrl(configuration.searxngUrl(), "q", request.query());
		url = HttpSearchSupport.appendParameter(url, "format", "json");
		String responseBody = http.get(url);
		Map<String, Object> root;

		try {
			root = JsonParser.parseObject(responseBody);
		} catch (RuntimeException exception) {
			throw new SearchException("Failed to parse SearXNG response.", exception);
		}
		Object resultsValue = root.get("results");
		if (!(resultsValue instanceof List<?> rawResults)) {
			throw new SearchException("SearXNG response does not contain " + "a valid results array.");
		}
		List<SearchResult> results = new ArrayList<>();
		for (Object rawResult : rawResults) {
			if (results.size() >= request.maxResults()) {
				break;
			}

			if (!(rawResult instanceof Map<?, ?> rawMap)) {
				continue;
			}
			String title = stringValue(rawMap.get("title"));
			String urlValue = stringValue(rawMap.get("url"));
			String content = stringValue(rawMap.get("content"));
			if (title.isBlank() || urlValue.isBlank()) {
				continue;
			}
			results.add(new SearchResult(title, urlValue, content));
		}
		return new SearchResponse(name(), request.query(), results);
	}

	private String stringValue(Object value) {
		if (value instanceof String string) {
			return string.trim();
		}

		return "";
	}
}