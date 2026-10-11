
package com.java.ai.cli.agent;

import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.tool.ToolResult;

public final class ResearchBudget {

	public static final int MAX_SEARCHES = 2;
	public static final int MAX_FETCHES = 2;
	private static final Pattern RESULT_COUNT = Pattern.compile("(?im)^Results:\\s*(\\d+)\\s*$");
	private static final Pattern HTTP_STATUS = Pattern.compile("(?im)^HTTP status:\\s*(\\d{3})\\s*$");
	private static final Pattern TITLE = Pattern.compile("(?im)^Title:\\s*(.+?)\\s*$");
	private static final Pattern ISO_DATE = Pattern.compile("\\b(20\\d{2}-\\d{2}-\\d{2})\\b");
	private static final Pattern VERSION = Pattern.compile("\\b(?:JDK|Java\\s+SE|Java)\\s*(\\d{1,2})\\b", Pattern.CASE_INSENSITIVE);
	private static final Set<String> STOP_WORDS = Set.of("the", "and", "for", "with", "from", "that", "this", "what", "when", "where", "which", "who", "how", "does", "are", "was", "were", "latest",
			"official", "verify", "using", "have", "has", "been", "into", "about");

	public record Decision(boolean allowed, String reason) {}

	public record Evidence(String title, int httpStatus, String publicationDate, boolean stale, boolean directlyRelevant, String assessment) {}

	private final String question;
	private final Set<String> executedTargets = new HashSet<>();
	private final List<Evidence> evidence = new ArrayList<>();
	private final Set<String> currentReleaseClaims = new HashSet<>();
	private int searches;
	private int fetches;
	private boolean lastSearchHadNoEvidence;
	private boolean contradictoryEvidence;

	public ResearchBudget(String question) {
		this.question = Objects.requireNonNull(question, "question").trim();
	}

	/**
	 * Checks and reserves a research tool call before it executes. Rejected calls
	 * do not consume the search/fetch budget.
	 */
	public Decision reserve(ToolCall call) {
		Objects.requireNonNull(call, "call");
		String name = call.name();
		if (!name.equals("web_search") && !name.equals("web_fetch")) {
			return new Decision(true, "not a research tool");
		}
		String target = normalizedTarget(call);
		if (target == null || target.isBlank()) {
			return new Decision(false, "missing or invalid research target");
		}
		String key = name + ":" + target;
		if (executedTargets.contains(key)) {
			return new Decision(false, "duplicate normalized target");
		}
		if (name.equals("web_search")) {
			if (searches >= MAX_SEARCHES) {
				return new Decision(false, "search budget exhausted");
			}
			if (searches == 1 && !maySearchAgain()) {
				return new Decision(false, "additional search requires missing, stale, or conflicting evidence");
			}
			searches++;
		} else {
			if (fetches >= MAX_FETCHES) {
				return new Decision(false, "fetch budget exhausted");
			}
			fetches++;
		}
		executedTargets.add(key);
		return new Decision(true, "within research budget");
	}

	/**
	 * Updates the evidence state after a tool finishes.
	 */
	public void record(String toolName, ToolResult result) {
		Objects.requireNonNull(toolName, "toolName");
		Objects.requireNonNull(result, "result");
		String content = Objects.requireNonNullElse(result.content(), "");
		if (toolName.equals("web_search")) {
			Matcher matcher = RESULT_COUNT.matcher(content);
			if (!result.success()) {
				lastSearchHadNoEvidence = true;
			} else if (!matcher.find()) {
				lastSearchHadNoEvidence = true;
			} else {
				lastSearchHadNoEvidence = Integer.parseInt(matcher.group(1)) == 0;
			}
			return;
		}
		if (!toolName.equals("web_fetch")) {
			return;
		}
		Evidence assessment = assessFetchedPage(content);
		evidence.add(assessment);
		if (assessment.stale() || !assessment.directlyRelevant()) {
			// A subsequent search can be justified to replace
			// or strengthen weak evidence.
			lastSearchHadNoEvidence = true;
		}
		detectVersionConflict(content);
	}

	private boolean maySearchAgain() {
		return lastSearchHadNoEvidence || contradictoryEvidence || evidence.stream().anyMatch(Evidence::stale) || evidence.stream().anyMatch(item -> !item.directlyRelevant());
	}

	private Evidence assessFetchedPage(String content) {
		String title = find(TITLE, content, "Unavailable");
		int status = findInt(HTTP_STATUS, content, -1);
		String date = extractDate(content);
		boolean stale = isStale(date);
		String normalizedQuestion = normalizeWords(question);
		String normalizedContent = normalizeWords(title + " " + content.substring(0, Math.min(content.length(), 12000)));
		Set<String> questionWords = meaningfulWords(normalizedQuestion);
		long overlap = questionWords.stream().filter(normalizedContent::contains).count();
		// Heuristic only; this is not semantic proof of support.
		boolean directlyRelevant = !questionWords.isEmpty() && overlap >= Math.min(2, questionWords.size());
		String assessment;
		if (status < 200 || status >= 300) {
			assessment = "invalid_http_status";
		} else if (stale) {
			assessment = "possibly_stale";
		} else if (!directlyRelevant) {
			assessment = "weak_question_overlap";
		} else {
			assessment = "relevant_candidate";
		}
		return new Evidence(title, status, date, stale, directlyRelevant, assessment);
	}

