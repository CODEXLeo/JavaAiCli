package com.java.ai.cli.agent;

import com.java.ai.cli.agent.log.AgentLog;

import com.java.ai.cli.agent.evidence.ClaimVerifier;
import com.java.ai.cli.agent.evidence.FetchedPages;
import com.java.ai.cli.agent.question.QuestionClassifier;
import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.model.ToolResult;
import com.java.ai.cli.version.VersionProfile;
import com.java.ai.cli.version.VersionProfiles;
import com.java.ai.cli.version.VersionSubject;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Enforces explicit user requests to search and then inspect a source page.
 * State is local to one agent turn and is based only on executed tool results.
 */
final class ResearchEnforcementState {
	static final Pattern HTTP_STATUS_PATTERN = Pattern.compile("(?im)^HTTP status:\\s*(\\d{3})\\s*$");
	static final Pattern OFFICIAL_SOURCE_REQUEST = Pattern
			.compile("(?is)\\bofficial\\b.{0,120}" + "\\b(?:documentation|docs|guide|reference|api|tool\\s+calling)\\b|" + "\\b(?:documentation|docs|guide|reference|api)\\b.{0,120}\\bofficial\\b");
	static final Pattern NO_WEB_RESEARCH_REQUEST = Pattern
			.compile("(?is)(?:\\b(?:do\\s+not|don't|dont|never)\\s+(?:(?:use|access|search|browse|consult|look\\s+up)\\s+)?(?:the\\s+)?(?:web|internet|online)\\b"
					+ "|\\b(?:do\\s+not|don't|dont|never)\\s+(?:search|browse|look\\s+up)\\b.{0,50}\\b(?:web|internet|online)\\b" + "|\\b(?:do\\s+not|don't|dont|never)\\s+search\\b"
					+ "|\\bwithout\\s+(?:(?:using|searching|browsing)\\s+)?(?:the\\s+)?(?:web|internet|online)\\b" + "|\\bno\\s+(?:web|internet|online)\\s+(?:search|browsing|research)\\b"
					+ "|\\banswer\\s+(?:only\\s+)?from\\s+(?:your\\s+)?(?:memory|existing\\s+knowledge|training)\\b)");
	static final Pattern NEGATED_FETCH_REQUEST = Pattern
			.compile("(?is)\\b(?:do\\s+not|don't|dont|without)\\s+" + "(?:search\\s+and\\s+)?fetch\\b|\\b(?:search\\s+only|just\\s+search|only\\s+search)\\b");
	static final Pattern EMPTY_FINAL_RESPONSE = Pattern.compile("(?is)^\\s*(?:\\{\\s*}|\\[\\s*]|null|undefined|no\\s+content)\\s*$");
	/*
	 * Trailing punctuation is removed with cleanSourceUrl, which keeps a closing parenthesis
	 * that has a matching opening one. (D-21)
	 */
	static final Pattern ANY_URL_PATTERN = Pattern.compile("https?://\\S+", Pattern.CASE_INSENSITIVE);
	static final Pattern OFFICIAL_CLAIM_PATTERN = Pattern.compile("(?is)\\b(?:official|verified|verification|validated|validation|" + "confirmed|authentic|recognized\\s+official)\\b");
	static final Pattern URLS_VERIFICATION_CLAIM_PATTERN = Pattern
			.compile("(?is)(?:" + "\\b(?:all|every|each)\\b.{0,80}\\b(?:urls|links|results|sources)\\b.{0,80}\\b(?:official|verified|validated|confirmed)\\b"
					+ "|\\b(?:verified|verification|validated|validation|confirmed)\\b.{0,40}\\b(?:all|every|each)\\b.{0,40}\\b(?:urls|links|results|sources)\\b)");
	static final Pattern FETCH_CLAIM_PATTERN = Pattern.compile("(?is)\\b(?:fetched|retrieved|read|opened|inspected)\\b");
	static final Pattern EXPLICIT_CRAWL_REQUEST = Pattern.compile("(?is)\\b(?:web\\s+)?crawler\\b" + "|\\b(?:crawl|spider|map)\\b.{0,100}"
			+ "\\b(?:site|website|domain|pages|links|documentation|docs)\\b" + "|\\b(?:all|multiple|related)\\s+(?:website\\s+)?pages\\b" + ".{0,50}\\b(?:crawl|explore|follow|discover)\\b");
	final String question;
	boolean requiresSuccessfulFetch;
	boolean researchAuthorized;
	/** A plain factual question on the local model, researched because its memory is unreliable. */
	final boolean plainFactResearch;
	/** Search with SearXNG only: plain facts do not spend search-API credits unless the user asks to search. */
	final boolean freeSearchOnly;
	final boolean searchForbidden;
	final boolean requiresOfficialSource;
	final boolean explicitlyRequestsCrawler;
	final boolean fetchForbidden;
	final boolean fetchAvailable;
	final Set<String> officialHosts;
	final Set<String> searchedUrls = new java.util.LinkedHashSet<>();
	/*
	 * URLs explicitly supplied by the user are allowed; model-invented URLs are
	 * not.
	 */
	final Set<String> userProvidedUrls = new java.util.LinkedHashSet<>();
	final Set<String> officialSearchedUrls = new java.util.LinkedHashSet<>();
	final Set<String> successfulFetchedUrls = new java.util.LinkedHashSet<>();
	final Set<String> fetchAttemptedUrls = new java.util.LinkedHashSet<>();
	final Map<String, String> originalSearchedUrls = new java.util.LinkedHashMap<>();
	int rejectedOfficialClaims;
	boolean officialClaimCorrectionRequired;
	int searchAttempts;
	boolean successfulSearchWithResults;
	boolean successfulFetch;
	boolean continuationRequired;
	boolean fetchAttempted;
	boolean fetchBlockedForUnverifiedUrl;
	boolean fetchBlockedForNonOfficialUrl;
	boolean fetchBlockedForUntrustedBirthDateSource;
	/** The last blocked fetch named a real search result on a site this question cannot trust. */
	boolean lastFetchBlockedForSourceQuality;

