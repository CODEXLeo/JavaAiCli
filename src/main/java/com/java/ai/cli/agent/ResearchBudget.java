package com.java.ai.cli.agent;

import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
	/** Unreadable (empty, JavaScript-only) pages that do not count against MAX_FETCHES. */
	static final int MAX_UNREADABLE_REFUNDS = 2;
	/**
	 * A page shell built by JavaScript has neither a title nor text. Short pages
	 * that do have a title (a two-line answer page) are real pages and still count.
	 */
	private static final java.util.regex.Pattern HAS_TITLE_LINE = java.util.regex.Pattern.compile("(?m)^Title:\\s*\\S");
	private int unreadableRefunds;
	private int extraFetches;
	private int extraSearches;
	private boolean confirmationGranted;
	private boolean wikipediaLookupGranted;
	private boolean birthDateLookupGranted;
	/** Every fetch the budget allowed, including refunded unreadable ones. */
	private int fetchAttempts;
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
	private final Set<String> failedSearchTargets = new HashSet<>();
	private final Set<String> retriedFailedSearchTargets = new HashSet<>();
	private final List<Evidence> evidence = new ArrayList<>();
	private final Map<String, Set<String>> currentReleaseClaims = new HashMap<>();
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
		boolean retryAfterFailure = false;
		if (executedTargets.contains(key)) {
			if (name.equals("web_search") && failedSearchTargets.contains(target) && !retriedFailedSearchTargets.contains(target)) {
				retryAfterFailure = true;
			} else {
				return new Decision(false, "duplicate normalized target");
			}
		}
		if (name.equals("web_search")) {
			if (searches >= maxSearches()) {
				return new Decision(false, "search budget exhausted");
			}
			if (searches == 1 && !maySearchAgain()) {
				return new Decision(false, "additional search requires missing, stale, " + "or conflicting evidence");
			}
			searches++;
			if (retryAfterFailure) {
				retriedFailedSearchTargets.add(target);
			}
		} else {
			if (fetches >= maxFetches()) {
				return new Decision(false, "fetch budget exhausted");
			}
			fetches++;
			fetchAttempts++;
		}
		executedTargets.add(key);
		return new Decision(true, retryAfterFailure ? "one retry after previous failed search" : "within research budget");
	}

	/**
	 * Backward-compatible overload used by existing tests and callers.
	 */
	public void record(String toolName, ToolResult result) {
		recordResult(toolName, null, result);
	}

	/**
	 * Records the tool call as well as its result so failed normalized search
	 * targets can be retried exactly once.
	 */
	public void record(ToolCall call, ToolResult result) {
		Objects.requireNonNull(call, "call");
		recordResult(call.name(), call, result);
	}

	private void recordResult(String toolName, ToolCall call, ToolResult result) {
		Objects.requireNonNull(toolName, "toolName");
		Objects.requireNonNull(result, "result");
		String content = Objects.requireNonNullElse(result.content(), "");
		if (toolName.equals("web_search")) {
			Matcher matcher = RESULT_COUNT.matcher(content);
			boolean noEvidence;
			if (!result.success()) {
				noEvidence = true;
			} else if (!matcher.find()) {
				noEvidence = true;
			} else {
				noEvidence = Integer.parseInt(matcher.group(1)) == 0;
			}
			lastSearchHadNoEvidence = noEvidence;
			if (call != null) {
				String target = normalizedTarget(call);
				if (target != null) {
					if (noEvidence) {
						failedSearchTargets.add(target);
					} else {
						failedSearchTargets.remove(target);
					}
				}
			}
			return;
		}
		if (!toolName.equals("web_fetch")) {
			return;
		}
		if (result.success() && unreadableRefunds < MAX_UNREADABLE_REFUNDS && !HAS_TITLE_LINE.matcher(content).find()
				&& com.java.ai.cli.web.PageText.isUnreadable(com.java.ai.cli.web.PageText.bodyOfToolOutput(content))) {
			/*
			 * An HTTP 200 page with no readable text (fifa.com match pages are built by
			 * JavaScript) is not evidence, so it does not use up one of the two fetches.
			 * Limited, so a run of empty pages cannot fetch without end.
			 */
			fetches = Math.max(0, fetches - 1);
			unreadableRefunds++;
			lastSearchHadNoEvidence = true;
		}
		Evidence assessment = assessFetchedPage(content);
		evidence.add(assessment);
		if (assessment.stale() || !assessment.directlyRelevant() || assessment.httpStatus() < 200 || assessment.httpStatus() >= 300) {
			lastSearchHadNoEvidence = true;
		}
		detectVersionConflict(content);
	}

	/**
	 * Marks the most recent search as insufficient for the user's source-quality
	 * requirement, such as an official-documentation request returning only
	 * third-party pages.
	 *
	 * This permits one meaningfully different follow-up query.
	 */
	public void markLastSearchAsInsufficient() {
		lastSearchHadNoEvidence = true;
	}

	/**
	 * Determines whether another search is justified.
	 *
	 * A successful search with usable results should normally be followed by
	 * fetching one of its URLs. An empty fetched-page list alone is not sufficient
	 * reason to spend the remaining search budget.
	 *
	 * A second search is permitted when the previous search failed, source-quality
	 * requirements were not satisfied, fetched evidence is
	 * stale/invalid/irrelevant, or conflicting evidence was detected.
	 */
	private boolean maySearchAgain() {
		return lastSearchHadNoEvidence || contradictoryEvidence || evidence.stream().anyMatch(Evidence::stale)
				|| evidence.stream().anyMatch(item -> item.httpStatus() < 200 || item.httpStatus() >= 300 || !item.directlyRelevant());
	}

	private Evidence assessFetchedPage(String content) {
		String title = find(TITLE, content, "Unavailable");
		int status = findInt(HTTP_STATUS, content, -1);
		String date = extractDate(content);
		boolean stale = isFreshnessSensitiveQuestion() && isStale(date);
		String normalizedQuestion = normalizeWords(question);
		String normalizedContent = normalizeWords(title + " " + content.substring(0, Math.min(content.length(), 12000)));
		Set<String> questionWords = meaningfulWords(normalizedQuestion);
		boolean cLanguageQuestion = Pattern.compile("(?i)\\bc\\b").matcher(normalizedQuestion).find()
				&& Pattern.compile("(?i)\\b(?:latest|current|newest|version|release|standard)\\b").matcher(normalizedQuestion).find();
		boolean directlyRelevant;
		if (cLanguageQuestion) {
			boolean cStandardEvidence = Pattern.compile("(?i)\\bc(?:11|17|23)\\b|\\bc\\s+(?:programming\\s+)?language\\b|\\bc\\s+standard\\b|\\bwg14\\b|\\biso\\s*/?\\s*iec\\s+9899\\b")
					.matcher(normalizedContent).find();
			boolean currentStandardEvidence = Pattern.compile("(?i)\\b(?:latest|current|newest|release|released|revision|ratified|approved)\\b").matcher(normalizedContent).find();
			directlyRelevant = cStandardEvidence && currentStandardEvidence;
		} else {
			long overlap = questionWords.stream().filter(word -> questionTermMatchesContent(word, normalizedContent)).count();
			// Preserve the existing relevance threshold. Account for common
			// equivalent wording without treating a URL or a single incidental
			// word as sufficient evidence.
			directlyRelevant = !questionWords.isEmpty() && overlap >= Math.min(2, questionWords.size());
		}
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

	/**
	 * Checks whether a meaningful question term occurs in the fetched content,
	 * including a small set of common wording equivalents.
	 *
	 * This improves lexical relevance assessment; it does not establish that the
	 * page proves the answer. Claim-level evidence validation remains a separate
	 * responsibility.
	 */
	private boolean questionTermMatchesContent(String term, String normalizedContent) {
		if (containsWord(normalizedContent, term)) {
			return true;
		}
		return switch (term) {
		case "created", "creator" -> containsAnyWord(normalizedContent, "developed", "developer", "founded", "founder", "built", "originated", "authored");
		case "developed", "developer" -> containsAnyWord(normalizedContent, "created", "creator", "built", "originated");
		case "founded", "founder" -> containsAnyWord(normalizedContent, "established", "started", "created");
		case "established" -> containsAnyWord(normalizedContent, "founded", "started", "created");
		default -> false;
		};
	}

	private boolean containsAnyWord(String normalizedContent, String... terms) {
		for (String term : terms) {
			if (containsWord(normalizedContent, term)) {
				return true;
			}
		}
		return false;
	}

	private boolean containsWord(String normalizedContent, String word) {
		return Pattern.compile("(?:^|\\s)" + Pattern.quote(word) + "(?:$|\\s)").matcher(normalizedContent).find();
	}

	private void detectVersionConflict(String content) {
		/*
		 * Compare explicit current-release claims across fetched pages. Keep separate
		 * statements separate and distinguish feature releases from LTS releases.
		 *
		 * For example, Java 27 may be the latest feature release while Java 25 is the
		 * latest LTS release. Those are not contradictory claims because they describe
		 * different release tracks.
		 */
		Map<String, Set<String>> pageClaims = new HashMap<>();
		String lowerContent = content.toLowerCase(Locale.ROOT);
		String[] statements = lowerContent.split("(?<=[.!?])\\s+|[\\r\\n;]+" + "|\\s+(?:and|while|whereas|but|in contrast)\\s+");
		Pattern currentClaimPattern = Pattern.compile("\\b(current|latest|stable|ga|generally available)\\b");
		for (String statement : statements) {
			if (!currentClaimPattern.matcher(statement).find()) {
				continue;
			}
			String category = releaseCategory(statement);
			Matcher matcher = VERSION.matcher(statement);
			while (matcher.find()) {
				pageClaims.computeIfAbsent(category, ignored -> new HashSet<>()).add(matcher.group(1));
			}
		}
		/*
		 * Only compare categories for which each page makes one unambiguous claim. A
		 * page listing multiple current versions in one category is ambiguous and is
		 * not used as a conflict signal.
		 */
		for (Map.Entry<String, Set<String>> entry : pageClaims.entrySet()) {
			if (entry.getValue().size() != 1) {
				continue;
			}
			Set<String> claims = currentReleaseClaims.computeIfAbsent(entry.getKey(), ignored -> new HashSet<>());
			claims.add(entry.getValue().iterator().next());
			if (claims.size() > 1) {
				contradictoryEvidence = true;
			}
		}
	}

	private String releaseCategory(String statement) {
		if (Pattern.compile("\\blts\\b").matcher(statement).find()) {
			return "LTS";
		}
		if (Pattern.compile("\\bfeature(?:\\s+(?:release|version))?\\b").matcher(statement).find()) {
			return "feature";
		}
		return "general";
	}

	/**
	 * Human-readable claims that caused a conflict. These claims are heuristic
	 * extractions, not source verification.
	 */
	public String conflictingClaimsSummary() {
		List<String> conflicts = new ArrayList<>();
		for (Map.Entry<String, Set<String>> entry : currentReleaseClaims.entrySet()) {
			if (entry.getValue().size() > 1) {
				List<String> versions = new ArrayList<>(entry.getValue());
				versions.sort(String::compareTo);
				conflicts.add(entry.getKey() + " release claims: Java " + String.join(" vs Java ", versions));
			}
		}
		return conflicts.isEmpty() ? "no explicit conflicting release claims" : String.join("; ", conflicts);
	}

	private String extractDate(String content) {
		Matcher matcher = ISO_DATE.matcher(content);
		return matcher.find() ? matcher.group(1) : "Unavailable";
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

	/**
	 * Determines whether publication-date freshness is material to the question.
	 * Historical and biographical facts are not automatically considered stale
	 * merely because the source page is old.
	 */
	private boolean isFreshnessSensitiveQuestion() {
		String normalized = Objects.requireNonNullElse(question, "").toLowerCase(Locale.ROOT);
		boolean explicitCurrentness = Pattern.compile("(?i)\\b(?:latest|current|currently|newest|recent|" + "today|now|this year|up to date|" + "as of today|as of now|breaking)\\b").matcher(normalized)
				.find();
		if (explicitCurrentness) {
			return true;
		}
		/*
		 * A result for the current or a future year is time-sensitive even when the
		 * question does not explicitly say "latest" or "current".
		 */
		Matcher yearMatcher = Pattern.compile("\\b((?:19|20)\\d{2})\\b").matcher(normalized);
		boolean hasCurrentOrFutureYear = false;
		int currentYear = java.time.Year.now().getValue();
		while (yearMatcher.find()) {
			try {
				int year = Integer.parseInt(yearMatcher.group(1));
				if (year >= currentYear) {
					hasCurrentOrFutureYear = true;
					break;
				}
			} catch (NumberFormatException ignored) {
				// Ignore malformed year tokens.
			}
		}
		boolean asksForOutcome = Pattern.compile("(?i)\\b(?:winner|winners|champion|champions|" + "won|result|results|score|scores|" + "standings|outcome)\\b").matcher(normalized).find();
		return hasCurrentOrFutureYear && asksForOutcome;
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
			// Preserve meaningful parameters and discard common
			// tracking parameters.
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

	/**
	 * Fetches the budget allowed, never decreased. Callers that check "did the
	 * budget let my fetch through?" use this: fetchCount() goes back down when an
	 * unreadable page is refunded.
	 */
	public int fetchAttempts() {
		return fetchAttempts;
	}

	/** MAX_FETCHES plus a granted extra fetch, if any. */
	public int maxFetches() {
		return MAX_FETCHES + extraFetches + (confirmationGranted ? 1 : 0) + (wikipediaLookupGranted ? 2 : 0) + (birthDateLookupGranted ? 2 : 0);
	}

	public int maxSearches() {
		return MAX_SEARCHES + extraSearches + (confirmationGranted ? 1 : 0) + (wikipediaLookupGranted ? 1 : 0) + (birthDateLookupGranted ? 1 : 0);
	}

	/**
	 * One search and one fetch to confirm a version a trusted page already stated,
	 * granted once per question. 2026-11-25: Wikipedia's infobox said Android 17, but
	 * fetching it used the last fetch, so no confirming report could be fetched.
	 */
	public boolean grantConfirmation() {
		if (confirmationGranted) {
			return false;
		}
		confirmationGranted = true;
		return true;
	}

	/**
	 * Two fetches and one search for the product's main Wikipedia article, granted
	 * once per question: the direct fetch of the address in its profile, and a
	 * search plus fetch if that address fails. 2026-11-25: both searches returned only "Android version
	 * history", which has no "Latest release" infobox, never "Android (operating
	 * system)", which has one.
	 */
	/**
	 * One search and two fetches to find a page that states a full birth date, granted
	 * once per question. 2026-11-28 (OpenAI and Ollama Cloud): the model fetched the
	 * "Netaji Jayanti" page and a government press release, both giving only "23
	 * January", and the two fetches were gone before the Subhas Chandra Bose article in
	 * the same results could be read.
	 */
	public boolean grantBirthDateLookup() {
		if (birthDateLookupGranted) {
			return false;
		}
		birthDateLookupGranted = true;
		return true;
	}

	public boolean grantWikipediaLookup() {
		if (wikipediaLookupGranted) {
			return false;
		}
		wikipediaLookupGranted = true;
		return true;
	}

	/**
	 * One more search for this question, granted once, for the same reason as
	 * {@link #grantExtraFetch()}: the model can spend both searches on queries that
	 * return no official page ("Android official documentation", 2026-11-24), and
	 * independent reports then need a search of their own.
	 */
	public boolean grantExtraSearch() {
		if (extraSearches > 0) {
			return false;
		}
		extraSearches = 1;
		return true;
	}

	/**
	 * One more fetch for this question, granted once. Used when the official pages
	 * fetched so far do not establish the answer and two independent reports are
	 * needed instead: with only two fetches, one official page plus two reports
	 * would never fit.
	 */
	public boolean grantExtraFetch() {
		if (extraFetches > 0) {
			return false;
		}
		extraFetches = 1;
		return true;
	}

	public int fetchCount() {
		return fetches;
	}

	/**
	 * True when the remaining search budget is justified by failed, stale,
	 * irrelevant, or explicitly insufficient fetched evidence.
	 */
	public boolean followUpSearchAllowed() {
		return searches < maxSearches() && maySearchAgain();
	}

	/**
	 * True while the currently collected evidence is known to be insufficient.
	 *
	 * This deliberately does not check the remaining search budget. The agent may
	 * need to fetch a second URL from an already completed search even when no
	 * additional search is permitted.
	 */
	public boolean evidenceInsufficient() {
		return maySearchAgain();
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
			result.append(" | conflictDetected=true (").append(conflictingClaimsSummary()).append(")");
		}
		return result.toString();
	}
}