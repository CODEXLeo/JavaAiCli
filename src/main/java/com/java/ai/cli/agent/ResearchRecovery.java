package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import com.java.ai.cli.agent.log.AgentLog;

import com.java.ai.cli.agent.answer.EvidenceAnswers;
import com.java.ai.cli.agent.evidence.FetchedPages;
import com.java.ai.cli.agent.evidence.SourceRanking;
import com.java.ai.cli.agent.query.ResearchQueries;
import com.java.ai.cli.agent.question.QuestionClassifier;
import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.version.LtsEvidence;
import com.java.ai.cli.version.StructuredVersionEvidence;
import com.java.ai.cli.version.VersionProfiles;
import com.java.ai.cli.version.VersionSubject;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * What the application does when the model's own research falls short: search the product's official
 * source, read the product's Wikipedia article, look for two agreeing independent reports, search a reference
 * site for a full birth date, and keep model queries on the user's topic.
 */
final class ResearchRecovery {

	private final AgentContext context;
	private final ToolRegistry toolRegistry;
	private final EvidenceAnswers evidenceAnswers;
	private ToolExecutor toolExecutor;

	ResearchRecovery(AgentContext context, ToolRegistry toolRegistry, EvidenceAnswers evidenceAnswers) {
		this.context = context;
		this.toolRegistry = toolRegistry;
		this.evidenceAnswers = evidenceAnswers;
	}

	/** The executor runs this class's rewritten queries, and this class runs tools through it. */
	void useExecutor(ToolExecutor toolExecutor) {
		this.toolExecutor = toolExecutor;
	}

