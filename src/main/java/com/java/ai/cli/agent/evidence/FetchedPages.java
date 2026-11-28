package com.java.ai.cli.agent.evidence;

import com.java.ai.cli.agent.evidence.FetchedPages;

import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.MessageRole;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the web-tool results recorded in a conversation: which pages were fetched successfully, their
 * URLs and text, and the messages that belong to the current turn.
 */
public final class FetchedPages {

	private FetchedPages() {
	}

	public static final Pattern RESULT_COUNT_PATTERN = Pattern.compile("(?im)^Results:\\s*(\\d+)\\s*$");

	public static final Pattern HTTP_STATUS_PATTERN = Pattern.compile("(?im)^HTTP status:\\s*(\\d{3})\\s*$");

	public static boolean isWebResearchTool(String name) {
		return "web_search".equals(name) || "web_fetch".equals(name) || "web_crawler".equals(name);
	}

	/** First line of a tool error, shortened for the debug log. */
	public static String firstLine(String text) {
		String line = Objects.requireNonNullElse(text, "").strip().lines().findFirst().orElse("");
		return line.length() > 200 ? line.substring(0, 200) + "..." : line;
	}

	public static boolean isWebResearchToolOutput(String content) {
		if (content == null || content.isBlank())
			return false;
		if (content.contains("Search engine:") && RESULT_COUNT_PATTERN.matcher(content).find())
			return true;
		return HTTP_STATUS_PATTERN.matcher(content).find() && URL_PATTERN.matcher(content).find();
	}

	public static String cleanSourceUrl(String url) {
		String cleaned = Objects.requireNonNullElse(url, "").trim();
		// Strip sentence/markup punctuation, but do not destroy balanced parentheses
		// that are legitimately part of a URL path.
		while (!cleaned.isEmpty() && ",.;>".indexOf(cleaned.charAt(cleaned.length() - 1)) >= 0) {
			cleaned = cleaned.substring(0, cleaned.length() - 1);
		}
		while (cleaned.endsWith(")") && countCharacter(cleaned, ')') > countCharacter(cleaned, '(')) {
			cleaned = cleaned.substring(0, cleaned.length() - 1);
		}
		return cleaned;
	}

	public static int countCharacter(String value, char target) {
		int count = 0;
		for (int i = 0; i < value.length(); i++) {
			if (value.charAt(i) == target) {
				count++;
			}
		}
		return count;
	}