	ResearchEnforcementState(String question, boolean fetchAvailable) {
		this(question, fetchAvailable, false);
	}

	/**
	 * @param plainFactResearch a plain factual question on the local model
	 *                          ("India Independence day"): research it, with the
	 *                          free search engine unless the user asked to search
	 */
	ResearchEnforcementState(String question, boolean fetchAvailable, boolean plainFactResearch) {
		this.question = Objects.requireNonNullElse(question, "").trim();
		this.fetchAvailable = fetchAvailable;
		String normalized = this.question;
		Matcher suppliedUrlMatcher = ANY_URL_PATTERN.matcher(normalized);
		while (suppliedUrlMatcher.find()) {
			String candidate = FetchedPages.cleanSourceUrl(suppliedUrlMatcher.group());
			try {
				userProvidedUrls.add(normalizeUrl(candidate));
			} catch (RuntimeException ignored) {
				// Invalid user-supplied URL text is not fetchable.
			}
		}
		this.searchForbidden = NO_WEB_RESEARCH_REQUEST.matcher(normalized).find();
		boolean negatedFetch = NEGATED_FETCH_REQUEST.matcher(normalized).find();
		this.fetchForbidden = searchForbidden || negatedFetch;
		this.explicitlyRequestsCrawler = EXPLICIT_CRAWL_REQUEST.matcher(normalized).find();
		boolean currentVersionQuestion = QuestionClassifier.CURRENT_VERSION_REQUEST.matcher(normalized).matches();
		boolean currentEventQuestion = QuestionClassifier.isCurrentEventQuestion(normalized);
		boolean timeSensitiveFactQuestion = QuestionClassifier.TIME_SENSITIVE_FACT_REQUEST.matcher(normalized).matches();
		boolean explicitWebResearch = QuestionClassifier.EXPLICIT_WEB_RESEARCH_REQUEST.matcher(normalized).find() || com.java.ai.cli.search.WebSearchDirective.isPresent(normalized);
		boolean explicitFetchRequest = QuestionClassifier.EXPLICIT_FETCH_REQUEST.matcher(normalized).find();
		/*
		 * Birth dates are easy to misstate and the answer is usually a single exact
		 * date. When web tools are available, require a reputable fetched source rather
		 * than trusting a model's memory. An explicit user instruction not to browse
		 * still takes precedence.
		 */
		boolean birthDateQuestion = ResearchAnswerGuard.isBirthDateQuestion(normalized) || plainFactResearch;
		this.plainFactResearch = plainFactResearch && !searchForbidden;
		this.freeSearchOnly = this.plainFactResearch && !explicitWebResearch && !currentVersionQuestion && !currentEventQuestion && !timeSensitiveFactQuestion;
		this.researchAuthorized = !searchForbidden && (birthDateQuestion || explicitFetchRequest || OFFICIAL_SOURCE_REQUEST.matcher(normalized).find() || explicitWebResearch || currentVersionQuestion
				|| currentEventQuestion || timeSensitiveFactQuestion);
		this.officialHosts = officialHostsFor(normalized);
		this.requiresOfficialSource = !searchForbidden && (OFFICIAL_SOURCE_REQUEST.matcher(normalized).find() || (currentVersionQuestion && !this.officialHosts.isEmpty()));
		// Any "official" in the question (same rule as ResearchAnswerGuard), not only the stricter request pattern.
		this.userAskedForOfficialSource = OFFICIAL_SOURCE_REQUEST.matcher(normalized).find() || Pattern.compile("(?i)\\bofficial(?:ly)?\\b").matcher(normalized).find();
		boolean researchOfficialDocs = requiresOfficialSource && Pattern
				.compile("(?is)\\b(?:research|explain|summarize|describe|" + "investigate|find|look\\s+up|search|verify|check|" + "latest|current|newest|version)\\b").matcher(normalized).find();
		this.requiresSuccessfulFetch = fetchAvailable && !fetchForbidden && researchAuthorized
				&& (birthDateQuestion || explicitFetchRequest || researchOfficialDocs || explicitWebResearch || currentVersionQuestion || currentEventQuestion || timeSensitiveFactQuestion);
	}

