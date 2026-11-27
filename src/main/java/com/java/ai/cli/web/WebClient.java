package com.java.ai.cli.web;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

import com.java.ai.cli.config.WebFetchConfig;

public final class WebClient implements WebPageFetcher {

	private final WebFetchConfig configuration;
	private final HttpClient httpClient;

	public WebClient(WebFetchConfig configuration) {
		this.configuration = Objects.requireNonNull(configuration, "configuration must not be null");
		this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(configuration.timeoutSeconds())).followRedirects(HttpClient.Redirect.NEVER).build();
	}

	/** Retry-After in seconds, capped at 8 s; 3 s when absent or given as a date. */
	static long retryAfterMillis(String retryAfter) {
		try {
			long seconds = Long.parseLong(java.util.Objects.requireNonNullElse(retryAfter, "").trim());
			return Math.max(0, Math.min(seconds, 8)) * 1000L;
		} catch (NumberFormatException exception) {
			return 3000L;
		}
	}

	private static void sleepQuietly(long millis) {
		try {
			Thread.sleep(millis);
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Web fetch was interrupted.", exception);
		}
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
		boolean retriedAfterTooManyRequests = false;
		for (int redirectCount = 0;; redirectCount++) {
			UrlPolicy.validate(currentUri.toString());
			UrlPolicy.validateResolvedAddresses(currentUri);
			HttpRequest request = HttpRequest.newBuilder().uri(currentUri).timeout(Duration.ofSeconds(configuration.timeoutSeconds())).header("User-Agent", configuration.userAgentFor(currentUri))
					.header("Accept", "text/html,application/xhtml+xml," + "application/xml,text/xml," + "text/plain;q=0.9," + "application/json;q=0.8")
					// Advertise only encodings this class explicitly decodes.
					.header("Accept-Encoding", "gzip, deflate").GET().build();
			final HttpResponse<InputStream> response;
			try {
				// Do not buffer an untrusted response into a byte[] before enforcing
				// maxResponseBytes. The body is consumed through a bounded reader below.
				response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
			} catch (IOException exception) {
				throw new IllegalStateException("Failed to fetch URL: " + currentUri, exception);
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException("Web fetch was interrupted.", exception);
			}
			int statusCode = response.statusCode();
			if (isRedirect(statusCode)) {
				closeQuietly(response.body());
				if (redirectCount >= configuration.maxRedirects()) {
					throw new IllegalStateException("Maximum redirect limit exceeded: " + configuration.maxRedirects());
				}
				String location = response.headers().firstValue("Location").orElseThrow(() -> new IllegalStateException("Redirect response did not contain a Location header."));
				final URI redirectUri;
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
			if (statusCode == 429 && !retriedAfterTooManyRequests) {
				/*
				 * gnu.org, 2026-11-26: four fetches within half a minute; the second to fourth
				 * answered 429 Too Many Requests, including the page listing Emacs releases.
				 * Wait as asked (at most 8 s, 3 s when the server does not say) and ask once more.
				 */
				closeQuietly(response.body());
				retriedAfterTooManyRequests = true;
				redirectCount--;
				sleepQuietly(retryAfterMillis(response.headers().firstValue("Retry-After").orElse("")));
				continue;
			}
			if (statusCode < 200 || statusCode >= 300) {
				closeQuietly(response.body());
				throw new IllegalStateException("Web server returned HTTP " + statusCode + " for " + currentUri);
			}
			String contentType = response.headers().firstValue("Content-Type").orElse("");
			try {
				validateContentType(contentType);
			} catch (RuntimeException exception) {
				closeQuietly(response.body());
				throw exception;
			}
			byte[] body;
			try (InputStream stream = response.body()) {
				body = readLimited(stream, configuration.maxResponseBytes(), "Web response");
			} catch (IOException exception) {
				throw new IllegalStateException("Failed while reading web response from " + currentUri, exception);
			}
			String contentEncoding = response.headers().firstValue("Content-Encoding").orElse("identity");
			body = decodeContentEncoding(body, contentEncoding);
			// Check the decompressed size too, to limit decompression bombs.
			if (body.length > configuration.maxResponseBytes()) {
				throw new IllegalStateException("Decoded web response exceeds the maximum allowed size of " + configuration.maxResponseBytes() + " bytes.");
			}
			Charset charset = determineCharset(contentType);
			String document = new String(body, charset);
			String mediaType = mediaType(contentType);
			if (mediaType.isBlank()) {
				mediaType = "text/html";
			}
			if (looksLikeBinaryContent(document, mediaType)) {
				throw new IllegalStateException(
						"The server returned content that does not appear to be " + "readable text. Content-Type: " + (mediaType.isBlank() ? "(missing)" : mediaType) + "; URL: " + currentUri);
			}
			String title = isHtml(mediaType) ? HtmlTextExtractor.extractTitle(document) : "";
			String text = extractReadableText(document, mediaType, configuration.maxExtractedCharacters());
			if (isHtml(mediaType) && redirectCount < configuration.maxRedirects()) {
				java.util.Optional<URI> htmlRedirect = htmlRedirectTarget(document, currentUri, title, text);
				if (htmlRedirect.isPresent()) {
					// Same checks as an HTTP redirect.
					UrlPolicy.validate(htmlRedirect.get().toString());
					UrlPolicy.validateResolvedAddresses(htmlRedirect.get());
					currentUri = htmlRedirect.get();
					continue;
				}
			}
			if (isHtml(mediaType)) {
				java.util.Optional<URI> newer = newerVersionLink(document, currentUri);
				if (newer.isPresent()) {
					text = text + "\n\n" + NEWER_VERSION_LABEL + " " + newer.get();
				}
			}
			List<String> links = isHtml(mediaType) ? HtmlLinkExtractor.extractLinks(document, currentUri, maxLinks) : List.of();
			return new WebPage(requestedUri.toString(), currentUri.toString(), statusCode, contentType, title, text, links);
		}
	}

	private static final java.util.regex.Pattern META_REFRESH = java.util.regex.Pattern
			.compile("(?is)<meta[^>]+http-equiv\\s*=\\s*[\"']?refresh[\"']?[^>]*content\\s*=\\s*[\"']\\s*\\d+\\s*;\\s*url\\s*=\\s*([^\"'>\\s]+)");
	private static final java.util.regex.Pattern REDIRECT_WORD = java.util.regex.Pattern.compile("(?i)\\bredirect(?:ed|ing)?\\b");

	/**
	 * Pages whose only job is to send the browser elsewhere: a meta refresh, or a
	 * short page titled/saying "redirect" with exactly one link on the same site.
	 * blog.rust-lang.org/releases/latest/ is such a page ("Click here to be
	 * redirected to the latest Rust release announcement"); browsers follow it with
	 * JavaScript, which this client does not run, so the app saw only "Redirect".
	 */
	static java.util.Optional<URI> htmlRedirectTarget(String document, URI base, String title, String text) {
		java.util.regex.Matcher refresh = META_REFRESH.matcher(document);
		if (refresh.find()) {
			return resolveHttp(base, refresh.group(1));
		}
		if (!PageText.isUnreadable(text) || !(REDIRECT_WORD.matcher(Objects.requireNonNullElse(title, "")).find() || REDIRECT_WORD.matcher(Objects.requireNonNullElse(text, "")).find())) {
			return java.util.Optional.empty();
		}
		List<String> links = HtmlLinkExtractor.extractLinks(document, base, 3).stream().distinct().toList();
		if (links.size() != 1) {
			return java.util.Optional.empty();
		}
		java.util.Optional<URI> target = resolveHttp(base, links.getFirst());
		// A redirect page may only send us elsewhere on the same site.
		return target.filter(uri -> uri.getHost() != null && base.getHost() != null && uri.getHost().equalsIgnoreCase(base.getHost()) && !uri.equals(base));
	}

	/** Line added to the page text when the page names its own newer edition. */
	public static final String NEWER_VERSION_LABEL = "Newer version page:";

	private static final java.util.regex.Pattern NEWER_VERSION_NOTICE = java.util.regex.Pattern
			.compile("(?is)new\\s+version\\s+available\\s*:?\\s*(?:<[^a>][^>]*>\\s*)*<a\\s[^>]*href\\s*=\\s*[\"']([^\"']+)[\"']");

	/**
	 * A withdrawn edition that links its replacement: iso.org/standard/74528.html
	 * (ISO/IEC 9899:2018, withdrawn) shows "New version available: <a
	 * href="/standard/82075.html">ISO/IEC 9899:2024</a>". The extracted text keeps
	 * only "ISO/IEC 9899:2024", so the address is added as its own line; the page
	 * itself is not replaced, because a question can be about the old edition.
	 * Same site only.
	 */
	static java.util.Optional<URI> newerVersionLink(String document, URI base) {
		java.util.regex.Matcher notice = NEWER_VERSION_NOTICE.matcher(document);
		if (!notice.find()) {
			return java.util.Optional.empty();
		}
		return resolveHttp(base, notice.group(1)).filter(uri -> uri.getHost() != null && base.getHost() != null && uri.getHost().equalsIgnoreCase(base.getHost()) && !uri.equals(base));
	}

	private static java.util.Optional<URI> resolveHttp(URI base, String value) {
		try {
			URI resolved = base.resolve(value.trim());
			String scheme = Objects.requireNonNullElse(resolved.getScheme(), "");
			return scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https") ? java.util.Optional.of(resolved) : java.util.Optional.empty();
		} catch (RuntimeException exception) {
			return java.util.Optional.empty();
		}
	}

	private byte[] readLimited(InputStream input, int maximumBytes, String description) throws IOException {
		try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			byte[] buffer = new byte[8192];
			int total = 0;
			int read;
			while ((read = input.read(buffer)) != -1) {
				if (read == 0) {
					continue;
				}
				if (read > maximumBytes - total) {
					throw new IllegalStateException(description + " exceeds the maximum allowed size of " + maximumBytes + " bytes.");
				}
				output.write(buffer, 0, read);
				total += read;
			}
			return output.toByteArray();
		}
	}

	private static void closeQuietly(InputStream input) {
		if (input != null) {
			try {
				input.close();
			} catch (IOException ignored) {
				// Closing a discarded redirect/error body must not hide the primary result.
			}
		}
	}

	private byte[] decodeContentEncoding(byte[] body, String contentEncoding) {
		if (body == null || body.length == 0) {
			return body == null ? new byte[0] : body;
		}
		String encoding = contentEncoding == null ? "identity" : contentEncoding.trim().toLowerCase(Locale.ROOT);
		if (encoding.isEmpty() || encoding.equals("identity")) {
			return body;
		}
		// Multiple encodings would need to be decoded in reverse order.
		// Reject them rather than silently passing compressed bytes to the model.
		if (encoding.contains(",")) {
			throw new IllegalStateException("Unsupported multiple Content-Encoding values: " + encoding);
		}
		try {
			if (encoding.equals("gzip") || encoding.equals("x-gzip")) {
				return readDecodedStream(new GZIPInputStream(new ByteArrayInputStream(body)));
			}
			if (encoding.equals("deflate")) {
				return readDecodedStream(new InflaterInputStream(new ByteArrayInputStream(body)));
			}
		} catch (IOException exception) {
			throw new IllegalStateException("Could not decompress the HTTP response (Content-Encoding: " + encoding + ").", exception);
		}
		throw new IllegalStateException("Unsupported HTTP Content-Encoding: " + encoding + ". Supported encodings are identity, gzip and deflate.");
	}

	private byte[] readDecodedStream(java.io.InputStream input) throws IOException {
		try (java.io.InputStream stream = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			byte[] buffer = new byte[8192];
			int total = 0;
			int read;
			while ((read = stream.read(buffer)) != -1) {
				if (read == 0) {
					continue;
				}
				if (read > configuration.maxResponseBytes() - total) {
					throw new IllegalStateException("Decompressed response exceeds the maximum allowed " + "size of " + configuration.maxResponseBytes() + " bytes.");
				}
				output.write(buffer, 0, read);
				total += read;
			}
			return output.toByteArray();
		}
	}

	private boolean looksLikeBinaryContent(String document, String mediaType) {
		if (document == null || document.isEmpty()) {
			return false;
		}
		if (isHtml(mediaType) || isXml(mediaType) || mediaType.equals("text/plain") || mediaType.equals("application/json")) {
			// Some text documents legitimately contain replacement characters.
			// Check for control bytes rather than rejecting them all.
			int inspected = Math.min(document.length(), 4096);
			int suspicious = 0;
			for (int i = 0; i < inspected; i++) {
				char ch = document.charAt(i);
				if ((ch < 0x20 && ch != '\n' && ch != '\r' && ch != '\t') || ch == 0x7F) {
					suspicious++;
				}
			}
			return inspected > 0 && suspicious > Math.max(3, inspected / 100);
		}
		return false;
	}

	private boolean isRedirect(int statusCode) {
		return statusCode == 301 || statusCode == 302 || statusCode == 303 || statusCode == 307 || statusCode == 308;
	}

	private void validateContentType(String contentType) {
		if (contentType == null || contentType.isBlank()) {
			return;
		}
		String type = mediaType(contentType);
		if (!isHtml(type) && !isXml(type) && !type.equals("text/plain") && !type.equals("application/json")) {
			throw new IllegalStateException("Unsupported web content type: " + type);
		}
	}

	static String mediaType(String contentType) {
		return contentType == null ? "" : contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
	}

	static boolean isHtml(String mediaType) {
		return "text/html".equals(mediaType) || "application/xhtml+xml".equals(mediaType);
	}

	static boolean isXml(String mediaType) {
		return "application/xml".equals(mediaType) || "text/xml".equals(mediaType) || "application/rss+xml".equals(mediaType) || "application/atom+xml".equals(mediaType);
	}

	static String extractReadableText(String document, String mediaType, int maxCharacters) {
		if (maxCharacters < 1) {
			throw new IllegalArgumentException("maxCharacters must be at least 1");
		}
		if (isHtml(mediaType)) {
			return HtmlTextExtractor.extractText(document, maxCharacters);
		}
		String text = document == null ? "" : document;
		if (isXml(mediaType)) {
			// Keep element names such as <release> and <latest> so structured
			// version metadata remains interpretable.
			text = text.replaceAll("(?s)<!--.*?-->", " ").replaceAll("(?s)<\\?xml[^>]*\\?>", " ").replaceAll("(?s)<!DOCTYPE[^>]*>", " ");
		}
		text = text.replaceAll("[\\r\\n\\t]+", " ").replaceAll("\\s{2,}", " ").trim();
		if (text.length() > maxCharacters) {
			return text.substring(0, maxCharacters).trim();
		}
		return text;
	}

	private Charset determineCharset(String contentType) {
		if (contentType != null) {
			String[] parameters = contentType.split(";");
			for (String parameter : parameters) {
				String trimmed = parameter.trim();
				if (!trimmed.toLowerCase(Locale.ROOT).startsWith("charset=")) {
					continue;
				}
				String charsetName = trimmed.substring("charset=".length()).trim().replace("\"", "").replace("'", "");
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