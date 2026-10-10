package com.java.ai.cli.search.engine;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import com.java.ai.cli.config.SearchConfig;
import com.java.ai.cli.exception.SearchException;

final class HttpSearchSupport {

	private final HttpClient httpClient;
	private final SearchConfig configuration;

	HttpSearchSupport(SearchConfig configuration) {
		this.configuration = configuration;
		this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(configuration.timeoutSeconds())).followRedirects(HttpClient.Redirect.NORMAL).build();
	}

	String get(String url) {
		HttpRequest request = HttpRequest.newBuilder().uri(URI.create(url)).timeout(Duration.ofSeconds(configuration.timeoutSeconds())).header("User-Agent", configuration.userAgent())
				.header("Accept", "text/html,application/json").GET().build();
		try {
			HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() < 200 || response.statusCode() >= 300) {
				throw new SearchException("Search endpoint returned HTTP " + response.statusCode());
			}

			return response.body();

		} catch (IOException exception) {
			throw new SearchException("Failed to communicate with search endpoint.", exception);
		} catch (InterruptedException exception) {

			Thread.currentThread().interrupt();
			throw new SearchException("Search request was interrupted.", exception);
		}
	}

	static String queryUrl(String baseUrl, String parameter, String value) {
		String encoded = URLEncoder.encode(value, StandardCharsets.UTF_8);
		String separator = baseUrl.contains("?") ? "&" : "?";
		return baseUrl + separator + parameter + "=" + encoded;
	}

	static String appendParameter(String url, String parameter, String value) {
		String encoded = URLEncoder.encode(value, StandardCharsets.UTF_8);
		String separator = url.contains("?") ? "&" : "?";
		return url + separator + parameter + "=" + encoded;
	}

	static String stripHtml(String html) {
		if (html == null || html.isBlank()) {
			return "";
		}
		String text = html.replaceAll("(?is)<script[^>]*>.*?</script>", " ");
		text = text.replaceAll("(?is)<style[^>]*>.*?</style>", " ");
		text = text.replaceAll("(?is)<[^>]+>", " ");
		text = decodeHtmlEntities(text);
		return text.replaceAll("\\s+", " ").trim();
	}

	static String decodeHtmlEntities(String value) {

		return value.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&nbsp;", " ");
	}
}