package com.java.ai.cli.agent.answer;

import com.java.ai.cli.agent.evidence.FetchedPages;
import com.java.ai.cli.agent.question.QuestionClassifier;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.MessageRole;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The "Sources" section of an answer, generated from the turn's actual web-tool results, never from the
 * model's own claims about what it read.
 */
public final class SourceCitations {

	private SourceCitations() {
	}

	public static final String APP_SOURCES_HEADER = "Sources (generated from this turn's actual web-tool results)";

	/*
	 * Footers the application appends to answers. They are stripped from earlier
	 * assistant turns before the history is sent to the model: a small model copies
	 * them verbatim as a template and then invents URLs and "fetched" pages for a
	 * turn in which no tool ran.
	 */
	public static final Pattern APP_FOOTER_START = Pattern.compile("(?m)^(?:" + Pattern.quote(APP_SOURCES_HEADER) + "|Sources inspected:|Sources collected \\(not yet verified)");

	/*
	 * Also "Source: https://..." lines and the app's evidence wording ("is the latest
	 * current release"): on 2026-11-24, asked "What about others", qwen2.5-coder:3b
	 * imitated earlier evidence-built answers with no tool call at all and invented
	 * "Spring Boot 3.0.4 ... Source: https://spring.io/projects/spring-boot".
	 */
	public static final Pattern FABRICATED_PROVENANCE = Pattern.compile("(?im)" + Pattern.quote(APP_SOURCES_HEADER)
			+ "|pages fetched and inspected\\s*\\(\\d+\\)|distinct search results returned\\s*\\(\\d+\\)|^\\s*Sources?:[^\\n]*https?://|\\bis the latest current release\\b");

