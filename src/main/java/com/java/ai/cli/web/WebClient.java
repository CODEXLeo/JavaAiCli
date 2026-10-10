package com.java.ai.cli.web;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;

import com.java.ai.cli.config.WebFetchConfig;

public final class WebClient implements WebPageFetcher {

	private final WebFetchConfig configuration;

	private final HttpClient httpClient;

	public WebClient(WebFetchConfig configuration) {
		this.configuration = Objects.requireNonNull(configuration, "configuration must not be null");
		this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(configuration.timeoutSeconds())).followRedirects(HttpClient.Redirect.NEVER).build();
	}

	public WebFetchResult fetch(String url) {
		WebPage page = fetchPage(url, 1);
		return new WebFetchResult(page.requestedUrl(), page.finalUrl(), page.statusCode(), page.contentType(), page.title(), page.text());
	}

	@Override
	public WebPage fetchPage(String url, int maxLinks) {
		if (maxLinks < 1) {
			throw new IllegalArgumentException("maxLinks must be at least 1");
		}
		URI requestedUri = UrlPolicy.validate(url);
		URI currentUri = requestedUri;
		for (int redirectCount = 0;; redirectCount++) {
			UrlPolicy.validate(currentUri.toString());
			UrlPolicy.validateResolvedAddresses(currentUri);
			HttpRequest request = HttpRequest.newBuilder().uri(currentUri).timeout(Duration.ofSeconds(configuration.timeoutSeconds())).header("User-Agent", configuration.userAgent())
					.header("Accept", "text/html," + "application/xhtml+xml").GET().build();
			final HttpResponse<byte[]> response;

			try {
				response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
			} catch (IOException exception) {
				throw new IllegalStateException("Failed to fetch URL: " + currentUri, exception);
			} catch (InterruptedException exception) {

				Thread.currentThread().interrupt();
				throw new IllegalStateException("Web fetch was interrupted.", exception);
			}
			int statusCode = response.statusCode();
			if (isRedirect(statusCode)) {
				if (redirectCount >= configuration.maxRedirects()) {
					throw new IllegalStateException("Maximum redirect limit " + "exceeded: " + configuration.maxRedirects());
				}
				String location = response.headers().firstValue("Location").orElseThrow(() -> new IllegalStateException("Redirect response " + "did not contain " + "a Location header."));
				URI redirectUri;

				try {
					redirectUri = currentUri.resolve(location);
				} catch (IllegalArgumentException exception) {
					throw new IllegalStateException("Redirect Location is invalid: " + location, exception);
				}
				UrlPolicy.validate(redirectUri.toString());
				UrlPolicy.validateResolvedAddresses(redirectUri);
				currentUri = redirectUri;
				continue;
			}
			if (statusCode < 200 || statusCode >= 300) {
				throw new IllegalStateException("Web server returned HTTP " + statusCode + " for " + currentUri);
			}
			String contentType = response.headers().firstValue("Content-Type").orElse("");
			validateContentType(contentType);
			byte[] body = response.body();
			if (body.length > configuration.maxResponseBytes()) {
				throw new IllegalStateException("Web response exceeds the " + "maximum allowed size of " + configuration.maxResponseBytes() + " bytes.");
			}
			Charset charset = determineCharset(contentType);
			String html = new String(body, charset);
			String title = HtmlTextExtractor.extractTitle(html);
			String text = HtmlTextExtractor.extractText(html, configuration.maxExtractedCharacters());
			return new WebPage(requestedUri.toString(), currentUri.toString(), statusCode, contentType, title, text, HtmlLinkExtractor.extractLinks(html, currentUri, maxLinks));
		}
	}

	private boolean isRedirect(int statusCode) {
		return statusCode == 301 || statusCode == 302 || statusCode == 303 || statusCode == 307 || statusCode == 308;
	}

	private void validateContentType(String contentType) {
		if (contentType == null || contentType.isBlank()) {
			return;
		}
		String mediaType = contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
		if (!mediaType.equals("text/html") && !mediaType.equals("application/xhtml+xml")) {
			throw new IllegalStateException("Unsupported web content type: " + mediaType);
		}
	}

	private Charset determineCharset(String contentType) {
		if (contentType != null) {
			String[] parameters = contentType.split(";");
			for (String parameter : parameters) {
				String trimmed = parameter.trim();
				if (!trimmed.toLowerCase(Locale.ROOT).startsWith("charset=")) {
					continue;
				}

				String charsetName = trimmed.substring("charset=".length()).trim().replace("\"", "");

				try {

					return Charset.forName(charsetName);

				} catch (Exception ignored) {
					// Fall through to UTF-8.
				}
			}
		}

		return StandardCharsets.UTF_8;
	}
}