	boolean requiresSuccessfulFetch() {
		return requiresSuccessfulFetch;
	}

	boolean searchForbidden() {
		return searchForbidden;
	}

	boolean webResearchAllowed() {
		return !searchForbidden && researchAuthorized;
	}

	boolean escalateToResearch() {
		if (searchForbidden || requiresSuccessfulFetch || successfulFetch) {
			return false;
		}
		researchAuthorized = true;
		requiresSuccessfulFetch = true;
		continuationRequired = true;
		return true;
	}

	boolean requiresOfficialDomain() {
		// An unknown allowlist means "cannot verify", not "allow every host".
		return requiresOfficialSource;
	}

	/** The question itself said "official"; independent reports are then never used. */
	boolean userAskedForOfficialSource;
	/**
	 * Set while the agent looks for independent reports because the official pages
	 * did not establish the version. Trusted independent sites may then be fetched
	 * even though the product normally requires official sources.
	 */
	boolean independentReportsAllowed;

	boolean allowIndependentReports(boolean allowed) {
		independentReportsAllowed = allowed && !userAskedForOfficialSource;
		return independentReportsAllowed;
	}

	boolean hasOfficialSearchUrl() {
		return requiresOfficialDomain() ? !officialSearchedUrls.isEmpty() : !searchedUrls.isEmpty();
	}

	boolean successfulFetch() {
		return successfulFetch;
	}

	boolean isTimeSensitiveFactQuestion() {
		String question = Objects.requireNonNullElse(this.question, "");
		return QuestionClassifier.isCurrentEventQuestion(question) || QuestionClassifier.TIME_SENSITIVE_FACT_REQUEST.matcher(question).matches() || QuestionClassifier.CURRENT_VERSION_REQUEST.matcher(question).matches();
	}

	boolean isCurrentVersionQuestion() {
		return QuestionClassifier.CURRENT_VERSION_REQUEST.matcher(Objects.requireNonNullElse(this.question, "")).matches();
	}

	boolean shouldPromptForFetch() {
		return officialClaimCorrectionRequired || (requiresSuccessfulFetch && continuationRequired && !successfulFetch);
	}

	void requireContinuation() {
		continuationRequired = true;
	}

	void requireContinuationAfterBlockedFetch() {
		fetchBlockedForUnverifiedUrl = true;
		continuationRequired = true;
	}

	String continuationInstruction() {
		if (officialClaimCorrectionRequired) {
			return "Your previous answer made an unsupported claim about official " + "or verified URLs. The application classifies each search URL "
					+ "by matching its host against recognized official domains and " + "separately tracks successful fetches. Only URLs explicitly "
					+ "classified by the application as RECOGNIZED_OFFICIAL_DOMAIN " + "may be described as official. Third-party or unrecognized "
					+ "URLs must be labeled as such or omitted. Do not say that a " + "URL was fetched unless web_fetch succeeded for it. Use the "
					+ "successfully fetched official page as evidence, and correct " + "the previous answer.";
		}
		if (searchAttempts == 0) {
			return "This request requires live web research. You have not executed web_search yet. Do not answer from memory and do not invent URLs. Call web_search now with a query targeting the current authoritative source. Then call web_fetch on an exact URL returned by that search, and base the answer on the fetched page.";
		}
		if (requiresOfficialDomain() && officialSearchedUrls.isEmpty()) {
			if (searchAttempts < ResearchBudget.MAX_SEARCHES) {
				return "The user asked for official documentation, but no URL from " + "the search results belongs to a recognized official domain "
						+ "for this product. Do not fetch a third-party tutorial and " + "do not invent a URL. Use the remaining search budget for "
						+ "one meaningfully different, broader query: retain the " + "product name and core topic, explicitly target official "
						+ "documentation, and remove speculative or overly narrow " + "qualifiers. Do not weaken relevance filtering or repeat "
						+ "the same query with cosmetic wording changes. If that " + "search still returns no official URL, report the limitation.";
			}
			return "The user asked for official documentation, but the search budget " + "is exhausted without an official source URL. Do not fetch "
					+ "third-party pages as if they were official and do not invent " + "a URL. Stop and report that official-source verification " + "could not be completed.";
		}
		if (searchedUrls.isEmpty()) {
			if (searchAttempts < ResearchBudget.MAX_SEARCHES) {
				return "The previous web_search returned no usable source URLs. " + "Do not invent a URL and do not call web_fetch with a " + "guessed address. Use the remaining search budget for "
						+ "one meaningfully different web_search query. If it also " + "returns no usable URL, state that verification could " + "not be completed.";
			}
			return "No usable source URLs were returned and the search budget is " + "exhausted. Do not guess a URL. Report that source verification " + "could not be completed.";
		}
		if (fetchBlockedForUntrustedBirthDateSource) {
			return "The previous URL is not on a recognized trusted biographical or reference domain for a birth-date question, so the application blocked it. "
					+ "Fetch an exact URL from the current search results on a recognized reference or government source, such as Britannica, History, Biography.com, or an appropriate official government site. "
					+ "Do not use student slide decks, document-sharing pages, social posts, or search snippets as birth-date evidence.";
		}
		if (fetchBlockedForNonOfficialUrl) {
			return "The previous URL was not an authoritative URL for the " + "official-source request, so the application blocked it. "
					+ (officialSearchedUrls.isEmpty() ? "Use the remaining search budget for a meaningfully " + "different query targeting the official documentation."
							: "Fetch one exact official URL returned by web_search: " + String.join("; ", officialSearchedUrls) + ".")
					+ " Do not present third-party content as official.";
		}
		if (fetchBlockedForUnverifiedUrl) {
			return "The URL in your previous web_fetch request was not returned " + "by web_search, so the application blocked it. Do not invent "
					+ "or reconstruct URLs. Call web_fetch using one exact URL from " + "the search results: " + String.join("; ", requiresOfficialDomain() ? officialSearchedUrls : searchedUrls)
					+ ". Then answer only from fetched content.";
		}
		if (successfulSearchWithResults && !fetchAttempted) {
			Set<String> fetchable = requiresOfficialDomain() ? officialSearchedUrls : searchedUrls;
			return "The user explicitly required a fetched source page. A " + "web_search result is not a fetched page. Do not answer yet. "
					+ "Call web_fetch with one exact URL from these verified search " + "results: " + String.join("; ", fetchable) + ". Then answer only from fetched content.";
		}
		return "The user explicitly required a successfully fetched source page, " + "but no successful qualifying page fetch has occurred. Do not "
				+ "provide a final answer claiming the page was read. If a verified " + "URL remains and fetch budget remains, call web_fetch. Otherwise " + "report the limitation honestly.";
	}

