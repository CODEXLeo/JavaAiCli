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

	private static final Pattern RESULT_LINK = Pattern.compile("(?is)<a\\b([^>]*?)href\\s*=\\s*[\"']([^\"']+)[\"']([^>]*)>(.*?)</a>");
	private static final Pattern HEADING = Pattern.compile("(?is)<h3\\b[^>]*>(.*?)</h3>");
	private static final Pattern ANY_HEADING = Pattern.compile("(?is)<h3\\b");
	private static final Pattern SNIPPET = Pattern.compile("(?is)<(?:div|span)\\b[^>]*class\\s*=\\s*[\"'][^\"']*" + "(?:VwiC3b|IsZvec|yXK7lf|aCOpRe|st)" + "[^\"']*[\"'][^>]*>(.*?)</(?:div|span)>");
	private static final Set<String> REDIRECT_PARAMETERS = Set.of("q", "url", "adurl");
	private static final Set<String> GOOGLE_SEARCH_PATHS = Set.of("/search", "/webhp", "/sorry", "/preferences", "/advanced_search");
	private static final int SIMPLE_HTML_FALLBACK_MAX_LENGTH = 4096;
	private static final int SIMPLE_HTML_FALLBACK_MAX_LINKS = 12;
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
		url = HttpSearchSupport.appendParameter(url, "gbv", "1");
		url = HttpSearchSupport.appendParameter(url, "hl", "en");
		HttpSearchSupport.HttpSearchResponse response = http.getResponse(url);
		String html = response.body() == null ? "" : response.body();
		if (response.statusCode() < 200 || response.statusCode() >= 300) {
			throw new SearchException("Google returned HTTP " + response.statusCode() + "; contentType=" + response.contentType() + "; responseLength=" + html.length() + "; finalUrl=" + response.finalUrl()
					+ "; preview=" + diagnosticPreview(html));
		}

		/*
		 * Check for known challenge/interstitial pages before parsing. An HTTP 200
		 * response is not proof that Google returned search results.
		 */
		if (isChallengePage(html, response.finalUrl())) {
			throw new SearchException("Google returned a challenge, consent, or interstitial page " + "instead of usable search results." + " HTTP " + response.statusCode() + "; contentType="
					+ response.contentType() + "; responseLength=" + html.length() + "; finalUrl=" + response.finalUrl() + "; preview=" + diagnosticPreview(html));
		}
		List<SearchResult> results = parseHeadingResults(html, request.maxResults());
		if (results.isEmpty() && isEligibleForSimpleHtmlFallback(html)) {
			results = parseSimpleHtmlResults(html, request.maxResults());
		}
		if (results.isEmpty() && !isExplicitNoResultsPage(html)) {
			throw new SearchException("Google returned no recognizable web-result links. " + "The HTML layout may have changed or the request " + "may have been blocked." + " HTTP " + response.statusCode()
					+ "; contentType=" + response.contentType() + "; responseLength=" + html.length() + "; finalUrl=" + response.finalUrl() + "; preview=" + diagnosticPreview(html));
		}
		return new SearchResponse(name(), request.query(), results);
	}

	private List<SearchResult> parseHeadingResults(String html, int maxResults) {
		List<SearchResult> results = new ArrayList<>();
		Set<String> seenUrls = new HashSet<>();
		Matcher links = RESULT_LINK.matcher(html);
		while (links.find() && results.size() < maxResults) {
			String href = HttpSearchSupport.decodeHtmlEntities(links.group(2));
			String anchorHtml = links.group(4);
			Matcher headingMatcher = HEADING.matcher(anchorHtml);
			if (!headingMatcher.find()) {
				continue;
			}
			String title = cleanText(headingMatcher.group(1));
			String resultUrl = extractGoogleUrl(href);
			if (title.isBlank() || !isExternalHttpUrl(resultUrl)) {
				continue;
			}
			String canonicalUrl = canonicalizeUrl(resultUrl);
			if (canonicalUrl.isBlank() || !seenUrls.add(canonicalUrl)) {
				continue;
			}
			int regionEnd = findNextResultHeadingLink(html, links.end());
			String region = html.substring(links.end(), regionEnd);
			String snippet = extractSnippet(region);
			results.add(new SearchResult(title, resultUrl, snippet));
		}
		return List.copyOf(results);
	}

	private boolean isEligibleForSimpleHtmlFallback(String html) {
		if (html == null || html.isBlank() || html.length() > SIMPLE_HTML_FALLBACK_MAX_LENGTH || ANY_HEADING.matcher(html).find()) {
			return false;
		}
		Matcher links = RESULT_LINK.matcher(html);
		int count = 0;
		while (links.find()) {
			count++;
			if (count > SIMPLE_HTML_FALLBACK_MAX_LINKS) {
				return false;
			}
		}
		return count > 0;
	}

	private List<SearchResult> parseSimpleHtmlResults(String html, int maxResults) {
		List<SearchResult> results = new ArrayList<>();
		Set<String> seenUrls = new HashSet<>();
		Matcher links = RESULT_LINK.matcher(html);
		while (links.find() && results.size() < maxResults) {
			String href = HttpSearchSupport.decodeHtmlEntities(links.group(2));
			String title = cleanText(links.group(4));
			String resultUrl = extractGoogleUrl(href);
			if (title.isBlank() || !isExternalHttpUrl(resultUrl)) {
				continue;
			}
			String canonicalUrl = canonicalizeUrl(resultUrl);
			if (canonicalUrl.isBlank() || !seenUrls.add(canonicalUrl)) {
				continue;
			}
			results.add(new SearchResult(title, resultUrl, ""));
		}
		return List.copyOf(results);
	}

	private int findNextResultHeadingLink(String html, int fromIndex) {
		Matcher matcher = RESULT_LINK.matcher(html);
		matcher.region(fromIndex, html.length());
		while (matcher.find()) {
			Matcher headingMatcher = HEADING.matcher(matcher.group(4));
			if (headingMatcher.find()) {
				return matcher.start();
			}
		}
		return html.length();
	}

	private String extractSnippet(String region) {
		Matcher matcher = SNIPPET.matcher(region);
		while (matcher.find()) {
			String text = cleanText(matcher.group(1));
			if (!text.isBlank()) {
				return text;
			}
		}
		return "";
	}

	private String extractGoogleUrl(String href) {
		if (href == null || href.isBlank()) {
			return "";
		}
		String candidate = HttpSearchSupport.decodeHtmlEntities(href.trim());
		if (candidate.startsWith("//")) {
			candidate = "https:" + candidate;
		}
		final URI uri;
		try {
			uri = candidate.startsWith("/") ? URI.create("https://www.google.com" + candidate) : URI.create(candidate);
		} catch (IllegalArgumentException exception) {
			return "";
		}
		if (isGoogleHost(uri.getHost()) && isGoogleRedirectPath(uri.getPath())) {
			String rawQuery = uri.getRawQuery();
			if (rawQuery == null || rawQuery.isBlank()) {
				return "";
			}
			for (String parameter : rawQuery.split("&")) {
				int equals = parameter.indexOf('=');
				if (equals <= 0) {
					continue;
				}
				String key = decodeQueryComponent(parameter.substring(0, equals)).toLowerCase(Locale.ROOT);
				if (!REDIRECT_PARAMETERS.contains(key)) {
					continue;
				}
				String destination = decodeQueryComponent(parameter.substring(equals + 1));
				destination = HttpSearchSupport.decodeHtmlEntities(destination.trim());
				if (destination.startsWith("//")) {
					destination = "https:" + destination;
				}
				if (isHttpUrl(destination) && !isGoogleSearchPage(destination)) {
					return destination;
				}
				return "";
			}
			return "";
		}
		return candidate;
	}

	private String decodeQueryComponent(String value) {
		try {
			return URLDecoder.decode(value, StandardCharsets.UTF_8);
		} catch (IllegalArgumentException exception) {
			return "";
		}
	}

	private String cleanText(String value) {
		return HttpSearchSupport.stripHtml(HttpSearchSupport.decodeHtmlEntities(value)).replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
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

	private boolean isGoogleHost(String host) {
		if (host == null || host.isBlank()) {
			return false;
		}
		String normalized = host.toLowerCase(Locale.ROOT);
		return normalized.equals("google.com") || normalized.endsWith(".google.com") || normalized.matches("(?i)(?:www\\.)?google\\.[a-z.]+") || normalized.equals("gstatic.com")
				|| normalized.endsWith(".gstatic.com");
	}

	private boolean isGoogleRedirectPath(String path) {
		return path != null && (path.equalsIgnoreCase("/url") || path.equalsIgnoreCase("/url/"));
	}

	private boolean isGoogleSearchPage(String value) {
		try {
			URI uri = URI.create(value);
			String path = uri.getPath();
			return isGoogleHost(uri.getHost()) && path != null && GOOGLE_SEARCH_PATHS.contains(path.toLowerCase(Locale.ROOT));
		} catch (IllegalArgumentException exception) {
			return false;
		}
	}

	private boolean isExternalHttpUrl(String value) {
		if (!isHttpUrl(value) || isGoogleSearchPage(value)) {
			return false;
		}
		try {
			return !isGoogleHost(URI.create(value).getHost());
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

	private boolean isExplicitNoResultsPage(String html) {
		String lower = html.toLowerCase(Locale.ROOT);
		return lower.contains("did not match any documents") || lower.contains("no results found") || lower.contains("there are no results for");
	}

	private boolean isChallengePage(String html, String finalUrl) {
		if (html == null || html.isBlank()) {
			return true;
		}
		String lower = html.toLowerCase(Locale.ROOT);
		String destination = finalUrl == null ? "" : finalUrl.toLowerCase(Locale.ROOT);
		if (destination.contains("/sorry/")) {
			return true;
		}
		return lower.contains("/httpservice/retry/") || lower.contains("emsg=sg_rel") || lower.contains("our systems have detected unusual traffic")
				|| lower.contains("unusual traffic from your computer network") || lower.contains("before you continue to google") || lower.contains("google.com/sorry")
				|| lower.contains("detected unusual traffic") || lower.contains("verify you are human") || lower.contains("security challenge") || lower.contains("captcha")
				|| lower.contains("consent.google.com") || lower.contains("enable javascript to continue");
	}

	private String diagnosticPreview(String html) {
		String preview = HttpSearchSupport.stripHtml(html);
		if (preview.length() > 180) {
			preview = preview.substring(0, 180) + "…";
		}
		return preview.replaceAll("[\\r\\n\\t]+", " ");
	}
}