	private void detectVersionConflict(String content) {
		/*
		 * A page can legitimately mention several Java releases, for example a release
		 * archive. Multiple version numbers on one page are not enough to establish a
		 * conflict.
		 *
		 * Compare versions explicitly described as current/latest/ stable/GA across
		 * independently fetched pages.
		 */
		Set<String> pageClaims = new HashSet<>();
		Matcher matcher = VERSION.matcher(content);
		String lower = content.toLowerCase(Locale.ROOT);
		while (matcher.find()) {
			int start = Math.max(0, matcher.start() - 60);
			int end = Math.min(content.length(), matcher.end() + 80);
			String context = lower.substring(start, end);
			if (context.matches("(?s).*\\b(current|latest|stable|ga|generally available)\\b.*")) {
				pageClaims.add(matcher.group(1));
			}
		}
		/*
		 * Only a page with exactly one current-release claim is added to cross-page
		 * comparison. A page containing several competing claims is ambiguous by
		 * itself.
		 */
		if (pageClaims.size() == 1) {
			currentReleaseClaims.add(pageClaims.iterator().next());
			if (currentReleaseClaims.size() > 1) {
				contradictoryEvidence = true;
			}
		}
		// Explicit conflict language is a heuristic signal.
		if (lower.contains("contradicts") || lower.contains("in contrast") || lower.contains("conflicting information") || lower.contains("superseded by")) {
			contradictoryEvidence = true;
		}
	}

	private String extractDate(String content) {
		Matcher matcher = ISO_DATE.matcher(content);
		if (matcher.find()) {
			return matcher.group(1);
		}
		return "Unavailable";
	}

	private boolean isStale(String value) {
		if (value == null || value.equals("Unavailable")) {
			return false;
		}
		try {
			LocalDate date = LocalDate.parse(value);
			return date.isBefore(LocalDate.now().minusYears(2));
		} catch (DateTimeParseException exception) {
			return false;
		}
	}

	private String normalizedTarget(ToolCall call) {
		try {
			var arguments = JsonParser.parseObject(call.argumentsJson());
			if (call.name().equals("web_search")) {
				Object query = arguments.get("query");
				if (!(query instanceof String text)) {
					return null;
				}
				return normalizeWords(text);
			}
			Object value = arguments.get("url");
			if (!(value instanceof String text)) {
				return null;
			}
			URI uri = URI.create(text.trim()).normalize();
			String scheme = uri.getScheme();
			String host = uri.getHost();
			if (scheme == null || host == null) {
				return null;
			}
			scheme = scheme.toLowerCase(Locale.ROOT);
			host = host.toLowerCase(Locale.ROOT);
			int port = uri.getPort();
			if ((scheme.equals("https") && port == 443) || (scheme.equals("http") && port == 80)) {
				port = -1;
			}
			String path = uri.getRawPath();
			if (path == null || path.isBlank()) {
				path = "/";
			}
			// Preserve meaningful query parameters, but discard
			// common tracking parameters. Fragments are ignored.
			List<String> queryParts = new ArrayList<>();
			String rawQuery = uri.getRawQuery();
			if (rawQuery != null && !rawQuery.isBlank()) {
				for (String part : rawQuery.split("&")) {
					String key = part.split("=", 2)[0].toLowerCase(Locale.ROOT);
					if (key.startsWith("utm_") || key.equals("gclid") || key.equals("fbclid")) {
						continue;
					}
					queryParts.add(part);
				}
				queryParts.sort(String.CASE_INSENSITIVE_ORDER);
			}
			String authority = host + (port < 0 ? "" : ":" + port);
			String normalized = scheme + "://" + authority + path;
			if (!queryParts.isEmpty()) {
				normalized += "?" + String.join("&", queryParts);
			}
			return normalized;
		} catch (RuntimeException exception) {
			return null;
		}
	}

	private String find(Pattern pattern, String text, String fallback) {
		Matcher matcher = pattern.matcher(text);
		return matcher.find() ? matcher.group(1).trim() : fallback;
	}

	private int findInt(Pattern pattern, String text, int fallback) {
		Matcher matcher = pattern.matcher(text);
		if (!matcher.find()) {
			return fallback;
		}
		try {
			return Integer.parseInt(matcher.group(1));
		} catch (NumberFormatException exception) {
			return fallback;
		}
	}

	private String normalizeWords(String value) {
		return value.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim().replaceAll("\\s+", " ");
	}

	private Set<String> meaningfulWords(String value) {
		Set<String> words = new HashSet<>();
		for (String word : value.split("\\s+")) {
			if (word.length() > 2 && !STOP_WORDS.contains(word)) {
				words.add(word);
			}
		}
		return words;
	}

	public int searchCount() {
		return searches;
	}

	public int fetchCount() {
		return fetches;
	}

	public boolean hasConflictingEvidence() {
		return contradictoryEvidence;
	}

	public List<Evidence> evidence() {
		return List.copyOf(evidence);
	}

	public String evidenceSummary() {
		if (evidence.isEmpty()) {
			return "no fetched-page evidence";
		}
		StringBuilder result = new StringBuilder();
		for (int i = 0; i < evidence.size(); i++) {
			Evidence item = evidence.get(i);
			if (i > 0) {
				result.append(" | ");
			}
			result.append("page=").append(i + 1).append(", title=\"").append(item.title()).append('"').append(", status=").append(item.httpStatus()).append(", date=").append(item.publicationDate())
					.append(", stale=").append(item.stale()).append(", directlyRelevant=").append(item.directlyRelevant()).append(", assessment=").append(item.assessment());
		}
		if (contradictoryEvidence) {
			result.append(" | conflictDetected=true");
		}
		return result.toString();
	}
}