	void recoverBirthDateEvidence(String question, List<Message> conversationHistory, Set<String> executedCallKeys, int iteration, ResearchBudget researchBudget,
			ResearchFailureState researchFailureState, ResearchEnforcementState researchEnforcement, int turnStartIndex) {
		if (!context.allowsTool("web_fetch") || !toolRegistry.contains("web_fetch")) {
			return;
		}
		if (researchBudget.fetchCount() >= researchBudget.maxFetches()) {
			if (!researchBudget.grantBirthDateLookup()) {
				return;
			}
			AgentLog.debug("Birth-date recovery: the fetched pages lack a full birth date and the fetches are spent; allowing one more search and two fetches");
		}
		fetchTrustedBirthDateCandidates(question, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement, turnStartIndex);
		if (ResearchAnswerGuard.hasSupportedBirthDate(question, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex))
				|| researchBudget.searchCount() >= researchBudget.maxSearches() || researchBudget.fetchCount() >= researchBudget.maxFetches()
				|| !context.allowsTool("web_search") || !toolRegistry.contains("web_search")) {
			return;
		}
		/*
		 * Search the reference site whose infobox states the full date, then fetch from those
		 * results. (D-23)
		 */
		String query = ResearchQueries.birthDateRecoveryQuery(question);
		ToolCall searchCall = new ToolCall("birth-date-evidence-search-" + iteration, "web_search", "{\"query\":\"" + escapeJson(query) + "\"}");
		if (executedCallKeys.contains(searchCall.name() + "\n" + searchCall.argumentsJson())) {
			return;
		}
		AgentLog.debug("Birth-date recovery: fetched pages lack a full birth date; searching a reference site: " + query);
		// The first search produced no page with the full date: that is what permits the second.
		researchBudget.markLastSearchAsInsufficient();
		conversationHistory.add(Message.assistant("", List.of(searchCall)));
		toolExecutor.executeToolCalls(List.of(searchCall), conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement);
		fetchTrustedBirthDateCandidates(question, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement, turnStartIndex);
	}

	void fetchTrustedBirthDateCandidates(String question, List<Message> conversationHistory, Set<String> executedCallKeys, int iteration, ResearchBudget researchBudget,
			ResearchFailureState researchFailureState, ResearchEnforcementState researchEnforcement, int turnStartIndex) {
		// Untrusted URLs would be blocked at fetch time anyway; skipping them keeps the log readable.
		List<String> candidates = researchEnforcement.searchedUrls.stream().filter(url -> !researchEnforcement.fetchAttemptedUrls.contains(url))
				.filter(url -> ResearchAnswerGuard.isTrustedBirthDateSourceUrl(researchEnforcement.originalSearchedUrls.getOrDefault(url, url)))
				.sorted(Comparator.comparingInt((String url) -> SourceRanking.birthDateUrlPriority(question, url)).reversed()).toList();
		for (String candidateUrl : candidates) {
			if (ResearchAnswerGuard.hasSupportedBirthDate(question, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex))) {
				return;
			}
			if (researchBudget.fetchCount() >= researchBudget.maxFetches()) {
				if (!researchBudget.grantBirthDateLookup()) {
					return;
				}
				AgentLog.debug("Birth-date recovery: the fetched pages lack a full birth date and the fetches are spent; allowing one more search and two fetches");
			}
			String exactUrl = researchEnforcement.originalSearchedUrls.getOrDefault(candidateUrl, candidateUrl);
			ToolCall fetchCall = new ToolCall("birth-date-evidence-fetch-" + iteration + "-" + researchBudget.fetchCount(), "web_fetch", "{\"url\":\"" + escapeJson(exactUrl) + "\"}");
			String callKey = fetchCall.name() + "\n" + fetchCall.argumentsJson();
			if (executedCallKeys.contains(callKey)) {
				continue;
			}
			conversationHistory.add(Message.assistant("", List.of(fetchCall)));
			int fetchesBefore = researchBudget.fetchAttempts();
			toolExecutor.executeToolCalls(List.of(fetchCall), conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement);
			if (researchBudget.fetchAttempts() == fetchesBefore) {
				continue;
			}
		}
	}

	/**
	 * After the product's own pages failed to establish the latest version: fetch up
	 * to two independent trusted reports (one extra fetch is granted, once) and
	 * answer only if two of them agree. Never for LTS questions, and never when the
	 * user asked for an official source.
	 */
	ModelResponse independentReportsStage(String question, List<Message> conversationHistory, Set<String> executedCallKeys, int iteration, ResearchBudget researchBudget,
			ResearchFailureState researchFailureState, ResearchEnforcementState researchEnforcement, ModelStreamHandler handler, int turnStartIndex) {
		if (LtsEvidence.isLtsQuestion(question) || !researchEnforcement.allowIndependentReports(true)) {
			return null;
		}
		try {
			/*
			 * Official evidence first: answer from the pages already fetched before spending another search. (D-24)
			 */
			ModelResponse answer = evidenceAnswers.deterministicCurrentVersionResponse(question, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), handler);
			if (answer != null || !researchBudget.grantExtraFetch()) {
				return answer;
			}
			// Not when every search failed: the provider is down and another search would fail too.
			if (ResearchQueries.hasOfficialRecoveryQuery(question) && !researchEnforcement.searchedUrls.isEmpty()) {
				/*
				 * Java and C have a known official page and a search that finds it. Try that
				 * before news reports: C is an ISO standard, and news sites rarely state it.
				 */
				researchBudget.grantExtraSearch();
				AgentLog.debug("Official pages did not establish the version; searching the product's official source");
				researchBudget.markLastSearchAsInsufficient();
				if (recoverRequiredResearch(question, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement)) {
					answer = evidenceAnswers.deterministicCurrentVersionResponse(question, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), handler);
					if (answer != null) {
						return answer;
					}
				}
			}
			AgentLog.debug("Official pages did not establish the version; looking for two agreeing independent reports");
			/*
			 * The independent-reports stage needs a search of its own, so grant one when the model has used both. (D-25)
			 */
			if (researchBudget.searchCount() >= researchBudget.maxSearches() && !researchEnforcement.searchedUrls.isEmpty()) {
				researchBudget.grantExtraSearch();
			}
			preferIndependentReports = true;
			for (int round = 0; round < 2 && researchBudget.fetchCount() < researchBudget.maxFetches(); round++) {
				researchBudget.markLastSearchAsInsufficient();
				if (!recoverRequiredResearch(question, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement)) {
					break;
				}
				answer = evidenceAnswers.independentReportsResponse(question, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), handler);
				if (answer != null) {
					return answer;
				}
			}
			/*
			 * One trusted page stated a version (Wikipedia's infobox: Android 17) but no
			 * second one agreed yet. Search the news sites for that version, with one more
			 * search and fetch granted for it.
			 */
			VersionSubject subject = VersionProfiles.detect(question);
			/*
			 * Only for products whose profile names the article (Android). Whether a search
			 * returns it is luck: 12:34 it did; 18:51 and 19:09 only "Android version
			 * history" came back, and 19:09 "site:en.wikipedia.org Android" found only the
			 * disambiguation page. So fetch the address from the profile, and search for it
			 * only if that fails (a renamed article). The model still cannot fetch a URL that
			 * no search returned; only addresses written in version-profiles.json can.
			 */
			if (subject.isKnown() && subject.profile().wikipediaArticleUrl() != null && !hasWikipediaInfobox(subject, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex))
					&& researchBudget.grantWikipediaLookup()) {
				String articleUrl = subject.profile().wikipediaArticleUrl();
				AgentLog.debug("No fetched page has Wikipedia's infobox; fetching the article named in the " + subject.profile().displayName() + " profile: " + articleUrl);
				researchEnforcement.allowConfiguredUrl(articleUrl);
				ToolCall articleFetch = new ToolCall("auto-wikipedia-article-" + iteration, "web_fetch", "{\"url\":\"" + escapeJson(articleUrl) + "\"}");
				if (!executedCallKeys.contains(articleFetch.name() + "\n" + articleFetch.argumentsJson())) {
					conversationHistory.add(Message.assistant("", List.of(articleFetch)));
					toolExecutor.executeToolCalls(List.of(articleFetch), conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement);
				}
				if (!hasWikipediaInfobox(subject, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex)) && !researchEnforcement.searchedUrls.isEmpty()) {
					AgentLog.debug("The profile's article gave no infobox; searching Wikipedia for it");
					wikipediaArticleLookup = true;
					try {
						researchBudget.markLastSearchAsInsufficient();
						recoverRequiredResearch(question, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement);
					} finally {
						wikipediaArticleLookup = false;
					}
				}
			}
			java.util.Optional<Map.Entry<String, String>> proposed = com.java.ai.cli.version.IndependentReports.strongestStatement(subject,
					FetchedPages.successfulFetchedPages(FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex)));
			if (proposed.isPresent() && researchBudget.grantConfirmation()) {
				confirmationVersion = proposed.get().getKey();
				AgentLog.debug("One trusted source states " + confirmationVersion + " (" + proposed.get().getValue() + "); searching news sites for a second report");
				researchBudget.markLastSearchAsInsufficient();
				if (recoverRequiredResearch(question, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement)) {
					answer = evidenceAnswers.independentReportsResponse(question, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), handler);
					if (answer != null) {
						return answer;
					}
				}
			}
			return evidenceAnswers.wikipediaInfoboxResponse(question, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), handler);
		} finally {
			preferIndependentReports = false;
			confirmationVersion = null;
			researchEnforcement.allowIndependentReports(false);
		}
	}

	/** True while recovery looks for the product's main Wikipedia article. */
	private boolean wikipediaArticleLookup;

	boolean hasWikipediaInfobox(VersionSubject subject, List<Message> history) {
		for (Map.Entry<String, String> page : FetchedPages.successfulFetchedPages(history)) {
			if (com.java.ai.cli.version.IndependentReports.wikipediaLatestRelease(subject, page.getKey(), page.getValue()).isPresent()) {
				return true;
			}
		}
		return false;
	}

	/** The version a confirming news search looks for, while one is running. */
	private String confirmationVersion;

	/** True while recovery should prefer independent trusted sites over more official pages. */
	private boolean preferIndependentReports;

	/**
	 * Deterministically completes required research when the model tries to return
	 * a final answer before a qualifying page has been fetched.
	 *
	 * Every tool call still passes through executeToolCalls(), so ToolRegistry
	 * permissions, ResearchBudget reservations, search-to-fetch URL provenance,
	 * privacy filtering, and failure reporting remain authoritative.
	 *
	 * Returns true when at least one recovery tool step was attempted. The caller
	 * must ask the selected model again so it synthesizes the newly collected
	 * evidence instead of returning its pre-research answer.
	 */
	boolean recoverRequiredResearch(String question, List<Message> conversationHistory, Set<String> executedCallKeys, int iteration, ResearchBudget researchBudget,
			ResearchFailureState researchFailureState, ResearchEnforcementState researchEnforcement) {
		if (!researchEnforcement.requiresSuccessfulFetch()) {
			return false;
		}
		if (researchEnforcement.successfulFetch() && !researchBudget.evidenceInsufficient()) {
			return false;
		}
		if (!context.allowsTool("web_search") || !context.allowsTool("web_fetch") || !toolRegistry.contains("web_search") || !toolRegistry.contains("web_fetch")) {
			AgentLog.debug("Research recovery unavailable: web_search or web_fetch " + "is not registered/permitted");
			return false;
		}
		boolean attemptedAnyStep = false;
		int recoverySteps = 0;
		int maximumRecoverySteps = researchBudget.maxSearches() + researchBudget.maxFetches();
		while ((!researchEnforcement.successfulFetch() || (researchBudget.evidenceInsufficient() && researchBudget.fetchCount() < researchBudget.maxFetches())) && recoverySteps < maximumRecoverySteps) {
			/*
			 * Prefer an exact URL returned by search. When official-source enforcement is
			 * active, use only recognized official hosts.
			 */
			Set<String> candidates = researchEnforcement.requiresOfficialDomain() && !preferIndependentReports ? researchEnforcement.officialSearchedUrls : researchEnforcement.searchedUrls;
			List<String> eligibleCandidates = candidates.stream().filter(url -> !researchEnforcement.fetchAttemptedUrls.contains(url)).toList();
			// Every attempted fetch, readable or not: an unreadable fifa.com page is refunded
			// from fetchCount and never becomes a "successful" fetch, but its host was tried.
			if (QuestionClassifier.isFifaWorldCupWinnerQuestion(question) && !researchEnforcement.fetchAttemptedUrls.isEmpty() && !researchEnforcement.requiresOfficialDomain()) {
				Set<String> alreadyFetchedHosts = new LinkedHashSet<>();
				for (String fetchedUrl : researchEnforcement.fetchAttemptedUrls) {
					String host = FetchedPages.hostOfUrl(fetchedUrl);
					if (!host.isBlank())
						alreadyFetchedHosts.add(host);
				}
				List<String> diverseCandidates = eligibleCandidates.stream().filter(url -> !alreadyFetchedHosts.contains(FetchedPages.hostOfUrl(url))).toList();
				if (!diverseCandidates.isEmpty()) {
					eligibleCandidates = diverseCandidates;
				} else if (researchBudget.searchCount() < researchBudget.maxSearches()) {
					/*
					 * Only more pages from a host already fetched (fifa.com, whose pages are
					 * built by JavaScript) remain. Search for news reports instead of fetching
					 * another page from the same host.
					 */
					researchBudget.markLastSearchAsInsufficient();
					eligibleCandidates = List.of();
				}
			}
			/*
			 * For "latest X", a page about one release line (jdk.java.net/28 = JDK 28
			 * Early-Access, .../24all-relnotes.html) is never accepted as evidence, so
			 * fetching it only spends the fetch budget. Skip it; with nothing else left the
			 * loop below searches again instead.
			 */
			if (researchEnforcement.isCurrentVersionQuestion() && !VersionProfiles.detect(question).productName().isBlank()) {
				// Known products use their profile; others (gcc) the generic version and series rules.
				List<String> unscoped = eligibleCandidates.stream().filter(url -> !SourceRanking.isVersionScopedFor(question, url)).toList();
				if (unscoped.size() < eligibleCandidates.size()) {
					AgentLog.debug("Research recovery: skipped " + (eligibleCandidates.size() - unscoped.size()) + " version-scoped candidate(s) that cannot establish the latest release");
					if (unscoped.isEmpty()) {
						// The search produced nothing usable: that is what permits the second search.
						researchBudget.markLastSearchAsInsufficient();
					}
				}
				eligibleCandidates = unscoped;
			}
			if (wikipediaArticleLookup) {
				VersionSubject subject = VersionProfiles.detect(question);
				eligibleCandidates = eligibleCandidates.stream().filter(url -> SourceRanking.isMainWikipediaArticle(subject, url)).toList();
			} else if (preferIndependentReports) {
				Set<String> attemptedHosts = new LinkedHashSet<>();
				for (String attempted : researchEnforcement.fetchAttemptedUrls) {
					attemptedHosts.add(VersionProfiles.registrableDomain(attempted));
				}
				List<String> independent = eligibleCandidates.stream().filter(com.java.ai.cli.version.IndependentReports::isTrusted)
						.filter(url -> !attemptedHosts.contains(VersionProfiles.registrableDomain(url))).toList();
				eligibleCandidates = independent;
			}
			String candidateUrl = eligibleCandidates.stream()
					.sorted(Comparator.comparingInt((String url) -> SourceRanking.researchUrlPriority(question, url) + SourceRanking.titlePriority(question, researchEnforcement.searchResultTitles.get(url))).reversed())
					.findFirst().orElse(null);
			if (candidateUrl != null && researchBudget.fetchCount() < researchBudget.maxFetches()) {
				String exactSearchResultUrl = researchEnforcement.originalSearchedUrls.getOrDefault(candidateUrl, candidateUrl);
				ToolCall fetchCall = new ToolCall("auto-research-fetch-" + iteration + "-" + recoverySteps, "web_fetch", "{\"url\":\"" + escapeJson(exactSearchResultUrl) + "\"}");
				conversationHistory.add(Message.assistant("", List.of(fetchCall)));
				int fetchesBefore = researchBudget.fetchAttempts();
				toolExecutor.executeToolCalls(List.of(fetchCall), conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement);
				attemptedAnyStep = true;
				recoverySteps++;
				/*
				 * Stop if the budget rejected the call. Do not repeatedly attempt the same
				 * blocked operation.
				 */
				if (researchBudget.fetchAttempts() == fetchesBefore) {
					break;
				}
				continue;
			}
			/*
			 * No unattempted eligible URL remains. A new search is permitted only when the
			 * evidence justifies it and the shared budget allows it. The second query is
			 * deliberately broader or more authoritative.
			 */
			if (researchBudget.searchCount() >= researchBudget.maxSearches() || researchBudget.fetchCount() >= researchBudget.maxFetches()) {
				break;
			}
			String query = buildRecoverySearchQuery(question, researchBudget.searchCount());
			ToolCall searchCall = new ToolCall("auto-research-search-" + iteration + "-" + recoverySteps, "web_search", "{\"query\":\"" + escapeJson(query) + "\"}");
			String callKey = searchCall.name() + "\n" + searchCall.argumentsJson();
			if (executedCallKeys.contains(callKey)) {
				query = buildRecoverySearchQuery(question, 1);
				searchCall = new ToolCall("auto-research-search-" + iteration + "-" + recoverySteps + "-alternate", "web_search", "{\"query\":\"" + escapeJson(query) + "\"}");
				/*
				 * Never repeat a search whose results are already in the turn. (D-26)
				 */
				if (executedCallKeys.contains(searchCall.name() + "\n" + searchCall.argumentsJson())) {
					AgentLog.debug("Research recovery: the only remaining query was already searched; not repeating it");
					break;
				}
			}
			conversationHistory.add(Message.assistant("", List.of(searchCall)));
			int searchesBefore = researchBudget.searchCount();
			toolExecutor.executeToolCalls(List.of(searchCall), conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement);
			attemptedAnyStep = true;
			recoverySteps++;
			if (researchBudget.searchCount() == searchesBefore) {
				// The shared budget rejected the search; do not spin.
				break;
			}
		}
		return attemptedAnyStep;
	}

	ToolCall normalizeSearchToolCall(ToolCall requestedCall, ResearchEnforcementState researchEnforcement, ResearchBudget researchBudget, int iteration) {
		ToolCall normalized = normalizeSearchQuery(requestedCall, researchEnforcement, researchBudget, iteration);
		if (normalized == null || !"web_search".equals(normalized.name()) || !researchEnforcement.freeSearchOnly || normalized.argumentsJson().contains("\"freeOnly\"")) {
			return normalized;
		}
		// Plain facts: SearXNG only, so no search-API credit is spent.
		String arguments = normalized.argumentsJson().trim();
		if (!arguments.endsWith("}")) {
			return normalized;
		}
		return new ToolCall(normalized.id(), normalized.name(), arguments.substring(0, arguments.length() - 1) + ",\"engine\":\"searxng\",\"freeOnly\":true}");
	}

	ToolCall normalizeSearchQuery(ToolCall requestedCall, ResearchEnforcementState researchEnforcement, ResearchBudget researchBudget, int iteration) {
		if (requestedCall == null || !"web_search".equals(requestedCall.name())) {
			return requestedCall;
		}
		try {
			Object rawQuery = JsonParser.parseObject(requestedCall.argumentsJson()).get("query");
			// "Rust latest version. eb earch": the instruction to search is not a search term.
			if (rawQuery instanceof String directed && com.java.ai.cli.search.WebSearchDirective.isPresent(directed)) {
				String stripped = com.java.ai.cli.search.WebSearchDirective.strip(directed);
				if (!stripped.isBlank()) {
					requestedCall = new ToolCall(requestedCall.id(), requestedCall.name(), "{\"query\":\"" + escapeJson(stripped) + "\"}");
					rawQuery = stripped;
				}
			}
			if (!(rawQuery instanceof String query) || query.isBlank() || ResearchQueries.searchQueryMatchesQuestion(researchEnforcement.question, query)) {
				return requestedCall;
			}
			String correctedQuery = buildRecoverySearchQuery(researchEnforcement.question, researchBudget.searchCount());
			if (correctedQuery == null || correctedQuery.isBlank()) {
				return requestedCall;
			}
			AgentLog.debug("Search-query safeguard: replacing off-topic model query with one derived from the original user request; iteration=" + iteration);
			return new ToolCall(requestedCall.id(), requestedCall.name(), "{\"query\":\"" + escapeJson(correctedQuery) + "\"}");
		} catch (RuntimeException exception) {
			return requestedCall;
		}
	}

	String buildRecoverySearchQuery(String question, int searchNumber) {
		/*
		 * Keep recovery generic. Search the topic expressed by the user; do not
		 * maintain per-product URL templates, domain lists, or special search queries.
		 * Search providers construct their own request URLs, and only destination URLs
		 * present in actual results may be fetched.
		 */
		String topic = QuestionClassifier.limitQuery(QuestionClassifier.cleanResearchQuery(question));
		if (topic == null || topic.isBlank()) {
			topic = QuestionClassifier.limitQuery(QuestionClassifier.normalizeResearchQuestion(question));
		}
		String profiledTopic = ResearchQueries.profiledVersionTopic(question);
		if (profiledTopic != null) {
			topic = profiledTopic;
		}
		if (searchNumber <= 0) {
			return topic;
		}
		String lower = Objects.requireNonNullElse(question, "").toLowerCase(Locale.ROOT);
		boolean currentFact = QuestionClassifier.CURRENT_VERSION_REQUEST.matcher(lower).matches() || QuestionClassifier.CURRENT_EVENT_REQUEST.matcher(lower).matches()
				|| QuestionClassifier.TIME_SENSITIVE_FACT_REQUEST.matcher(lower).matches();
		if (QuestionClassifier.isFifaWorldCupWinnerQuestion(question)) {
			// The second search looks for independent match reports (Reuters, AP, BBC, ...).
			return QuestionClassifier.limitQuery(topic + " final result match report");
		}
		if (wikipediaArticleLookup) {
			return "site:en.wikipedia.org \"" + VersionProfiles.detect(question).profile().wikipediaArticle() + "\"";
		}
		if (preferIndependentReports) {
			/*
			 * Independent reports, restricted to trusted news sites. When a trusted page
			 * already stated a version (Wikipedia: Android 17), search for that version, so
			 * the search confirms a claim instead of looking blind.
			 */
			VersionSubject subject = VersionProfiles.detect(question);
			String text = confirmationVersion != null ? "\"" + StructuredVersionEvidence.displayName(subject, confirmationVersion) + "\" stable release" : topic + " stable release";
			StringBuilder query = new StringBuilder(QuestionClassifier.limitQuery(text));
			for (String site : com.java.ai.cli.version.IndependentReports.newsSites(subject)) {
				query.append(" site:").append(site);
			}
			return query.toString();
		}
		VersionSubject profiled = VersionProfiles.detect(question);
		if (currentFact && profiled.isKnown() && profiled.profile().officialQuery() != null && QuestionClassifier.CURRENT_VERSION_REQUEST.matcher(lower).matches()) {
			/*
			 * From the profile (Java: Oracle's downloads page names the latest release and the latest
			 * LTS together; C: iso.org marks the current edition "Published"). (D-27)
			 */
			return profiled.profile().officialQuery(searchNumber);
		}
		return QuestionClassifier.limitQuery(topic + (currentFact ? " official current source" : " official source"));
	}

	String escapeJson(String value) {
		StringBuilder escaped = new StringBuilder(value.length() + 16);
		for (int i = 0; i < value.length(); i++) {
			char character = value.charAt(i);
			switch (character) {
			case '\\' -> escaped.append("\\\\");
			case '"' -> escaped.append("\\\"");
			case '\n' -> escaped.append("\n");
			case '\r' -> escaped.append("\\r");
			case '\t' -> escaped.append("\\t");
			default -> {
				if (character < 0x20) {
					escaped.append(String.format("\\u%04x", (int) character));
				} else {
					escaped.append(character);
				}
			}
			}
		}
		return escaped.toString();
	}
}
