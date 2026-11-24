package com.java.ai.cli.search.engine;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;

import com.java.ai.cli.config.SearchConfig;
import com.java.ai.cli.exception.SearchException;

final class HttpSearchSupport {

	private final HttpClient httpClient;
	private final SearchConfig configuration;

	HttpSearchSupport(SearchConfig configuration) {
		this.configuration = Objects.requireNonNull(configuration, "configuration must not be null");
		int timeoutSeconds = Math.max(1, configuration.timeoutSeconds());
		this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(timeoutSeconds)).followRedirects(HttpClient.Redirect.NORMAL).build();
	}

	String get(String url) {
		HttpSearchResponse response = getResponse(url);
		if (response.statusCode() < 200 || response.statusCode() >= 300) {
			throw new SearchException("Search endpoint returned HTTP " + response.statusCode() + "; contentType=" + response.contentType() + "; responseLength=" + response.body().length() + "; finalUrl="
					+ response.finalUrl() + "; preview=" + diagnosticPreview(response.body()));
		}
		return response.body();
	}

	HttpSearchResponse getResponse(String url) {
		if (url == null || url.isBlank()) {
			throw new SearchException("Search endpoint URL must not be blank.");
		}
		final URI uri;
		try {
			uri = URI.create(url);
		} catch (IllegalArgumentException exception) {
			throw new SearchException("Invalid search endpoint URL: " + safeUrl(url), exception);
		}
		String scheme = uri.getScheme();
		if (scheme == null || (!scheme.equalsIgnoreCase("https") && !scheme.equalsIgnoreCase("http"))) {
			throw new SearchException("Search endpoint must use HTTP or HTTPS: " + safeUrl(url));
		}
		HttpRequest request = HttpRequest.newBuilder().uri(uri).timeout(Duration.ofSeconds(Math.max(1, configuration.timeoutSeconds()))).header("User-Agent", configuration.userAgent())
				.header("Accept", "text/html,application/json").header("Accept-Language", "en-US,en;q=0.9").header("Cache-Control", "no-cache").GET().build();
		try {
			HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			String body = Objects.requireNonNullElse(response.body(), "");
			return new HttpSearchResponse(response.statusCode(), body, response.headers(), response.uri().toString());
		} catch (IOException exception) {
			throw new SearchException("Network error while requesting search endpoint " + safeUrl(url) + ": " + exception.getClass().getSimpleName() + ": " + Objects.toString(exception.getMessage(), ""),
					exception);
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new SearchException("Search request was interrupted for endpoint " + safeUrl(url), exception);
		}
	}

	/**
	 * GET or POST to a keyed search API. Extra headers carry the API key; they are
	 * never logged (errors show only scheme, host and path, as for every engine).
	 */
	String api(String method, String url, java.util.Map<String, String> headers, String jsonBody) {
		final URI uri;
		try {
			uri = URI.create(Objects.requireNonNull(url, "url must not be null"));
		} catch (IllegalArgumentException exception) {
			throw new SearchException("Invalid search API URL: " + safeUrl(url), exception);
		}
		if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())) {
			throw new SearchException("Search API must use HTTP or HTTPS: " + safeUrl(url));
		}
		HttpRequest.Builder builder = HttpRequest.newBuilder().uri(uri).timeout(Duration.ofSeconds(Math.max(1, configuration.timeoutSeconds()))).header("User-Agent", configuration.userAgent())
				.header("Accept", "application/json");
		headers.forEach(builder::header);
		if ("POST".equals(method)) {
			builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(Objects.requireNonNullElse(jsonBody, "{}"), StandardCharsets.UTF_8));
		} else {
			builder.GET();
		}
		HttpResponse<String> response;
		try {
			response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		} catch (IOException exception) {
			throw new SearchException("Network error while requesting search API " + safeUrl(url) + ": " + exception.getClass().getSimpleName() + ": " + Objects.toString(exception.getMessage(), ""),
					exception);
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new SearchException("Search API request was interrupted: " + safeUrl(url), exception);
		}
		String body = Objects.requireNonNullElse(response.body(), "");
		if (response.statusCode() == 401 || response.statusCode() == 403) {
			throw new SearchException("Search API " + safeUrl(url) + " rejected the API key (HTTP " + response.statusCode() + "). Check the key in your .env file.");
		}
		if (response.statusCode() == 429) {
			throw new SearchException("Search API " + safeUrl(url) + " rate limit or monthly quota reached (HTTP 429).");
		}
		if (response.statusCode() < 200 || response.statusCode() >= 300) {
			throw new SearchException("Search API " + safeUrl(url) + " returned HTTP " + response.statusCode() + "; preview=" + diagnosticPreview(body));
		}
		return body;
	}

	record HttpSearchResponse(int statusCode, String body, HttpHeaders headers, String finalUrl) {

		HttpSearchResponse {
			body = Objects.requireNonNullElse(body, "");
			finalUrl = Objects.requireNonNullElse(finalUrl, "");
			headers = Objects.requireNonNull(headers, "headers must not be null");
		}

		String contentType() {
			return headers.firstValue("Content-Type").orElse("unknown");
		}

		boolean isSuccessful() {
			return statusCode >= 200 && statusCode < 300;
		}
	}

	static String queryUrl(String baseUrl, String parameter, String value) {
		validateBaseUrl(baseUrl);
		validateParameter(parameter);
		String encoded = URLEncoder.encode(Objects.requireNonNullElse(value, ""), StandardCharsets.UTF_8);
		String separator = baseUrl.contains("?") ? "&" : "?";
		return baseUrl + separator + parameter + "=" + encoded;
	}

	static String appendParameter(String url, String parameter, String value) {
		validateBaseUrl(url);
		validateParameter(parameter);
		String encoded = URLEncoder.encode(Objects.requireNonNullElse(value, ""), StandardCharsets.UTF_8);
		String separator = url.contains("?") ? "&" : "?";
		return url + separator + parameter + "=" + encoded;
	}

	static String stripHtml(String html) {
		if (html == null || html.isBlank()) {
			return "";
		}
		String text = html.replaceAll("(?is)<script\\b[^>]*>.*?</script>", " ").replaceAll("(?is)<style\\b[^>]*>.*?</style>", " ").replaceAll("(?is)<!--.*?-->", " ").replaceAll("(?is)<[^>]+>", " ");
		text = decodeHtmlEntities(text);
		return text.replaceAll("\\s+", " ").trim();
	}

	static String decodeHtmlEntities(String value) {
		if (value == null || value.isEmpty()) {
			return "";
		}
		return value.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&nbsp;", " ").replace("&#x27;", "'")
				.replace("&#34;", "\"");
	}

	private static String diagnosticPreview(String body) {
		String preview = stripHtml(body);
		if (preview.length() > 220) {
			preview = preview.substring(0, 220) + "…";
		}
		return preview.replaceAll("[\\r\\n\\t]", " ");
	}

	private static void validateBaseUrl(String url) {
		if (url == null || url.isBlank()) {
			throw new SearchException("Search endpoint URL must not be blank.");
		}
	}

	private static void validateParameter(String parameter) {
		if (parameter == null || !parameter.matches("[A-Za-z][A-Za-z0-9_-]*")) {
			throw new SearchException("Invalid URL query parameter name: " + parameter);
		}
	}

	private static String safeUrl(String url) {
		if (url == null) {
			return "<null>";
		}

		/*
		 * Avoid logging query strings because they may contain user searches or other
		 * sensitive information.
		 */
		try {
			URI uri = URI.create(url);
			if (uri.getHost() == null) {
				return "<invalid-url>";
			}
			String scheme = Objects.requireNonNullElse(uri.getScheme(), "https");
			return scheme + "://" + uri.getHost() + Objects.requireNonNullElse(uri.getPath(), "");
		} catch (IllegalArgumentException exception) {
			return "<invalid-url>";
		}
	}
}