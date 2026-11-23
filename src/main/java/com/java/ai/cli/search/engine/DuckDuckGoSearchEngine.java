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

public final class DuckDuckGoSearchEngine implements SearchEngine {

	private static final String ENDPOINT = "https://html.duckduckgo.com/html/";
	private static final String DUCKDUCKGO_BASE = "https://duckduckgo.com";
	private static final Pattern RESULT_LINK = Pattern.compile("(?is)<a\\b(?=[^>]*\\bclass\\s*=\\s*[\"'][^\"']*" + "\\bresult__a\\b[^\"']*[\"'])[^>]*href\\s*=\\s*[\"']" + "([^\"']+)[\"'][^>]*>(.*?)</a>");
	private static final Pattern SNIPPET = Pattern.compile("(?is)<(?:a|div|td)\\b[^>]*class\\s*=\\s*[\"']" + "[^\"']*\\bresult__snippet\\b[^\"']*[\"'][^>]*>" + "(.*?)</(?:a|div|td)>");
	private static final Pattern NO_RESULTS_MARKER = Pattern.compile("(?is)class\\s*=\\s*[\"'][^\"']*" + "\\bno-results(?:__message)?\\b[^\"']*[\"']");
	private final HttpSearchSupport http;
	private final String endpoint;

	public DuckDuckGoSearchEngine(SearchConfig configuration) {
		this(configuration, ENDPOINT);
	}

	/*
	 * Package-private overload allows tests to use a local mock HTTP server.
	 */
	DuckDuckGoSearchEngine(SearchConfig configuration, String endpoint) {
		this.http = new HttpSearchSupport(configuration);
		this.endpoint = endpoint;
	}

	@Override
	public String name() {
		return "duckduckgo";
	}

	@Override
	public SearchResponse search(SearchRequest request) {
		String url = HttpSearchSupport.queryUrl(endpoint, "q", request.query());
		HttpSearchSupport.HttpSearchResponse response = http.getResponse(url);
		String html = response.body() == null ? "" : response.body();
		if (response.statusCode() < 200 || response.statusCode() >= 300) {
			throw new SearchException("DuckDuckGo returned HTTP " + response.statusCode() + "; contentType=" + response.contentType() + "; responseLength=" + html.length() + "; finalUrl="
					+ response.finalUrl() + "; preview=" + preview(html));
		}
		if (isChallengePage(html, response.finalUrl())) {
			throw new SearchException("DuckDuckGo returned an empty, challenge, or " + "anti-automation page instead of usable results." + " HTTP " + response.statusCode() + "; contentType="
					+ response.contentType() + "; responseLength=" + html.length() + "; finalUrl=" + response.finalUrl() + "; preview=" + preview(html));
		}
		List<SearchResult> results = parseResults(html, request.maxResults());
		if (results.isEmpty() && !isExplicitNoResultsPage(html)) {
			throw new SearchException("DuckDuckGo returned no recognizable result links. " + "Its HTML layout may have changed or the request " + "may have been blocked." + " HTTP " + response.statusCode()
					+ "; contentType=" + response.contentType() + "; responseLength=" + html.length() + "; finalUrl=" + response.finalUrl() + "; preview=" + preview(html));
		}
		return new SearchResponse(name(), request.query(), results);
	}

	private List<SearchResult> parseResults(String html, int maxResults) {
		List<SearchResult> results = new ArrayList<>();
		Set<String> seenUrls = new HashSet<>();
		Matcher links = RESULT_LINK.matcher(html);
		while (links.find() && results.size() < maxResults) {
			String href = HttpSearchSupport.decodeHtmlEntities(links.group(1));
			String resultUrl = resolveUrl(href);
			String title = HttpSearchSupport.stripHtml(links.group(2));
			if (title.isBlank() || !isExternalHttpUrl(resultUrl)) {
				continue;
			}
			String canonicalUrl = canonicalizeUrl(resultUrl);
			if (canonicalUrl.isBlank() || !seenUrls.add(canonicalUrl)) {
				continue;
			}
			/*
			 * Search only within the current result's trailing HTML region, stopping at the
			 * next result link where possible.
			 */
			int nextStart = links.end();
			int nextLink = html.indexOf("result__a", nextStart);
			int blockEnd = nextLink < 0 ? Math.min(html.length(), nextStart + 1800) : nextLink;
			String tail = html.substring(nextStart, blockEnd);
			Matcher snippetMatcher = SNIPPET.matcher(tail);
			String snippet = snippetMatcher.find() ? HttpSearchSupport.stripHtml(snippetMatcher.group(1)) : "";
			results.add(new SearchResult(title, resultUrl, snippet));
		}
		return List.copyOf(results);
	}

