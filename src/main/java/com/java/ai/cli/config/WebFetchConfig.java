package com.java.ai.cli.config;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * @param contactEmail optional; sent only to Wikimedia sites, see {@link #userAgentFor(URI)}
 */
public record WebFetchConfig(String userAgent, int timeoutSeconds, int maxResponseBytes, int maxExtractedCharacters, int maxRedirects, String contactEmail) {

	public WebFetchConfig(String userAgent, int timeoutSeconds, int maxResponseBytes, int maxExtractedCharacters, int maxRedirects) {
		this(userAgent, timeoutSeconds, maxResponseBytes, maxExtractedCharacters, maxRedirects, null);
	}

	public WebFetchConfig {
		Objects.requireNonNull(userAgent, "userAgent must not be null");
		if (userAgent.isBlank()) {
			throw new IllegalArgumentException("userAgent must not be blank");
		}
		if (timeoutSeconds < 1) {
			throw new IllegalArgumentException("timeoutSeconds must be at least 1");
		}
		if (maxResponseBytes < 1) {
			throw new IllegalArgumentException("maxResponseBytes must be at least 1");
		}

		if (maxExtractedCharacters < 1) {
			throw new IllegalArgumentException("maxExtractedCharacters must be at least 1");
		}

		if (maxRedirects < 0) {
			throw new IllegalArgumentException("maxRedirects must not be negative");
		}
	}

	/** A plain email address: nothing that could break or extend the header. */
	private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");

	/**
	 * Wikimedia sites. On 2026-11-25 Wikipedia answered 403 without a contact email in
	 * the User-Agent and 200 with one, while oracle.com answered 403 with the email and
	 * 200 without. So the email goes only to these sites, which require it; every other
	 * site gets the plain user agent and never sees the address.
	 */
	private static final List<String> WIKIMEDIA_DOMAINS = List.of("wikipedia.org", "wikimedia.org", "wiktionary.org", "wikidata.org", "wikiquote.org", "wikibooks.org",
			"wikisource.org", "wikinews.org", "wikiversity.org", "wikivoyage.org", "mediawiki.org");

	/** The User-Agent for one request (each redirect hop is decided again). */
	public String userAgentFor(URI uri) {
		String host = uri == null || uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
		boolean wikimedia = WIKIMEDIA_DOMAINS.stream().anyMatch(domain -> host.equals(domain) || host.endsWith("." + domain));
		return wikimedia ? userAgentWithContact(userAgent, contactEmail) : userAgent;
	}

	/**
	 * "JavaAiCli/0.0.1" plus "(you@example.com)" when a contact email is set.
	 * Wikipedia refuses clients that give no contact: on 2026-11-24 every variant
	 * with a URL as contact got 403 and "JavaAiCli/0.0.1 (email)" got 200. Anything
	 * that is not a plain email address is ignored, so a value from .env can never
	 * inject other header text.
	 */
	public static String userAgentWithContact(String userAgent, String contact) {
		if (contact == null || !EMAIL.matcher(contact.strip()).matches()) {
			return userAgent;
		}
		return userAgent + " (" + contact.strip() + ")";
	}
}
