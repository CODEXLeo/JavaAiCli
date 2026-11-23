package com.java.ai.cli.web;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts readable text from static HTML without executing remote JavaScript.
 *
 * Metadata descriptions and JSON-LD are retained because some sites put useful
 * summaries there. Script bundles and hydration state are not treated as
 * readable page content.
 */
public final class HtmlTextExtractor {

	private static final Pattern TITLE_PATTERN = Pattern.compile("(?is)<title\\b[^>]*>(.*?)</title>");
	private static final Pattern META_TAG_PATTERN = Pattern.compile("(?is)<meta\\b[^>]*>");
	private static final Pattern ATTRIBUTE_PATTERN = Pattern.compile("(?is)([a-z_:][-a-z0-9_:.]*)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");
	private static final Pattern JSON_LD_PATTERN = Pattern
			.compile("(?is)<script\\b(?=[^>]*\\btype\\s*=\\s*(?:\"application/ld\\+json\"|'application/ld\\+json'|application/ld\\+json))[^>]*>(.*?)</script>");
	private static final Pattern SCRIPT_STYLE_TEMPLATE_PATTERN = Pattern.compile("(?is)<(script|style|template)\\b[^>]*>.*?</\\1\\s*>");
	private static final Pattern TAG_PATTERN = Pattern.compile("(?is)<[^>]+>");
	private static final Pattern NUMERIC_ENTITY_PATTERN = Pattern.compile("&#(x[0-9a-fA-F]+|[0-9]+);");

	private HtmlTextExtractor() {
	}

	public static String extractTitle(String html) {
		if (html == null || html.isBlank()) {
			return "";
		}
		Matcher matcher = TITLE_PATTERN.matcher(html);
		if (!matcher.find()) {
			return "";
		}
		String title = TAG_PATTERN.matcher(matcher.group(1)).replaceAll(" ");
		return normalizeText(decodeHtmlEntities(title));
	}

	public static String extractText(String html, int maxCharacters) {
		if (html == null || html.isBlank()) {
			return "";
		}
		if (maxCharacters < 1) {
			throw new IllegalArgumentException("maxCharacters must be at least 1");
		}
		List<String> fragments = new ArrayList<>();
		// Metadata may remain useful even when visible content is rendered by JS.
		addMetaDescriptions(html, fragments);
		addJsonLdText(html, fragments);
		String visibleHtml = html.replaceAll("(?is)<noscript\\b[^>]*>(.*?)</noscript>", " $1 ");
		visibleHtml = SCRIPT_STYLE_TEMPLATE_PATTERN.matcher(visibleHtml).replaceAll(" ");
		visibleHtml = visibleHtml.replaceAll("(?is)<svg\\b[^>]*>.*?</svg\\s*>", " ");
		visibleHtml = TAG_PATTERN.matcher(visibleHtml).replaceAll(" ");
		String visibleText = normalizeText(decodeHtmlEntities(visibleHtml));
		if (!visibleText.isBlank()) {
			fragments.add(visibleText);
		}
		String text = normalizeText(String.join(" ", fragments));
		if (text.length() > maxCharacters) {
			return text.substring(0, maxCharacters).trim();
		}
		return text;
	}

	private static void addMetaDescriptions(String html, List<String> fragments) {
		Matcher tags = META_TAG_PATTERN.matcher(html);
		while (tags.find()) {
			String tag = tags.group();
			String name = "";
			String property = "";
			String content = "";
			Matcher attributes = ATTRIBUTE_PATTERN.matcher(tag);
			while (attributes.find()) {
				String value = firstNonNull(attributes.group(2), attributes.group(3), attributes.group(4));

				if (value == null) {
					continue;
				}
				switch (attributes.group(1).toLowerCase(java.util.Locale.ROOT)) {
				case "name" -> name = value;
				case "property" -> property = value;
				case "content" -> content = value;
				default -> {
					// Other metadata attributes are not readable text.
				}
				}
			}
			String key = (name + " " + property).toLowerCase(java.util.Locale.ROOT);
			boolean usefulMetadata = key.contains("description") || key.equals("og:title") || key.equals("twitter:title");
			if (!content.isBlank() && usefulMetadata) {
				String decoded = normalizeText(decodeHtmlEntities(content));
				if (!decoded.isBlank()) {
					fragments.add(decoded);
				}
			}
		}
	}

	private static void addJsonLdText(String html, List<String> fragments) {
		Matcher matcher = JSON_LD_PATTERN.matcher(html);
		while (matcher.find()) {
			String json = normalizeText(decodeHtmlEntities(matcher.group(1)));
			if (!json.isBlank()) {
				fragments.add(json);
			}
		}
	}

	private static String firstNonNull(String first, String second, String third) {
		if (first != null) {
			return first;
		}
		return second != null ? second : third;
	}

	private static String normalizeText(String value) {
		return value == null ? "" : value.replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
	}

	private static String decodeHtmlEntities(String value) {
		String result = value.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&nbsp;", " ");
		Matcher matcher = NUMERIC_ENTITY_PATTERN.matcher(result);
		StringBuffer buffer = new StringBuffer();
		while (matcher.find()) {
			String raw = matcher.group(1);
			try {
				int codePoint = raw.startsWith("x") || raw.startsWith("X") ? Integer.parseInt(raw.substring(1), 16) : Integer.parseInt(raw, 10);
				String replacement = Character.isValidCodePoint(codePoint) ? new String(Character.toChars(codePoint)) : " ";
				matcher.appendReplacement(buffer, Matcher.quoteReplacement(replacement));
			} catch (NumberFormatException exception) {
				matcher.appendReplacement(buffer, " ");
			}
		}
		matcher.appendTail(buffer);
		return buffer.toString();
	}
}