package com.java.ai.cli.agent.answer;

import com.java.ai.cli.agent.log.AgentLog;
import com.java.ai.cli.version.GenericVersionEvidenceExtractor;
import com.java.ai.cli.agent.answer.EventResults;
import com.java.ai.cli.agent.answer.ReleaseDates;
import com.java.ai.cli.agent.evidence.FetchedPages;
import com.java.ai.cli.agent.evidence.SourceRanking;
import com.java.ai.cli.agent.question.QuestionClassifier;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.MessageRole;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.version.LtsEvidence;
import com.java.ai.cli.version.StructuredVersionEvidence;
import com.java.ai.cli.version.VersionProfiles;
import com.java.ai.cli.version.VersionSubject;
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
 * Answers built by the application from fetched evidence, not by the model: the current version from an
 * official page or two agreeing reports, an LTS release, a tournament result, and the fallbacks used when the
 * evidence is incomplete.
 */
public final class EvidenceAnswers {

	private final PrivacyFilter privacyFilter;

	public EvidenceAnswers(PrivacyFilter privacyFilter) {
		this.privacyFilter = java.util.Objects.requireNonNull(privacyFilter, "privacyFilter must not be null");
	}

	public static final int MAX_PARTIAL_RESULTS = 4;

	public static final int MAX_PARTIAL_RESULT_LENGTH = 1200;

	/**
	 * Header of the application-generated bibliography. Only the application may
	 * produce it, and only from this turn's real tool messages.
	 */
	/*
	 * Current-version recovery intentionally uses the same generic search/fetch
	 * pipeline as every other research question. Product knowledge lives in
	 * version-profiles.json (official sources, statements, scoped pages), not here.
	 */

	/**
	 * The current version built from the fetched pages: a statement or the structure of an official page first,
	 * then two agreeing independent reports, then an explicit "latest version" sentence. Null when the pages do
	 * not establish it.
	 */
	public ModelResponse deterministicCurrentVersionResponse(String question, List<Message> history, ModelStreamHandler handler) {
		if (com.java.ai.cli.version.LtsEvidence.isLtsQuestion(question)) {
			return ltsVersionResponse(question, history, handler);
		}
		ModelResponse structured = structuredVersionResponse(question, history, handler);
		if (structured != null) {
			return structured;
		}
		ModelResponse reported = independentReportsResponse(question, history, handler);
		return reported != null ? reported : genericCurrentVersionResponse(question, history, handler);
	}

	/**
	 * "latest java LTS version" is answered only from a page that names its latest
	 * LTS release. The newest release overall (JDK 27) is a different answer, so the
	 * "latest" rules are not consulted at all: returning null leaves the turn to
	 * the model, whose answer the guard then checks against the same LTS evidence.
	 */
	public ModelResponse ltsVersionResponse(String question, List<Message> history, ModelStreamHandler handler) {
		VersionSubject subject = VersionProfiles.detect(question);
		java.util.Optional<com.java.ai.cli.version.LtsEvidence.Finding> found = com.java.ai.cli.version.LtsEvidence.best(subject, FetchedPages.successfulFetchedPages(history));
		if (found.isEmpty()) {
			AgentLog.debug("LTS evidence: no fetched trusted page states the latest LTS release");
			return null;
		}
		com.java.ai.cli.version.LtsEvidence.Finding finding = found.get();
		AgentLog.debug("LTS evidence: " + finding.version() + " from " + finding.url());
		String result = privacyFilter.filter(com.java.ai.cli.version.LtsEvidence.displayName(subject, finding.version())
				+ " is the latest long-term support (LTS) release, as stated on the official page.\nSource: " + finding.url());
		history.add(Message.assistant(result));
		if (handler != null) {
			handler.onText(result);
		}
		return new ModelResponse(result);
	}

