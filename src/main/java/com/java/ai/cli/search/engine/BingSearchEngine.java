package com.java.ai.cli.search.engine;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.java.ai.cli.config.SearchConfig;
import com.java.ai.cli.search.SearchEngine;
import com.java.ai.cli.search.SearchRequest;
import com.java.ai.cli.search.SearchResponse;
import com.java.ai.cli.search.SearchResult;

public final class BingSearchEngine implements SearchEngine {

	private static final Pattern RESULT_PATTERN = Pattern.compile("(?is)<li[^>]*class\\s*=\\s*[\"'][^\"']*b_algo[^\"']*[\"'][^>]*>(.*?)</li>");
	private static final Pattern TITLE_PATTERN = Pattern.compile("(?is)<h2[^>]*>\\s*<a[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>");

	private static final Pattern SNIPPET_PATTERN = Pattern.compile("(?is)<p[^>]*>(.*?)</p>");

	private final SearchConfig configuration;
	private final HttpSearchSupport http;

	public BingSearchEngine(SearchConfig configuration) {
		this.configuration = configuration;
		this.http = new HttpSearchSupport(configuration);
	}

	@Override
	public String name() {
		return "bing";
	}

	@Override
	public SearchResponse search(SearchRequest request) {
		String url = HttpSearchSupport.queryUrl(configuration.bingUrl(), "q", request.query());
		url = HttpSearchSupport.appendParameter(url, "count", String.valueOf(request.maxResults()));
		String html = http.get(url);
		List<SearchResult> results = parseResults(html, request.maxResults());
		return new SearchResponse(name(), request.query(), results);
	}

	private List<SearchResult> parseResults(String html, int maxResults) {
		Matcher resultMatcher = RESULT_PATTERN.matcher(html);
		List<SearchResult> results = new ArrayList<>();
		Set<String> seenUrls = new HashSet<>();
		while (resultMatcher.find() && results.size() < maxResults) {
			String block = resultMatcher.group(1);
			Matcher titleMatcher = TITLE_PATTERN.matcher(block);
			if (!titleMatcher.find()) {
				continue;
			}
			String url = titleMatcher.group(1);
			String title = HttpSearchSupport.stripHtml(titleMatcher.group(2));
			if (title.isBlank() || !isHttpUrl(url)) {
				continue;
			}

			if (!seenUrls.add(url)) {
				continue;
			}

			String snippet = "";
			Matcher snippetMatcher = SNIPPET_PATTERN.matcher(block);
			if (snippetMatcher.find()) {
				snippet = HttpSearchSupport.stripHtml(snippetMatcher.group(1));
			}
			results.add(new SearchResult(title, url, snippet));
		}

		return List.copyOf(results);
	}

	private boolean isHttpUrl(String value) {
		try {

			URI uri = URI.create(value);
			String scheme = uri.getScheme();
			return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) && uri.getHost() != null;
		} catch (IllegalArgumentException exception) {

			return false;
		}
	}
}