	String fetchBlockReason(ToolCall call) {
		if (call == null || !"web_fetch".equals(call.name())) {
			return null;
		}
		String requestedUrl;
		try {
			Object value = JsonParser.parseObject(call.argumentsJson()).get("url");
			if (!(value instanceof String url) || url.isBlank()) {
				return "The fetch URL is missing. Search first and use an exact URL returned by web_search, unless the user supplied the URL.";
			}
			requestedUrl = normalizeUrl(url);
		} catch (RuntimeException exception) {
			return "The fetch URL is invalid. Search first and use an exact URL returned by web_search, unless the user supplied the URL.";
		}
		lastFetchBlockedForSourceQuality = false;
		boolean cameFromSearch = searchedUrls.contains(requestedUrl);
		boolean suppliedByUser = userProvidedUrls.contains(requestedUrl);
		if (!cameFromSearch && !suppliedByUser) {
			fetchBlockedForUnverifiedUrl = true;
			return searchedUrls.isEmpty()
					? "No URL has been returned by web_search. This fetch was blocked because the URL may be guessed. Call web_search with the user's actual query, then fetch an exact URL from its results."
					: "This URL was not returned by web_search and was not supplied by the user, so the fetch was blocked. Fetch an exact URL from the search results; do not invent or reconstruct URL paths.";
		}
		if (ResearchAnswerGuard.isBirthDateQuestion(question)) {
			if (!ResearchAnswerGuard.isTrustedBirthDateSourceUrl(requestedUrl)) {
				fetchBlockedForUntrustedBirthDateSource = true;
				lastFetchBlockedForSourceQuality = true;
				return "This URL is not on a recognized trusted biographical or reference domain for a birth-date question. Fetch an exact URL from the search results on a trusted reference or government source.";
			}
			fetchBlockedForUntrustedBirthDateSource = false;
		}
		if (requiresOfficialDomain() && !isOfficialUrl(requestedUrl) && !(independentReportsAllowed && com.java.ai.cli.version.IndependentReports.isTrusted(requestedUrl))) {
			fetchBlockedForNonOfficialUrl = true;
			lastFetchBlockedForSourceQuality = true;
			return "This URL is not on a recognized official domain for the official-source request. Search for an official source and fetch an exact URL returned by web_search.";
		}
		return null;
	}