	private String resolveUrl(String value) {
		if (value == null || value.isBlank()) {
			return "";
		}
		String candidate = HttpSearchSupport.decodeHtmlEntities(value.trim());
		try {
			if (candidate.startsWith("//")) {
				candidate = "https:" + candidate;
			} else if (candidate.startsWith("/")) {
				candidate = DUCKDUCKGO_BASE + candidate;
			}
			URI uri = URI.create(candidate);
			String host = uri.getHost();
			String rawQuery = uri.getRawQuery();
			if (host != null && (host.equalsIgnoreCase("duckduckgo.com") || host.equalsIgnoreCase("www.duckduckgo.com")) && rawQuery != null) {
				for (String parameter : rawQuery.split("&")) {
					int equals = parameter.indexOf('=');
					if (equals < 1) {
						continue;
					}
					String key = parameter.substring(0, equals);
					if (!key.equals("uddg")) {
						continue;
					}
					String destination = URLDecoder.decode(parameter.substring(equals + 1), StandardCharsets.UTF_8);
					destination = HttpSearchSupport.decodeHtmlEntities(destination.trim());
					return isExternalHttpUrl(destination) ? destination : "";
				}
			}
			return isExternalHttpUrl(candidate) ? candidate : "";
		} catch (IllegalArgumentException exception) {
			return "";
		}
	}

	private boolean isChallengePage(String html, String finalUrl) {
		if (html == null || html.isBlank()) {
			return true;
		}
		String lower = html.toLowerCase(Locale.ROOT);
		String destination = finalUrl == null ? "" : finalUrl.toLowerCase(Locale.ROOT);
		return destination.contains("/sorry/") || lower.contains("captcha") || lower.contains("verify you are human") || lower.contains("anomaly-modal") || lower.contains("automated requests")
				|| lower.contains("temporarily blocked") || lower.contains("unusual traffic") || lower.contains("bot detection") || lower.contains("security challenge")
				|| lower.contains("enable javascript to continue");
	}

	private boolean isExplicitNoResultsPage(String html) {
		if (html == null || html.isBlank()) {
			return false;
		}
		if (NO_RESULTS_MARKER.matcher(html).find()) {
			return true;
		}

		String visibleText = HttpSearchSupport.stripHtml(html).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
		return visibleText.contains("no results found for your search") || visibleText.equals("no results found") || visibleText.startsWith("no results found ");
	}

	private boolean isExternalHttpUrl(String value) {
		if (!isHttpUrl(value)) {
			return false;
		}
		try {
			String host = URI.create(value).getHost().toLowerCase(Locale.ROOT);
			return !(host.equals("duckduckgo.com") || host.endsWith(".duckduckgo.com"));
		} catch (IllegalArgumentException exception) {
			return false;
		}
	}

	private boolean isHttpUrl(String value) {
		try {
			URI uri = URI.create(value);
			String scheme = uri.getScheme();
			return uri.getHost() != null && uri.getUserInfo() == null && scheme != null && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"));
		} catch (IllegalArgumentException exception) {
			return false;
		}
	}

	private String canonicalizeUrl(String value) {
		try {
			URI uri = URI.create(value).normalize();
			String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
			String host = uri.getHost().toLowerCase(Locale.ROOT);
			int port = uri.getPort();
			if (("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443)) {
				port = -1;
			}
			return new URI(scheme, null, host, port, uri.getPath(), uri.getQuery(), null).toString();
		} catch (Exception exception) {
			return "";
		}
	}

	private String preview(String html) {
		String text = HttpSearchSupport.stripHtml(html);
		if (text.length() > 180) {
			text = text.substring(0, 180) + "…";
		}
		return text.replaceAll("[\\r\\n\\t]+", " ");
	}
}