	public static String appendFetchedSourceCitation(String answer, List<Message> history) {
		/*
		 * A model-authored bibliography is untrusted output. Rebuild it from this
		 * turn's actual tool messages instead of merely appending one genuine URL to
		 * whatever URLs the model invented. Search results and fetched pages are
		 * deliberately tracked and displayed as different evidence classes.
		 */
		LinkedHashMap<String, SourceEvidence> searchResults = new LinkedHashMap<>();
		LinkedHashMap<String, SourceEvidence> fetchedPages = new LinkedHashMap<>();
		Pattern searchResultPattern = Pattern.compile("(?m)^\\s*\\d+\\.\\s*(.+)\\RURL:\\s*(https?://[^\\s<>\\\"']+)");
		Pattern titlePattern = Pattern.compile("(?im)^Title:\\s*(.+)$");
		Pattern urlPattern = Pattern.compile("(?im)^URL:\\s*(https?://[^\\s<>\\\"']+)");
		Pattern statusPattern = Pattern.compile("(?im)^HTTP status:\\s*(\\d{3})\\s*$");
		Pattern sourceHeadingPattern = Pattern
				.compile("(?im)^\\s*(?:#{1,6}\\s*)?(?:\\*\\*)?(?:sources searched|sources consulted|sources|references|citations|web sources|source list)(?=\\s*(?::|\\*\\*|$)).*$");
		Pattern markdownLinkPattern = Pattern.compile("\\[([^\\]]+)\\]\\((https?://[^\\s)]+)\\)");
		Pattern rawUrlPattern = Pattern.compile("(?i)https?://[^\\s<>\\\"']+");
		for (Message message : history) {
			if (message.role() != MessageRole.TOOL || message.content() == null || message.content().isBlank()) {
				continue;
			}
			String toolText = message.content();
			boolean isSearchOutput = toolText.contains("Search engine:") && FetchedPages.RESULT_COUNT_PATTERN.matcher(toolText).find();
			if (isSearchOutput) {
				Matcher resultMatcher = searchResultPattern.matcher(toolText);
				while (resultMatcher.find()) {
					String title = FetchedPages.cleanSourceTitle(resultMatcher.group(1));
					String url = FetchedPages.cleanSourceUrl(resultMatcher.group(2));
					String key = FetchedPages.normalizeSourceUrl(url);
					if (key != null) {
						searchResults.putIfAbsent(key, new SourceEvidence(title, url));
					}
				}
			}
			Matcher statusMatcher = statusPattern.matcher(toolText);
			Matcher fetchedUrlMatcher = urlPattern.matcher(toolText);
			if (statusMatcher.find() && fetchedUrlMatcher.find()) {
				try {
					int status = Integer.parseInt(statusMatcher.group(1));
					if (status >= 200 && status < 300) {
						String url = FetchedPages.cleanSourceUrl(fetchedUrlMatcher.group(1));
						String key = FetchedPages.normalizeSourceUrl(url);
						if (key != null) {
							Matcher titleMatcher = titlePattern.matcher(toolText);
							String title = titleMatcher.find() ? FetchedPages.cleanSourceTitle(titleMatcher.group(1)) : "Fetched web page";
							fetchedPages.putIfAbsent(key, new SourceEvidence(title, url));
						}
					}
				} catch (NumberFormatException ignored) {
					// Malformed status lines are not evidence of a successful fetch.
				}
			}
		}
		String content = Objects.requireNonNullElse(answer, "").trim();
		Matcher heading = sourceHeadingPattern.matcher(content);
		if (heading.find()) {
			content = content.substring(0, heading.start()).stripTrailing();
		}
		/*
		 * Body citations must point to fetched pages; search-result snippets are not
		 * page evidence.
		 */
		Matcher markdownLink = markdownLinkPattern.matcher(content);
		StringBuffer linkedText = new StringBuffer();
		while (markdownLink.find()) {
			String linkUrl = FetchedPages.cleanSourceUrl(markdownLink.group(2));
			String key = FetchedPages.normalizeSourceUrl(linkUrl);
			/*
			 * This CLI prints plain terminal text rather than rendering Markdown. Keeping
			 * [title](URL) makes terminal auto-linkers include the Markdown closing
			 * parenthesis in the clickable URL. Render a readable title and the bare URL
			 * instead; the URL itself must not be wrapped in punctuation.
			 */
			String replacement = key != null && fetchedPages.containsKey(key) ? markdownSafe(markdownLink.group(1)) + " — " + linkUrl : markdownLink.group(1);
			markdownLink.appendReplacement(linkedText, Matcher.quoteReplacement(replacement));
		}
		markdownLink.appendTail(linkedText);
		content = linkedText.toString();
		Matcher rawUrl = rawUrlPattern.matcher(content);
		StringBuffer cleanBody = new StringBuffer();
		while (rawUrl.find()) {
			String rawValue = rawUrl.group();
			String candidate = FetchedPages.cleanSourceUrl(rawValue);
			String key = FetchedPages.normalizeSourceUrl(candidate);
			/*
			 * Match using the normalized URL, but preserve sentence punctuation consumed by
			 * the raw-URL regex. For example, the semicolon in
			 * "I verified https://example.com; it says ..." must remain in the text.
			 */
			String trailingPunctuation = rawValue.substring(candidate.length());
			String replacement = key != null && fetchedPages.containsKey(key) ? candidate + trailingPunctuation : "";
			rawUrl.appendReplacement(cleanBody, Matcher.quoteReplacement(replacement));
		}
		rawUrl.appendTail(cleanBody);
		content = cleanBody.toString().replaceAll("[ \\t]{2,}", " ").replaceAll("(?m)[ \\t]+$", "").trim();
		StringBuilder result = new StringBuilder(content);
		if (!fetchedPages.isEmpty() || !searchResults.isEmpty()) {
			if (!result.isEmpty()) {
				result.append("\n\n");
			}
			result.append(APP_SOURCES_HEADER);
			if (!fetchedPages.isEmpty()) {
				result.append("\n\nPages fetched and inspected (").append(fetchedPages.size()).append("):");
				for (SourceEvidence source : fetchedPages.values()) {
					result.append("\n- ").append(FetchedPages.cleanSourceTitle(source.title())).append("\n  URL: ").append(source.url());
				}
			} else {
				result.append("\n\nPages fetched and inspected: 0. Search-result snippets are not verified page content.");
			}
			if (!searchResults.isEmpty()) {
				List<SourceEvidence> notFetched = searchResults.entrySet().stream().filter(entry -> !fetchedPages.containsKey(entry.getKey())).map(Map.Entry::getValue).toList();
				long overlap = searchResults.keySet().stream().filter(fetchedPages::containsKey).count();
				result.append("\n\nDistinct search results returned (").append(searchResults.size()).append("):");
				if (overlap > 0)
					result.append("\n").append(overlap).append(" also listed above as fetched page(s)");
				if (!notFetched.isEmpty()) {
					result.append("\nOther returned results not fetched:");
					int count = 0;
					for (SourceEvidence source : notFetched) {
						if (count == 10) {
							result.append("\n- ").append(notFetched.size() - count).append(" additional result(s) not listed");
							break;
						}
						result.append("\n- ").append(FetchedPages.cleanSourceTitle(source.title())).append("\n  URL: ").append(source.url());
						count++;
					}
				} else if (overlap == 0) {
					result.append("\nno unique URL available to list");
				}
			}
		}
		String originalQuestion = history.stream().filter(message -> message.role() == MessageRole.USER).map(Message::content).findFirst().orElse("");
		int requestedSources = QuestionClassifier.requestedSourceCount(originalQuestion);
		if (requestedSources > 0 && requestedSources > fetchedPages.size()) {
			result.append("\n\nVerification limit: you requested ").append(requestedSources).append(" sources, but only ").append(fetchedPages.size())
					.append(" distinct page(s) were successfully fetched and inspected in this turn. Search results listed above were not individually opened or verified.");
		}
		return result.toString().trim();
	}

	public static String markdownSafe(String value) {
		return FetchedPages.cleanSourceTitle(value).replace("[", "\\[").replace("]", "\\]");
	}

	public static record SourceEvidence(String title, String url) {}

	public static String stripApplicationFooter(String content) {
		String text = Objects.requireNonNullElse(content, "");
		Matcher footer = APP_FOOTER_START.matcher(text);
		return footer.find() ? text.substring(0, footer.start()).stripTrailing() : text;
	}

	/**
	 * True when the model wrote research provenance (the application's bibliography
	 * header, "Pages fetched and inspected (N)", ...) although no web tool ran in
	 * this turn. That text can only be fabricated.
	 */
	public static boolean hasFabricatedProvenance(String answer) {
		return FABRICATED_PROVENANCE.matcher(Objects.requireNonNullElse(answer, "")).find();
	}
}