	/**
	 * A current-version fetch qualifies only when the requested topic, a
	 * version-like token, and release/currentness language occur together in the
	 * fetched evidence. This is a conservative lexical gate, not a substitute for
	 * claim verification.
	 */
	boolean isCurrentVersionSourceRelevant(String content, String requestedUrl, String fetchedUrl) {
		String raw = Objects.requireNonNullElse(content, "").toLowerCase(Locale.ROOT);
		String normalizedRequestedUrl = Objects.requireNonNullElse(requestedUrl, "").toLowerCase(Locale.ROOT);
		String normalizedFetchedUrl = Objects.requireNonNullElse(fetchedUrl, "").toLowerCase(Locale.ROOT);
		VersionSubject subject = VersionProfiles.detect(question);
		/*
		 * A product's own release page that states its current release in one of the
		 * profile's official sentences (OpenJDK "JDK N is the current feature release",
		 * Maven metadata <release>, Spring "CURRENT GA") is relevant as it stands.
		 */
		if (subject.isKnown() && (subject.profile().isVersionSource(requestedUrl) || subject.profile().isVersionSource(fetchedUrl))
				&& subject.profile().statements().stream().anyMatch(statement -> statement.pattern().matcher(raw).find())) {
			return true;
		}
		String title = "";
		Matcher titleMatcher = Pattern.compile("(?im)^Title:\\s*(.+)$").matcher(raw);
		if (titleMatcher.find()) {
			title = titleMatcher.group(1);
		}
		String urls = Objects.requireNonNullElse(requestedUrl, "") + " " + Objects.requireNonNullElse(fetchedUrl, "");
		String questionText = Objects.requireNonNullElse(question, "").toLowerCase(Locale.ROOT);
		String topic = questionText
				.replaceAll("(?i)\\b(?:what|is|the|a|an|latest|current|newest|" + "most\\s+recent|as\\s+of\\s+today|as\\s+of\\s+now|" + "stable|release|version|edition|build|revision|"
						+ "standard|operating\\s+system|os|please|tell\\s+me|" + "find|look\\s+up|search|again|deep\\s+search|web|" + "online|19\\d{2}|20\\d{2})\\b", " ")
				.replaceAll("[^\\p{L}\\p{N}]+", " ").replaceAll("\\s+", " ").trim();
		List<String> topicTokens = java.util.Arrays.stream(topic.split("\\s+")).filter(token -> token.length() >= 2 || token.equals("c")).distinct().toList();
		if (topicTokens.isEmpty()) {
			return false;
		}
		/*
		 * Keep the source title and URL available for identifying the product, but do
		 * not accept a page merely because the product appears in its URL.
		 *
		 * A release/currentness claim must still contain a version-like token and
		 * release/currentness language in the same clause.
		 */
		String searchable = title + "\n" + urls + "\n" + raw.substring(0, Math.min(raw.length(), 50000));
		String[] clauses = searchable.split("(?<=[.!?])\\s+|[\\r\\n;]+");
		Pattern versionPattern = Pattern.compile("(?i)(?<![\\p{L}\\p{N}])" + "(?:[a-z]{1,20}\\s*)?" + "\\d{1,4}(?:\\.\\d+){0,3}" + "(?![\\p{L}\\p{N}])");
		Pattern currentnessPattern = Pattern.compile("(?i)\\b(?:latest|current|newest|stable|most recent|" + "supported|ratified|approved)\\b");
		Pattern releasePattern = Pattern.compile("(?i)\\b(?:version|release|standard|revision|edition|" + "build|lts|long term support|feature release)\\b");
		Pattern productTerminology = subject.isKnown() ? subject.profile().subjectPattern() : null;
		boolean cLanguageQuestion = subject.is("c") || (topicTokens.size() == 1 && topicTokens.get(0).equals("c"));
		List<String> subjectTokens = subject.isKnown() || subject.productTokens().isEmpty() ? topicTokens : subject.productTokens();
		for (String clause : clauses) {
			if (clause.isBlank()) {
				continue;
			}
			String normalizedClause = clause.replaceAll("[^\\p{L}\\p{N}]+", " ").replaceAll("\\s+", " ").trim();
			boolean topicPresent;
			/*
			 * A registered product is recognised by all of its names (Java = JDK = JRE).
			 * Otherwise the subject's own words must appear, not any word of the question
			 * ("pandas latest version python" needs "pandas").
			 */
			if (cLanguageQuestion) {
				topicPresent = ClaimVerifier.containsCStandardEvidence(clause);
			} else if (productTerminology != null) {
				topicPresent = productTerminology.matcher(VersionProfiles.normalizeQuestion(clause)).find();
			} else {
				topicPresent = subjectTokens.stream().anyMatch(token -> Pattern.compile("(?i)(?<![\\p{L}\\p{N}])" + Pattern.quote(token) + "(?![\\p{L}\\p{N}])").matcher(normalizedClause).find());
			}
			if (!topicPresent || !currentnessPattern.matcher(clause).find() || !releasePattern.matcher(clause).find()) {
				continue;
			}
			Matcher versionMatcher = versionPattern.matcher(clause);
			while (versionMatcher.find()) {
				String version = versionMatcher.group().trim();
				/*
				 * A year is not a product version for this relevance decision.
				 */
				if (!version.matches("(?:19|20)\\d{2}")) {
					return true;
				}
			}
		}
		return false;
	}

	/** Release/download page on one of the question's product's own version sources. */
	static boolean isOfficialReleasePage(String question, String value) {
		if (value == null || value.isBlank()) {
			return false;
		}
		VersionSubject subject = VersionProfiles.detect(question);
		return subject.isKnown() && subject.profile().isReleasePage(value);
	}