	public ModelResponse structuredVersionResponse(String question, List<Message> history, ModelStreamHandler handler) {
		VersionSubject subject = VersionProfiles.detect(question);
		java.util.Optional<StructuredVersionEvidence.Finding> found = StructuredVersionEvidence.best(subject, FetchedPages.successfulFetchedPages(history));
		if (found.isEmpty()) {
			return null;
		}
		StructuredVersionEvidence.Finding finding = found.get();
		AgentLog.debug("Structured version evidence: " + finding.version() + " (" + finding.rule() + ") from " + finding.url());
		String lts = StructuredVersionEvidence.latestLts(subject, finding.version(), FetchedPages.successfulFetchedPages(history));
		String ltsNote = lts == null || StructuredVersionEvidence.sameVersion(subject, lts, finding.version()) ? "" : " The latest LTS release is " + StructuredVersionEvidence.displayName(subject, lts) + ".";
		String result = privacyFilter.filter(StructuredVersionEvidence.displayName(subject, finding.version()) + " is the latest current release, " + finding.rule() + "." + ltsNote
				+ ReleaseDates.releaseDateNote(question, finding.version(), finding.url(), FetchedPages.successfulFetchedPages(history)) + ReleaseDates.copiedPageNote(finding.url(), FetchedPages.successfulFetchedPages(history)) + "\nSource: "
				+ finding.url());
		history.add(Message.assistant(result));
		if (handler != null) {
			handler.onText(result);
		}
		return new ModelResponse(result);
	}

	/**
	 * Two independent trusted sites agree on the latest stable version, when the
	 * product's own pages fetched in this turn do not state it (Android). The answer
	 * says plainly that it rests on independent reports, and names them.
	 */
	public ModelResponse independentReportsResponse(String question, List<Message> history, ModelStreamHandler handler) {
		VersionSubject subject = VersionProfiles.detect(question);
		java.util.Optional<com.java.ai.cli.version.IndependentReports.Finding> found = com.java.ai.cli.version.IndependentReports.agreement(subject, FetchedPages.successfulFetchedPages(history));
		if (found.isEmpty()) {
			return null;
		}
		com.java.ai.cli.version.IndependentReports.Finding finding = found.get();
		AgentLog.debug("Independent reports agree: " + finding.version() + " from " + finding.urls());
		StringBuilder result = new StringBuilder(StructuredVersionEvidence.displayName(subject, finding.version()))
				.append(" is the latest stable release according to independent reports (").append(com.java.ai.cli.version.IndependentReports.domains(finding))
				.append("); the official pages fetched did not state the current version themselves.");
		result.append(ReleaseDates.reportsReleaseDateNote(question, subject, finding.version(), FetchedPages.successfulFetchedPages(history)));
		for (String url : finding.urls()) {
			result.append("\nSource: ").append(url);
		}
		String text = privacyFilter.filter(result.toString());
		history.add(Message.assistant(text));
		if (handler != null) {
			handler.onText(text);
		}
		return new ModelResponse(text);
	}

	/**
	 * Last resort when no second report agreed: Wikipedia's infobox "Latest release" field, said
	 * plainly to be a single source. (D-29)
	 */
	public ModelResponse wikipediaInfoboxResponse(String question, List<Message> history, ModelStreamHandler handler) {
		VersionSubject subject = VersionProfiles.detect(question);
		com.java.ai.cli.version.IndependentReports.InfoboxRelease release = null;
		for (Map.Entry<String, String> page : FetchedPages.successfulFetchedPages(history)) {
			java.util.Optional<com.java.ai.cli.version.IndependentReports.InfoboxRelease> found = com.java.ai.cli.version.IndependentReports.wikipediaLatestRelease(subject, page.getKey(),
					page.getValue());
			if (found.isPresent()) {
				release = found.get();
				break;
			}
		}
		if (release == null) {
			return null;
		}
		String name = StructuredVersionEvidence.displayName(subject, release.version());
		AgentLog.debug("No second report found; answering from Wikipedia's infobox: " + name);
		String text = privacyFilter.filter(name + " is the latest stable release according to Wikipedia's infobox (\"Latest release: " + name
				+ (release.date().isBlank() ? "" : ", " + release.date()) + "\"). No second independent report confirming it was found, so this rests on a single source."
				+ ReleaseDates.cadenceNote(subject.profile(), release.date(), java.time.LocalDate.now()) + "\nSource: " + release.url());
		history.add(Message.assistant(text));
		if (handler != null) {
			handler.onText(text);
		}
		return new ModelResponse(text);
	}

