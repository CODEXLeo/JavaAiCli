package com.java.ai.cli.web;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class HtmlLinkExtractor {

	private static final Pattern LINK_PATTERN = Pattern.compile("(?is)<a\\b[^>]*?\\bhref\\s*=\\s*" + "(?:\"([^\"]*)\"|'([^']*)'|" + "([^\\s>]+))");

	private HtmlLinkExtractor() {
	}

	public static List<String> extractLinks(String html, URI baseUri, int maxLinks) {
		if (html == null) {
			throw new IllegalArgumentException("html must not be null");
		}

		if (baseUri == null) {
			throw new IllegalArgumentException("baseUri must not be null");
		}

		if (maxLinks < 1) {
			throw new IllegalArgumentException("maxLinks must be at least 1");
		}
		Set<String> links = new LinkedHashSet<>();
		Matcher matcher = LINK_PATTERN.matcher(html);
		while (matcher.find() && links.size() < maxLinks) {
			String rawHref = firstNonNull(matcher.group(1), matcher.group(2), matcher.group(3));
			if (rawHref == null || rawHref.isBlank()) {
				continue;
			}
			String href = decodeBasicHtmlEntities(rawHref.trim());
			if (href.isBlank() || href.startsWith("#")) {
				continue;
			}

			URI resolved;

			try {
				resolved = baseUri.resolve(href);
			} catch (IllegalArgumentException exception) {

				continue;
			}
			String scheme = resolved.getScheme();
			if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
				continue;
			}
			if (resolved.getHost() == null || resolved.getHost().isBlank()) {
				continue;
			}

			/*
			 * Fragments identify a location inside the same document. They do not represent
			 * another page.
			 */
			try {
				resolved = new URI(resolved.getScheme(), resolved.getUserInfo(), resolved.getHost(), resolved.getPort(), resolved.getPath(), resolved.getQuery(), null);
			} catch (Exception exception) {

				continue;
			}

			links.add(resolved.toString());
		}
		return List.copyOf(new ArrayList<>(links));
	}

	private static String firstNonNull(String first, String second, String third) {
		if (first != null) {
			return first;
		}

		if (second != null) {
			return second;
		}

		return third;
	}

	private static String decodeBasicHtmlEntities(String value) {

		return value.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">");
	}
}