	/** Title of each search result, by normalized URL ("1. Title" line followed by "URL: ..."). */
	final Map<String, String> searchResultTitles = new java.util.HashMap<>();
	static final Pattern SEARCH_RESULT_ENTRY = Pattern.compile("(?m)^\\d+\\.\\s+(.+)\\R\\s*URL:\\s*(https?://\\S+)");

	void recordSearchResultTitles(String content) {
		Matcher entry = SEARCH_RESULT_ENTRY.matcher(content);
		while (entry.find()) {
			try {
				searchResultTitles.putIfAbsent(normalizeUrl(FetchedPages.cleanSourceUrl(entry.group(2))), entry.group(1).strip());
			} catch (RuntimeException ignored) {
				// Not a usable address.
			}
		}
	}

	static final Pattern NEWER_VERSION_LINE = Pattern.compile("(?m)^" + Pattern.quote(com.java.ai.cli.web.WebClient.NEWER_VERSION_LABEL) + "\\s+(https?://\\S+)\\s*$");
	static final Pattern FETCHED_URL_LINE = Pattern.compile("(?m)^URL:\\s*(https?://\\S+)");

	/**
	 * A fetched page that names its own newer edition on the same site (the "Newer version
	 * page:" line WebClient adds) makes that address fetchable, as if a search had returned it.
	 * (D-22)
	 */
	/**
	 * An address from version-profiles.json (a product's Wikipedia article) may be
	 * fetched without appearing in search results. Never called with a URL the model
	 * proposed.
	 */
	void allowConfiguredUrl(String url) {
		String normalized = normalizeUrl(url);
		searchedUrls.add(normalized);
		originalSearchedUrls.putIfAbsent(normalized, url);
	}

	void recordNewerVersionPage(String content) {
		Matcher newer = NEWER_VERSION_LINE.matcher(content);
		Matcher fetched = FETCHED_URL_LINE.matcher(content);
		if (!newer.find() || !fetched.find()) {
			return;
		}
		try {
			java.net.URI from = java.net.URI.create(fetched.group(1));
			java.net.URI to = java.net.URI.create(newer.group(1));
			if (from.getHost() == null || !from.getHost().equalsIgnoreCase(to.getHost())) {
				return;
			}
			String normalized = normalizeUrl(newer.group(1));
			searchedUrls.add(normalized);
			originalSearchedUrls.putIfAbsent(normalized, newer.group(1));
			if (isOfficialUrl(normalized)) {
				officialSearchedUrls.add(normalized);
			}
		} catch (RuntimeException ignored) {
			// Not a usable address.
		}
	}