	public ModelResponse deterministicFifaWorldCupWinnerResponse(String question, List<Message> history, ModelStreamHandler handler) {
		Matcher yearMatcher = QuestionClassifier.YEAR_TOKEN.matcher(Objects.requireNonNullElse(question, ""));
		if (!yearMatcher.find())
			return null;
		String year = yearMatcher.group(1);
		Map<String, String> winnerSources = new LinkedHashMap<>();
		Map<String, Set<String>> winnerDomains = new LinkedHashMap<>();
		Map<String, Boolean> winnerOnFifa = new LinkedHashMap<>();
		for (Message message : history) {
			if (message.role() != MessageRole.TOOL || message.content() == null || message.content().isBlank())
				continue;
			Matcher status = FetchedPages.HTTP_STATUS_PATTERN.matcher(message.content());
			Matcher url = FetchedPages.URL_PATTERN.matcher(message.content());
			if (!status.find() || !url.find())
				continue;
			try {
				if (Integer.parseInt(status.group(1)) < 200 || Integer.parseInt(status.group(1)) >= 300)
					continue;
			} catch (NumberFormatException ignored) {
				continue;
			}
			String sourceUrl = FetchedPages.cleanSourceUrl(url.group(1));
			if (!SourceRanking.isTrustedFifaResultSourceUrl(sourceUrl))
				continue;
			String winner = EventResults.extractFifaWorldCupWinner(year, sourceUrl, message.content());
			if (winner != null && !winner.isBlank()) {
				String key = winner.replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
				String domain = com.java.ai.cli.version.VersionProfiles.registrableDomain(sourceUrl);
				winnerSources.merge(key, sourceUrl, (first, next) -> first.equals(next) || first.contains(next) ? first : first + "\nSource: " + next);
				winnerDomains.computeIfAbsent(key, ignored -> new LinkedHashSet<>()).add(domain);
				winnerOnFifa.merge(key, "fifa.com".equals(domain), Boolean::logicalOr);
			}
		}
		if (winnerSources.size() != 1)
			return null;
		Map.Entry<String, String> entry = winnerSources.entrySet().iterator().next();
		/*
		 * FIFA's own page is enough. Otherwise at least two independent news sites must
		 * name the same winner (and no page may name another), so one wrong or
		 * premature report cannot decide the answer.
		 */
		if (!winnerOnFifa.getOrDefault(entry.getKey(), false) && winnerDomains.getOrDefault(entry.getKey(), Set.of()).size() < 2) {
			AgentLog.debug("FIFA result evidence: only " + winnerDomains.getOrDefault(entry.getKey(), Set.of()) + " names the winner; need fifa.com or two agreeing news sites");
			return null;
		}
		String display = java.util.Arrays.stream(entry.getKey().split(" ")).map(word -> word.isEmpty() ? word : Character.toUpperCase(word.charAt(0)) + word.substring(1))
				.collect(java.util.stream.Collectors.joining(" "));
		String answer = privacyFilter.filter(display + " won the " + year + " FIFA World Cup, according to the fetched evidence.\nSource: " + entry.getValue());
		history.add(Message.assistant(answer));
		if (handler != null)
			handler.onText(answer);
		return new ModelResponse(answer);
	}