	public static String cleanSourceTitle(String title) {
		String cleaned = Objects.requireNonNullElse(title, "Web page").replaceAll("[\\r\\n\\t\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
		return cleaned.isBlank() ? "Web page" : cleaned;
	}

	public static String hostOfUrl(String value) {
		try {
			return Objects.requireNonNullElse(URI.create(Objects.requireNonNullElse(value, "")).getHost(), "").toLowerCase(Locale.ROOT);
		} catch (RuntimeException exception) {
			return "";
		}
	}

	/**
	 * Canonical identity for de-duplication; meaningful query parameters are
	 * retained.
	 */
	public static String normalizeSourceUrl(String value) {
		try {
			URI uri = URI.create(cleanSourceUrl(value));
			String scheme = uri.getScheme();
			String host = uri.getHost();
			if (scheme == null || host == null || uri.getUserInfo() != null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https")))
				return null;
			scheme = scheme.toLowerCase(Locale.ROOT);
			host = host.toLowerCase(Locale.ROOT);
			int port = uri.getPort();
			if ((scheme.equals("http") && port == 80) || (scheme.equals("https") && port == 443))
				port = -1;
			String path = uri.normalize().getRawPath();
			if (path == null || path.isBlank())
				path = "/";
			String query = uri.getRawQuery();
			if (query != null && !query.isBlank()) {
				List<String> parameters = new ArrayList<>();
				for (String parameter : query.split("&")) {
					String name = parameter.split("=", 2)[0].toLowerCase(Locale.ROOT);
					if (name.startsWith("utm_") || Set.of("gclid", "fbclid", "dclid", "msclkid", "mc_cid", "mc_eid").contains(name))
						continue;
					parameters.add(parameter);
				}
				parameters.sort(String.CASE_INSENSITIVE_ORDER);
				query = parameters.isEmpty() ? null : String.join("&", parameters);
			}
			return scheme + "://" + host + (port < 0 ? "" : ":" + port) + path + (query == null ? "" : "?" + query);
		} catch (IllegalArgumentException exception) {
			return null;
		}
	}

	/** (URL, tool output) of every HTTP 2xx fetch in this turn's history. */
	public static List<Map.Entry<String, String>> successfulFetchedPages(List<Message> history) {
		List<Map.Entry<String, String>> pages = new ArrayList<>();
		for (Message message : history) {
			if (message.role() != MessageRole.TOOL || message.content() == null || message.content().isBlank()) {
				continue;
			}
			Matcher statusMatcher = HTTP_STATUS_PATTERN.matcher(message.content());
			Matcher urlMatcher = URL_PATTERN.matcher(message.content());
			if (!statusMatcher.find() || !urlMatcher.find()) {
				continue;
			}
			try {
				int status = Integer.parseInt(statusMatcher.group(1));
				if (status < 200 || status >= 300) {
					continue;
				}
			} catch (NumberFormatException ignored) {
				continue;
			}
			pages.add(Map.entry(cleanSourceUrl(urlMatcher.group(1)), message.content()));
		}
		return pages;
	}

	public static String extractResultCount(String result) {
		Matcher matcher = RESULT_COUNT_PATTERN.matcher(result);
		if (matcher.find()) {
			return matcher.group(1);
		}
		return "unavailable";
	}

	public static boolean hasSubstantiveFetchedText(String toolContent) {
		if (toolContent == null || toolContent.isBlank()) {
			return false;
		}
		StringBuilder body = new StringBuilder();
		for (String line : toolContent.split("\\R")) {
			String trimmed = line.trim();
			if (trimmed.matches("(?i)^(?:URL|Final URL|Requested URL|HTTP status|Content-Type|Title):.*$")) {
				continue;
			}
			if (!trimmed.isBlank()) {
				body.append(trimmed).append(' ');
			}
		}
		String readableBody = body.toString().trim();
		if (readableBody.isBlank()) {
			return false;
		}
		int words = readableBody.split("\\s+").length;
		// Concise official release pages can be useful, but a title-only
		// JavaScript shell is not sufficient evidence. Metadata formatting varies,
		// so do not require a blank line between the title and body.
		return readableBody.length() >= 80 && words >= 12;
	}

	public static boolean hasSuccessfulHttpFetch(List<Message> history) {
		for (Message message : history) {
			if (message.role() != MessageRole.TOOL || message.content() == null) {
				continue;
			}
			Matcher matcher = HTTP_STATUS_PATTERN.matcher(message.content());
			if (!matcher.find()) {
				continue;
			}
			try {
				int status = Integer.parseInt(matcher.group(1));
				if (status >= 200 && status < 300) {
					return true;
				}
			} catch (NumberFormatException ignored) {
				// Invalid status metadata is not a successful HTTP response.
			}
		}
		return false;
	}

	/**
	 * Returns a live view of messages belonging to the current user turn. Callers
	 * must not retain the view across structural mutations to the parent list; use
	 * it immediately for evidence inspection or response storage.
	 */
	public static List<Message> currentTurnHistory(List<Message> history, int turnStartIndex) {
		int start = Math.max(0, Math.min(turnStartIndex, history.size()));
		return history.subList(start, history.size());
	}

	public static boolean hasSuccessfulFetchedPage(List<Message> history) {
		for (Message message : history) {
			if (message.role() != MessageRole.TOOL || message.content() == null) {
				continue;
			}
			Matcher matcher = HTTP_STATUS_PATTERN.matcher(message.content());
			if (!matcher.find()) {
				continue;
			}
			try {
				int status = Integer.parseInt(matcher.group(1));
				if (status >= 200 && status < 300 && URL_PATTERN.matcher(message.content()).find()) {
					return true;
				}
			} catch (NumberFormatException ignored) {
				// Malformed status is not evidence.
			}
		}
		return false;
	}

	public static final Pattern URL_PATTERN = Pattern.compile("(?im)^URL:\\s*(https?://[^\\s<>\"']+)");
}