	void record(ToolCall call, ToolResult result, String resultCount) {
		// Always track search provenance for this turn. Required-research decisions
		// depend on actual executed tool results, not on the model's assertions.
		if (call == null || result == null) {
			return;
		}
		if ("web_search".equals(call.name())) {
			searchAttempts++;
			if (result.success() && resultCount != null && !"unavailable".equals(resultCount)) {
				try {
					if (Integer.parseInt(resultCount) > 0) {
						recordSearchResultTitles(Objects.requireNonNullElse(result.content(), ""));
						Matcher urls = FetchedPages.URL_PATTERN.matcher(Objects.requireNonNullElse(result.content(), ""));
						while (urls.find()) {
							String candidate = FetchedPages.cleanSourceUrl(urls.group(1));
							try {
								String normalized = normalizeUrl(candidate);
								searchedUrls.add(normalized);
								originalSearchedUrls.putIfAbsent(normalized, candidate);
								if (isOfficialUrl(normalized)) {
									officialSearchedUrls.add(normalized);
								}
							} catch (RuntimeException ignored) {
								// Only valid HTTP(S) URLs may be considered.
							}
						}
						successfulSearchWithResults |= !searchedUrls.isEmpty();
						/*
						 * A search result snippet is not enough evidence for a factual answer. After
						 * any successful search that returns URLs, require a fetched page before
						 * synthesis unless the user explicitly forbade fetching.
						 */
						if (fetchAvailable && !fetchForbidden && !searchedUrls.isEmpty()) {
							requiresSuccessfulFetch = true;
							continuationRequired = true;
						}
					}
				} catch (NumberFormatException ignored) {
					// A malformed count does not prove usable URLs were returned.
				}
			}
			if (Boolean.getBoolean("java-ai-cli.agent.debug")) {
				AgentLog.LOGGER.log(System.Logger.Level.INFO,
						"[agent] Research URL provenance: searchAttempts=" + searchAttempts + "; capturedUrls=" + searchedUrls.size() + "; officialUrls=" + officialSearchedUrls.size());
			}
			return;
		}
		if ("web_fetch".equals(call.name())) {
			fetchAttempted = true;
			String requestedFetchUrl = null;
			try {
				Object requestedValue = JsonParser.parseObject(call.argumentsJson()).get("url");
				if (requestedValue instanceof String requestedText && !requestedText.isBlank()) {
					requestedFetchUrl = normalizeUrl(requestedText);
				}
			} catch (RuntimeException ignored) {
				// Malformed requests cannot be recorded as successful fetches.
			}
			if (requestedFetchUrl != null) {
				fetchAttemptedUrls.add(requestedFetchUrl);
			}
			if (result.success()) {
				String content = Objects.requireNonNullElse(result.content(), "");
				recordNewerVersionPage(content);
				Matcher statusMatcher = HTTP_STATUS_PATTERN.matcher(content);
				Matcher urlMatcher = FetchedPages.URL_PATTERN.matcher(content);
				boolean validStatus = false;
				if (statusMatcher.find()) {
					try {
						int status = Integer.parseInt(statusMatcher.group(1));
						validStatus = status >= 200 && status < 300;
					} catch (NumberFormatException ignored) {
						// Invalid status metadata is not a successful fetch.
					}
				}
				String fetchedUrl = null;
				boolean validSource = true;
				if (urlMatcher.find()) {
					try {
						fetchedUrl = normalizeUrl(urlMatcher.group(1));
					} catch (RuntimeException ignored) {
						validSource = false;
					}
				} else if (requiresOfficialDomain()) {
					validSource = false;
				}
				if (requiresOfficialDomain()) {
					validSource &= fetchedUrl != null && isOfficialUrl(fetchedUrl);
					if (!validSource) {
						fetchBlockedForNonOfficialUrl = true;
						continuationRequired = true;
					}
				}
				boolean substantiveContent = !isTimeSensitiveFactQuestion() || FetchedPages.hasSubstantiveFetchedText(content);
				boolean relevantCurrentVersionSource = !isCurrentVersionQuestion() || isCurrentVersionSourceRelevant(content, requestedFetchUrl, fetchedUrl);
				if (validStatus && validSource && requestedFetchUrl != null && !content.isBlank() && substantiveContent && relevantCurrentVersionSource) {
					successfulFetch = true;
					successfulFetchedUrls.add(requestedFetchUrl);
					if (fetchedUrl != null) {
						successfulFetchedUrls.add(fetchedUrl);
					}
					continuationRequired = false;
				} else if (validStatus && validSource && requestedFetchUrl != null && isTimeSensitiveFactQuestion() && (!substantiveContent || !relevantCurrentVersionSource)) {
					continuationRequired = true;
					String reason = !substantiveContent ? "page had too little readable text" : "page did not contain relevant release evidence for the requested topic";
					AgentLog.LOGGER.log(System.Logger.Level.DEBUG, "Research fetch did not qualify: HTTP succeeded but the " + reason + "; continuing research");
				}
			}
		}
	}

	/**
	 * Adds application-computed source classification to model-visible search
	 * results. Classification is based on URL host, never title or snippet.
	 */
	String annotateSearchResult(ToolCall call, String content) {
		if (!requiresOfficialDomain() || call == null || !"web_search".equals(call.name()) || content == null || content.isBlank()) {
			return content;
		}
		StringBuilder annotated = new StringBuilder();
		for (String line : content.split("\\R", -1)) {
			annotated.append(line);
			Matcher matcher = FetchedPages.URL_PATTERN.matcher(line);
			if (matcher.find()) {
				String candidate = FetchedPages.cleanSourceUrl(matcher.group(1));
				String classification = "UNRECOGNIZED_OR_THIRD_PARTY_DOMAIN";
				try {
					String normalized = normalizeUrl(candidate);
					if (officialSearchedUrls.contains(normalized) && isOfficialUrl(normalized)) {
						classification = "RECOGNIZED_OFFICIAL_DOMAIN";
					}
				} catch (RuntimeException ignored) {
					classification = "INVALID_URL";
				}
				annotated.append("\nApplication source classification: ").append(classification);
			}
			annotated.append('\n');
		}
		return annotated.toString().stripTrailing();
	}

	/**
	 * Rejects unsearched URLs, false official-source claims, and claims that URLs
	 * were fetched when the application did not record a successful fetch.
	 */
	boolean hasUnsupportedOfficialClaims(String answer) {
		if (!requiresOfficialDomain() || answer == null || answer.isBlank()) {
			return false;
		}
		boolean makesOfficialClaim = OFFICIAL_CLAIM_PATTERN.matcher(answer).find();
		boolean makesFetchClaim = FETCH_CLAIM_PATTERN.matcher(answer).find();
		if (makesFetchClaim && !successfulFetch) {
			return true;
		}
		boolean makesGroupVerificationClaim = URLS_VERIFICATION_CLAIM_PATTERN.matcher(answer).find();
		boolean mixedOfficialAndThirdPartyResults = searchedUrls.stream().anyMatch(url -> !officialSearchedUrls.contains(url));
		if (makesGroupVerificationClaim && mixedOfficialAndThirdPartyResults) {
			return true;
		}
		Matcher matcher = ANY_URL_PATTERN.matcher(answer);
		while (matcher.find()) {
			String candidate = FetchedPages.cleanSourceUrl(matcher.group());
			String normalized;
			try {
				normalized = normalizeUrl(candidate);
			} catch (RuntimeException ignored) {
				return true;
			}
			if (!searchedUrls.contains(normalized) && !successfulFetchedUrls.contains(normalized)) {
				return true;
			}
			if (makesFetchClaim && !successfulFetchedUrls.contains(normalized)) {
				return true;
			}
			if (makesOfficialClaim && !officialSearchedUrls.contains(normalized) && !successfulFetchedUrls.contains(normalized)) {
				return true;
			}
			if (makesOfficialClaim && !isOfficialUrl(normalized)) {
				return true;
			}
		}
		boolean successfullyFetchedOfficialSource = successfulFetchedUrls.stream().anyMatch(this::isOfficialUrl);
		return makesOfficialClaim && officialSearchedUrls.isEmpty() && !successfullyFetchedOfficialSource;
	}

