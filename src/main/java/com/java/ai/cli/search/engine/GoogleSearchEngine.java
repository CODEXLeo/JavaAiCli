package com.java.ai.cli.search.engine;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.java.ai.cli.config.SearchConfig;
import com.java.ai.cli.exception.SearchException;
import com.java.ai.cli.search.SearchEngine;
import com.java.ai.cli.search.SearchRequest;
import com.java.ai.cli.search.SearchResponse;
import com.java.ai.cli.search.SearchResult;

public final class GoogleSearchEngine implements SearchEngine {

	private static final Pattern ANCHOR_PATTERN = Pattern.compile("(?is)<a\\b[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>");
	private final SearchConfig configuration;
	private final HttpSearchSupport http;

	public GoogleSearchEngine(SearchConfig configuration) {
		this.configuration = configuration;
		this.http = new HttpSearchSupport(configuration);
	}

	@Override
	public String name() {
		return "google";
	}

	@Override
	public SearchResponse search(SearchRequest request) {
		String url = HttpSearchSupport.queryUrl(configuration.googleUrl(), "q", request.query());
		url = HttpSearchSupport.appendParameter(url, "num", String.valueOf(request.maxResults()));
		String html = http.get(url);
		if (isBlockedOrJavaScriptPage(html)) {
			throw new SearchException("Google returned a JavaScript/retry or anti-automation " + "page instead of search results. " + "Try engine 'bing', or configure a reachable SearXNG "
					+ "instance. The Google HTML endpoint cannot provide " + "results for this request.");
		}
		List<SearchResult> results = parseResults(html, request.maxResults());
		return new SearchResponse(name(), request.query(), results);
	}

	private boolean isBlockedOrJavaScriptPage(String html) {
		if (html == null || html.isBlank()) {
			return true;
		}
		String lower = html.toLowerCase(Locale.ROOT);
		return lower.contains("/httpservice/retry/") || lower.contains("enablejs") || lower.contains("emsg=sg_rel") || lower.contains("our systems have detected unusual traffic")
				|| lower.contains("unusual traffic from your computer network") || lower.contains("before you continue to google");
	}

	private List<SearchResult> parseResults(String html, int maxResults) {
		Matcher matcher = ANCHOR_PATTERN.matcher(html);
		List<SearchResult> results = new ArrayList<>();
		Set<String> seenUrls = new HashSet<>();
		while (matcher.find() && results.size() < maxResults) {
			String href = matcher.group(1);
			String anchorHtml = matcher.group(2);
			String url = extractGoogleUrl(href);
			if (!isExternalHttpUrl(url)) {
				continue;
			}
			String title = HttpSearchSupport.stripHtml(anchorHtml);
			if (title.isBlank()) {
				continue;
			}
			if (!seenUrls.add(url)) {
				continue;
			}
			int end = Math.min(html.length(), matcher.end() + 700);
			String surrounding = HttpSearchSupport.stripHtml(html.substring(matcher.end(), end));
			String snippet = surrounding.length() > 300 ? surrounding.substring(0, 300) : surrounding;
			results.add(new SearchResult(title, url, snippet));
		}
		return List.copyOf(results);
	}

	private String extractGoogleUrl(String href) {
		if (href == null) {
			return "";
		}
		if (href.startsWith("/url?")) {
			int qIndex = href.indexOf("q=");
			if (qIndex >= 0) {
				String value = href.substring(qIndex + 2);
				int separator = value.indexOf('&');
				if (separator >= 0) {
					value = value.substring(0, separator);
				}
				return URLDecoder.decode(value, StandardCharsets.UTF_8);
			}
		}
		if (href.startsWith("https://www.google.com/url?")) {
			URI uri = URI.create(href);
			String query = uri.getRawQuery();
			if (query != null) {
				for (String part : query.split("&")) {
					if (part.startsWith("q=")) {
						return URLDecoder.decode(part.substring(2), StandardCharsets.UTF_8);
					}
				}
			}
		}
		return href;
	}

	private boolean isExternalHttpUrl(String value) {
		try {
			URI uri = URI.create(value);
			String scheme = uri.getScheme();
			String host = uri.getHost();
			if ((!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) || host == null) {
				return false;
			}
			String normalizedHost = host.toLowerCase(Locale.ROOT);
			return !normalizedHost.equals("google.com") && !normalizedHost.endsWith(".google.com") && !normalizedHost.equals("gstatic.com") && !normalizedHost.endsWith(".gstatic.com");
		} catch (IllegalArgumentException exception) {
			return false;
		}
	}
}
