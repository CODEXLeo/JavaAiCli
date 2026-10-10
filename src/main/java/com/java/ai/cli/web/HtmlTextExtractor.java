package com.java.ai.cli.web;

public final class HtmlTextExtractor {

	private HtmlTextExtractor() {
	}

	public static String extractTitle(String html) {
		if (html == null || html.isBlank()) {
			return "";
		}
		String withoutScripts = removeScriptsAndStyles(html);
		java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(?is)<title[^>]*>(.*?)</title>").matcher(withoutScripts);
		if (!matcher.find()) {
			return "";
		}
		return normalizeText(decodeHtmlEntities(matcher.group(1)));
	}

	public static String extractText(String html, int maxCharacters) {
		if (html == null || html.isBlank()) {
			return "";
		}

		if (maxCharacters < 1) {
			throw new IllegalArgumentException("maxCharacters must be at least 1");
		}

		String text = removeScriptsAndStyles(html);
		text = text.replaceAll("(?is)<noscript[^>]*>.*?</noscript>", " ");
		text = text.replaceAll("(?is)<svg[^>]*>.*?</svg>", " ");
		text = text.replaceAll("(?is)<[^>]+>", " ");
		text = decodeHtmlEntities(text);
		text = normalizeText(text);
		if (text.length() > maxCharacters) {
			return text.substring(0, maxCharacters);
		}

		return text;
	}

	private static String removeScriptsAndStyles(String html) {
		String result = html;
		result = result.replaceAll("(?is)<script[^>]*>.*?</script>", " ");
		result = result.replaceAll("(?is)<style[^>]*>.*?</style>", " ");
		result = result.replaceAll("(?is)<template[^>]*>.*?</template>", " ");
		return result;
	}

	private static String normalizeText(String value) {
		return value.replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
	}

	private static String decodeHtmlEntities(String value) {
		String result = value;
		result = result.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&nbsp;", " ");
		result = decodeNumericEntities(result);
		return result;
	}

	private static String decodeNumericEntities(String value) {
		java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("&#(x[0-9a-fA-F]+|[0-9]+);");
		java.util.regex.Matcher matcher = pattern.matcher(value);
		StringBuffer buffer = new StringBuffer();
		while (matcher.find()) {
			String raw = matcher.group(1);
			int codePoint;

			try {
				if (raw.startsWith("x") || raw.startsWith("X")) {
					codePoint = Integer.parseInt(raw.substring(1), 16);
				} else {
					codePoint = Integer.parseInt(raw, 10);
				}
				if (!Character.isValidCodePoint(codePoint)) {
					matcher.appendReplacement(buffer, " ");
					continue;
				}
				String replacement = new String(Character.toChars(codePoint));
				matcher.appendReplacement(buffer, java.util.regex.Matcher.quoteReplacement(replacement));
			} catch (NumberFormatException exception) {
				matcher.appendReplacement(buffer, " ");
			}
		}

		matcher.appendTail(buffer);

		return buffer.toString();
	}
}