	public ModelResponse unsupportedCurrentFactResponse(List<Message> history, ModelStreamHandler handler) {
		StringBuilder content = new StringBuilder("I couldn't verify the generated current-fact answer against relevant fetched evidence, so I won't present an unsupported claim as fact.");
		int included = 0;
		Set<String> seenUrls = new LinkedHashSet<>();
		for (int i = history.size() - 1; i >= 0 && included < 3; i--) {
			Message message = history.get(i);
			if (message.role() != MessageRole.TOOL || message.content() == null || message.content().isBlank()) {
				continue;
			}
			Matcher statusMatcher = FetchedPages.HTTP_STATUS_PATTERN.matcher(message.content());
			Matcher urlMatcher = FetchedPages.URL_PATTERN.matcher(message.content());
			if (!statusMatcher.find() || !urlMatcher.find()) {
				continue;
			}
			int status;
			try {
				status = Integer.parseInt(statusMatcher.group(1));
			} catch (NumberFormatException ignored) {
				continue;
			}
			if (status < 200 || status >= 300) {
				continue;
			}
			String url = FetchedPages.cleanSourceUrl(urlMatcher.group(1));
			if (!seenUrls.add(url)) {
				continue;
			}
			Matcher titleMatcher = Pattern.compile("(?im)^Title:\\s*(.+)$").matcher(message.content());
			String title = titleMatcher.find() ? titleMatcher.group(1).trim() : "Fetched source";
			content.append("\n- ").append(title).append(" (HTTP ").append(status).append("): ").append(url);
			included++;
		}
		if (included == 0) {
			content.append("\nNo successful source fetch could be verified.");
		} else {
			content.insert(content.indexOf("\n"), "\n\nSources inspected:");
		}
		String result = privacyFilter.filter(content.toString());
		history.add(Message.assistant(result));
		if (handler != null) {
			handler.onText(result);
		}
		return new ModelResponse(result);
	}

	public ModelResponse fetchedEvidenceFallbackResponse(List<Message> conversationHistory, ModelStreamHandler handler) {
		StringBuilder answer = new StringBuilder(
				"The source was fetched successfully, but I couldn't reliably synthesize an answer from its contents. I won't guess or present raw webpage text as an answer.");
		int included = 0;
		Set<String> seenUrls = new LinkedHashSet<>();
		for (int i = conversationHistory.size() - 1; i >= 0 && included < 3; i--) {
			Message message = conversationHistory.get(i);
			if (message.role() != MessageRole.TOOL || message.content() == null || message.content().isBlank()) {
				continue;
			}
			Matcher statusMatcher = FetchedPages.HTTP_STATUS_PATTERN.matcher(message.content());
			Matcher urlMatcher = FetchedPages.URL_PATTERN.matcher(message.content());
			if (!statusMatcher.find() || !urlMatcher.find()) {
				continue;
			}
			int status;
			try {
				status = Integer.parseInt(statusMatcher.group(1));
			} catch (NumberFormatException ignored) {
				continue;
			}
			if (status < 200 || status >= 300) {
				continue;
			}
			String url = FetchedPages.cleanSourceUrl(urlMatcher.group(1));
			if (!seenUrls.add(url)) {
				continue;
			}
			Matcher titleMatcher = Pattern.compile("(?im)^Title:\\s*(.+)$").matcher(message.content());
			String title = titleMatcher.find() ? titleMatcher.group(1).trim() : "Fetched source";
			answer.append("\n- ").append(title).append(" (HTTP ").append(status).append("): ").append(url);
			included++;
		}
		if (included == 0) {
			answer.append("\nNo successful source fetch could be verified.");
		} else {
			answer.insert(answer.indexOf("\n") < 0 ? answer.length() : answer.indexOf("\n"), "\n\nSources inspected:");
		}
		String content = privacyFilter.filter(answer.toString());
		conversationHistory.add(Message.assistant(content));
		if (handler != null) {
			handler.onText(content);
		}
		return new ModelResponse(content);
	}