	int registerRejectedOfficialClaim() {
		rejectedOfficialClaims++;
		return rejectedOfficialClaims;
	}

	void requireOfficialClaimCorrection() {
		officialClaimCorrectionRequired = true;
	}

	ModelResponse officialClaimLimitationResponse(List<Message> conversationHistory, ModelStreamHandler handler) {
		String source = successfulFetchedUrls.stream().findFirst().orElseGet(() -> officialSearchedUrls.stream().findFirst().orElse(""));
		String content = "I rejected the generated answer because it made an unsupported " + "claim about official or verified URLs. "
				+ (source.isBlank() ? "No recognized official source URL was verified by the application." : "The application recognized and fetched this official source: " + source + ".")
				+ " Other search results were not treated as official. " + "I cannot safely present the rejected answer as verified.";
		conversationHistory.add(Message.assistant(content));
		if (handler != null) {
			handler.onText(content);
		}
		return new ModelResponse(content);
	}

	boolean isOfficialUrl(String normalizedUrl) {
		if (!requiresOfficialSource) {
			return true;
		}
		if (officialHosts.isEmpty()) {
			return false;
		}
		try {
			String host = URI.create(normalizedUrl).getHost();
			if (host == null) {
				return false;
			}
			String normalizedHost = host.toLowerCase(Locale.ROOT);
			return officialHosts.stream().anyMatch(allowed -> normalizedHost.equals(allowed) || normalizedHost.endsWith("." + allowed));
		} catch (RuntimeException exception) {
			return false;
		}
	}

	static Set<String> officialHostsFor(String question) {
		String lower = Objects.requireNonNullElse(question, "").toLowerCase(Locale.ROOT);
		if (lower.contains("fifa") || lower.contains("fifas") || lower.contains("world cup")) {
			return Set.of("fifa.com");
		}
		Optional<VersionProfile> product = VersionProfiles.mentioned(question);
		if (product.isPresent()) {
			return product.get().officialHosts();
		}
		if (lower.contains("github")) {
			return Set.of("docs.github.com", "github.com");
		}
		return Set.of();
	}

	String normalizeUrl(String value) {
		URI uri = URI.create(value.trim()).normalize();
		String scheme = uri.getScheme();
		String host = uri.getHost();
		if (scheme == null || host == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https")) || uri.getUserInfo() != null) {
			throw new IllegalArgumentException("Invalid HTTP URL");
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
		while (path.length() > 1 && path.endsWith("/")) {
			path = path.substring(0, path.length() - 1);
		}
		return scheme + "://" + host + (port < 0 ? "" : ":" + port) + path + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
	}

	ModelResponse limitationResponse(List<Message> conversationHistory, ModelStreamHandler handler) {
		String content;
		if (requiresOfficialDomain() && officialSearchedUrls.isEmpty()) {
			if (searchAttempts == 0) {
				content = "I couldn't verify the requested current-version claim because no web search was successfully executed during this turn. I won't guess from memory for a time-sensitive version question. Please retry the research request.";
			} else if (searchedUrls.isEmpty()) {
				content = "I couldn't verify the requested claim because the executed searches returned no usable source URLs. I won't guess from memory or claim official verification. Please retry with a different query or search engine.";
			} else {
				content = "I couldn't verify the requested claim because the search results " + "did not provide a URL on a recognized official "
						+ "domain for this product. I did not treat third-party pages " + "as official sources. Please retry with a different "
						+ "official-documentation search or provide the official URL.";
			}
		} else {
			content = "I couldn't complete the requested source verification " + "because no source page was successfully fetched from a " + "qualifying source during this turn. Search results alone "
					+ "do not establish what the page says, so I can't responsibly " + "explain the detail as though I had read the fetched content. "
					+ "Please retry, or provide the source URL/content.";
		}
		conversationHistory.add(Message.assistant(content));
		if (handler != null) {
			handler.onText(content);
		}
		return new ModelResponse(content);
	}

	boolean shouldBlockCrawler() {
		return requiresSuccessfulFetch && !explicitlyRequestsCrawler;
	}
}
