package com.java.ai.cli.search.engine;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.java.ai.cli.config.SearchConfig;
import com.java.ai.cli.exception.SearchException;
import com.java.ai.cli.search.SearchEngine;
import com.java.ai.cli.search.SearchRequest;
import com.java.ai.cli.search.SearchResponse;
import com.java.ai.cli.search.SearchResult;

public final class BingSearchEngine implements SearchEngine {

	private static final Pattern RESULT_PATTERN = Pattern.compile("(?is)<li\\b[^>]*class\\s*=\\s*[\"'][^\"']*\\bb_algo\\b[^\"']*[\"'][^>]*>(.*?)</li>");
	private static final Pattern TITLE_PATTERN = Pattern.compile("(?is)<h2\\b[^>]*>\\s*<a\\b[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>");
	private static final Pattern SNIPPET_PATTERN = Pattern.compile("(?is)<p\\b[^>]*>(.*?)</p>");
	private static final Logger LOGGER = Logger.getLogger(BingSearchEngine.class.getName());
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
		HttpSearchSupport.HttpSearchResponse response = http.getResponse(url);
		String html = response.body() == null ? "" : response.body();
		if (response.statusCode() < 200 || response.statusCode() >= 300) {
			throw new SearchException("Bing returned HTTP " + response.statusCode() + "; contentType=" + response.contentType() + "; responseLength=" + html.length() + "; finalUrl=" + response.finalUrl()
					+ "; preview=" + diagnosticPreview(html));
		}
		/*
		 * Do not accept an HTTP 200 response as a successful search unless the response
		 * actually contains usable search-result entries.
		 */
		if (isChallengePage(html, response.finalUrl())) {
			String message = "Bing returned an anti-automation or security-challenge page " + "instead of usable search results (empty or challenge response)." + " HTTP " + response.statusCode()
					+ "; contentType="
					+ response.contentType() + "; responseLength=" + html.length() + "; finalUrl=" + response.finalUrl() + "; preview=" + diagnosticPreview(html);
			LOGGER.warning(message);
			throw new SearchException(message);
		}
		List<SearchResult> results = parseResults(html, request.maxResults());
		if (results.isEmpty() && !isExplicitNoResultsPage(html)) {
			String message = "Bing returned no recognizable search results. " + "The response may be blocked or the HTML layout " + "may have changed." + " HTTP " + response.statusCode() + "; contentType="
					+ response.contentType() + "; responseLength=" + html.length() + "; finalUrl=" + response.finalUrl() + "; preview=" + diagnosticPreview(html);
			LOGGER.log(Level.WARNING, "{0}", message);
			throw new SearchException(message);
		}
		if (results.isEmpty()) {
			LOGGER.info("Bing explicitly reported no results for query: " + request.query());
		}
		return new SearchResponse(name(), request.query(), results);
	}

	private List<SearchResult> parseResults(String html, int maxResults) {
		List<SearchResult> results = new ArrayList<>();
		Set<String> seenUrls = new HashSet<>();
		Matcher resultMatcher = RESULT_PATTERN.matcher(html);
		while (resultMatcher.find() && results.size() < maxResults) {
			String block = resultMatcher.group(1);
			Matcher titleMatcher = TITLE_PATTERN.matcher(block);
			if (!titleMatcher.find()) {
				continue;
			}
			String href = HttpSearchSupport.decodeHtmlEntities(titleMatcher.group(1));
			String resultUrl = resolveBingRedirect(href);
			String title = HttpSearchSupport.stripHtml(titleMatcher.group(2));
			if (title.isBlank() || !isExternalHttpUrl(resultUrl)) {
				continue;
			}
			String canonicalUrl = canonicalizeUrl(resultUrl);
			if (canonicalUrl.isBlank() || !seenUrls.add(canonicalUrl)) {
				continue;
			}
			String snippet = "";
			Matcher snippetMatcher = SNIPPET_PATTERN.matcher(block);
			if (snippetMatcher.find()) {
				snippet = HttpSearchSupport.stripHtml(snippetMatcher.group(1));
			}
			results.add(new SearchResult(title, resultUrl, snippet));
		}
		return List.copyOf(results);
	}

	private String resolveBingRedirect(String value) {
		if (value == null || value.isBlank()) {
			return "";
		}
		String candidate = HttpSearchSupport.decodeHtmlEntities(value.trim());
		try {
			URI uri;
			if (candidate.startsWith("/")) {
				uri = URI.create("https://www.bing.com" + candidate);
			} else {
				uri = URI.create(candidate);
			}
			String host = uri.getHost();
			String path = uri.getPath();
			boolean bingRedirect = host != null && (host.equalsIgnoreCase("bing.com") || host.toLowerCase(Locale.ROOT).endsWith(".bing.com")) && "/ck/a".equalsIgnoreCase(path);
			if (!bingRedirect) {
				return isExternalHttpUrl(candidate) ? candidate : "";
			}
			String rawQuery = uri.getRawQuery();
			if (rawQuery == null || rawQuery.isBlank()) {
				return "";
			}
			for (String parameter : rawQuery.split("&")) {
				int equals = parameter.indexOf('=');
				if (equals <= 0) {
					continue;
				}
				String key = parameter.substring(0, equals);
				if (!key.equals("u")) {
					continue;
				}
				String encoded = URLDecoder.decode(parameter.substring(equals + 1), StandardCharsets.UTF_8);
				if (!encoded.startsWith("a1") || encoded.length() <= 2) {
					return "";
				}
				String payload = encoded.substring(2);
				/*
				 * Bing uses URL-safe Base64 and may omit padding.
				 */
				payload += "=".repeat((4 - payload.length() % 4) % 4);
				byte[] decodedBytes = Base64.getUrlDecoder().decode(payload);
				String destination = new String(decodedBytes, StandardCharsets.UTF_8);
				if (isExternalHttpUrl(destination)) {
					return destination;
				}
				return "";
			}
			return "";
		} catch (IllegalArgumentException exception) {
			/*
			 * An invalid or unrecognized tracking URL must not be passed through as if it
			 * were a verified destination.
			 */
			return "";
		}
	}

	private boolean isChallengePage(String html, String finalUrl) {
		if (html == null || html.isBlank()) {
			return true;
		}
		String lower = html.toLowerCase(Locale.ROOT);
		String destination = finalUrl == null ? "" : finalUrl.toLowerCase(Locale.ROOT);
		if (destination.contains("/turing/") || destination.contains("/challenge/")) {
			return true;
		}
		return lower.contains("captcha") || lower.contains("verify you are human") || lower.contains("verify that you are human") || lower.contains("unusual traffic")
				|| lower.contains("automated requests") || lower.contains("request blocked") || lower.contains("temporarily blocked") || lower.contains("security challenge")
				|| lower.contains("robot check") || lower.contains("bing.com/turing") || lower.contains("enable javascript to continue");
	}

	private boolean isExplicitNoResultsPage(String html) {
		if (html == null || html.isBlank()) {
			return false;
		}

		String lower = HttpSearchSupport.stripHtml(html).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
		return lower.contains("there are no results for") || lower.contains("no results found for") || lower.contains("we didn't find any results for") || lower.contains("we did not find any results for")
				|| lower.contains("no results containing all your search terms were found");
	}

	private boolean isExternalHttpUrl(String value) {
		if (!isHttpUrl(value)) {
			return false;
		}
		try {
			String host = URI.create(value).getHost().toLowerCase(Locale.ROOT);
			return !(host.equals("bing.com") || host.endsWith(".bing.com"));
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

	private String diagnosticPreview(String html) {
		String preview = HttpSearchSupport.stripHtml(html);
		if (preview.length() > 180) {
			preview = preview.substring(0, 180) + "…";
		}
		return preview.replaceAll("[\\r\\n\\t]+", " ");
	}
}