	public String partialAnswer(List<Message> conversationHistory) {
		StringBuilder answer = new StringBuilder("I reached the research tool-call limit before completing the request. I won't treat raw webpage text as a verified answer.");
		Set<String> seenUrls = new LinkedHashSet<>();
		int included = 0;
		for (int i = conversationHistory.size() - 1; i >= 0 && included < 4; i--) {
			Message message = conversationHistory.get(i);
			if (message.role() != MessageRole.TOOL || message.content() == null || message.content().isBlank()) {
				continue;
			}
			Matcher urlMatcher = FetchedPages.URL_PATTERN.matcher(message.content());
			if (!urlMatcher.find()) {
				continue;
			}
			String url = FetchedPages.cleanSourceUrl(urlMatcher.group(1));
			if (!seenUrls.add(url)) {
				continue;
			}
			Matcher titleMatcher = Pattern.compile("(?im)^Title:\\s*(.+)$").matcher(message.content());
			if (!titleMatcher.find()) {
				titleMatcher = Pattern.compile("(?m)^\\s*\\d+\\.\\s*(.+)$").matcher(message.content());
			}
			String title = titleMatcher.find(0) ? titleMatcher.group(1).trim() : "Research result";
			Matcher statusMatcher = FetchedPages.HTTP_STATUS_PATTERN.matcher(message.content());
			String status = statusMatcher.find() ? " (HTTP " + statusMatcher.group(1) + ")" : "";
			answer.append("\n- ").append(title).append(status).append(": ").append(url);
			included++;
		}
		if (included == 0) {
			answer.append("\nNo usable source URLs were collected.");
		} else {
			answer.insert(answer.indexOf("\n"), "\n\nSources collected (not yet verified as supporting the answer):");
		}
		return privacyFilter.filter(answer.toString());
	}

	public ModelResponse genericCurrentVersionResponse(String question, List<Message> history, ModelStreamHandler handler) {
		for (int i = history.size() - 1; i >= 0; i--) {
			Message message = history.get(i);
			if (message.role() != MessageRole.TOOL || message.content() == null || message.content().isBlank()) {
				continue;
			}
			String source = message.content();
			Matcher statusMatcher = FetchedPages.HTTP_STATUS_PATTERN.matcher(source);
			Matcher urlMatcher = FetchedPages.URL_PATTERN.matcher(source);
			if (!statusMatcher.find() || !urlMatcher.find()) {
				continue;
			}
			int status;
			try {
				status = Integer.parseInt(statusMatcher.group(1));
			} catch (NumberFormatException ignored) {
				continue;
			}
			// A failed fetch is never version evidence.
			if (status < 200 || status >= 300) {
				continue;
			}
			String url = FetchedPages.cleanSourceUrl(urlMatcher.group(1));
			if (SourceRanking.isVersionScopedFor(question, url)) {
				continue;
			}
			/*
			 * A page on the product's own site that its profile rejects as version evidence (a manual, API docs, an archive)
			 * describes the version it was built from: the Emacs FAQ in the development manual calls the development build
			 * "31.1.50" the current version. (D-69)
			 */
			VersionSubject pageSubject = VersionProfiles.detect(question);
			if (pageSubject.isKnown() && pageSubject.profile().isRejected(url)) {
				continue;
			}
			String version = GenericVersionEvidenceExtractor.extract(question, source);
			if (version == null) {
				continue;
			}
			/*
			 * This is deliberately not worded as an official-source claim. The generic
			 * extractor establishes that the fetched text contains an explicit release
			 * declaration; source authority is a separate validation step.
			 */
			VersionSubject subject = VersionProfiles.detect(question);
			String product = subject.isKnown() ? subject.profile().displayName() : subject.productName();
			String named = product.isBlank() ? "version " + version : product + " " + version;
			String result = "The fetched source identifies " + named + " as the requested current release." + "\nSource: " + url;
			result = privacyFilter.filter(result);
			history.add(Message.assistant(result));
			if (handler != null) {
				handler.onText(result);
			}
			return new ModelResponse(result);
		}
		return null;
	}
}
