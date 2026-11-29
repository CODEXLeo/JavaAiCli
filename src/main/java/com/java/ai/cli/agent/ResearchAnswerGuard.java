package com.java.ai.cli.agent;

import com.java.ai.cli.agent.question.QuestionClassifier;

import com.java.ai.cli.version.GenericVersionEvidenceExtractor;

import com.java.ai.cli.source.TrustedSources;


import com.java.ai.cli.agent.answer.SourceCitations;
import com.java.ai.cli.agent.evidence.FetchedPages;
import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.MessageRole;
import com.java.ai.cli.version.LtsEvidence;
import com.java.ai.cli.version.StructuredVersionEvidence;
import com.java.ai.cli.version.VersionProfile;
import com.java.ai.cli.version.VersionProfiles;
import com.java.ai.cli.version.VersionSubject;

/**
 * Deterministic evidence guard for researched birth-date and current-version
 * questions.
 *
 * A model-generated answer is not evidence. Claims must be supported by
 * successfully fetched page content from this turn.
 */
public final class ResearchAnswerGuard {

	private static final Pattern CURRENT_VERSION_QUESTION = Pattern.compile(
			"(?is)(?=.*\\b(?:latest|current|newest|most\\s+recent|" + "as\\s+of\\s+(?:today|now)|stable)\\b)" + "(?=.*\\b(?:version|release|edition|build|revision|" + "operating\\s+system|os)\\b).*");
	private static final Pattern HTTP_SUCCESS = Pattern.compile("(?im)^HTTP status:\\s*2\\d\\d\\s*$");
	private static final Pattern TITLE = Pattern.compile("(?im)^Title:\\s*.+$");
	private static final Pattern URL = Pattern.compile("(?im)^(?:Final URL|Requested URL|URL):\\s*(https?://\\S+)\\s*$");
	private static final Pattern DATE = Pattern.compile("(?i)\\b(?:" + "\\d{4}-\\d{1,2}-\\d{1,2}" + "|\\d{1,2}(?:st|nd|rd|th)?\\s+" + "(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|"
			+ "Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:tember)?|" + "Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\\s+\\d{4}" + "|(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|"
			+ "Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:tember)?|" + "Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\\s+" + "\\d{1,2}(?:st|nd|rd|th)?[,]?\\s+\\d{4}" + ")\\b");
	private static final Pattern DIRECT_BIRTH_CLAIM = Pattern
			.compile("(?is)(?:" + "\\b(?:was|were|is)\\s+born\\s+(?:on\\s+)?" + "|\\bborn\\s+(?:on\\s+)?" + "|^\\s*(?:born|birth(?:\\s+date)?|date\\s+of\\s+birth)\\s*[:\\-]\\s*"
					+ "|\\bdate\\s+of\\s+birth\\s*(?:is|was|:|-)\\s*" + "|\\bbirth\\s+date\\s*(?:is|was|:|-)\\s*" + "|\\bbirthday\\s*(?:is|was|:|-)\\s*" + ")");
	private static final List<DateTimeFormatter> DATE_FORMATS = List.of(new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMMM uuuu").toFormatter(Locale.ENGLISH),
			new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("MMMM d uuuu").toFormatter(Locale.ENGLISH),
			new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMM uuuu").toFormatter(Locale.ENGLISH),
			new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("MMM d uuuu").toFormatter(Locale.ENGLISH));
	private static final Set<String> NON_SUBJECT_WORDS = Set.of("birthday", "birth", "date", "born", "when", "was", "were", "is", "the", "of", "for", "who", "what", "search", "web", "online", "internet",
			"exact", "correct", "answer", "please", "verify", "confirm", "multiple", "sources", "and", "then", "latest", "current", "newest", "version", "release", "stable");
	private static final Pattern UNCERTAINTY_ANSWER = Pattern.compile("(?is)\\b(?:couldn't|could not|cannot|can't)\\s+" + "(?:verify|confirm|determine|establish)\\b" + "|\\binconclusive\\b"
			+ "|\\bnot enough evidence\\b" + "|\\bverification could not be completed\\b" + "|\\bno verified result\\b");

	private ResearchAnswerGuard() {
	}

	public static boolean isBirthDateQuestion(String question) {
		return QuestionClassifier.isBirthDateQuestion(question);
	}

	public static boolean isCurrentVersionQuestion(String question) {
		return question != null && CURRENT_VERSION_QUESTION.matcher(question).matches();
	}

	public static boolean hasSupportedBirthDate(String question, List<Message> turnHistory) {
		Objects.requireNonNull(turnHistory, "turnHistory must not be null");
		return isBirthDateQuestion(question) && !findSupportedBirthDates(question, turnHistory).isEmpty();
	}

	public static String guard(String question, String answer, List<Message> turnHistory) {
		Objects.requireNonNull(turnHistory, "turnHistory must not be null");
		String originalAnswer = Objects.requireNonNullElse(answer, "").trim();
		if (isBirthDateQuestion(question)) {
			return guardBirthDate(question, originalAnswer, turnHistory);
		}
		if (isCurrentVersionQuestion(question)) {
			return guardCurrentVersion(question, originalAnswer, turnHistory);
		}
		return originalAnswer;
	}

	private static String guardBirthDate(String question, String answer, List<Message> history) {
		Map<String, String> dateSources = new LinkedHashMap<>();
		Map<String, String> dates = findSupportedBirthDates(question, history, dateSources);
		String sources = sourceSection(answer);

		if (dates.size() == 1) {
			String date = dates.values().iterator().next();
			return "The fetched source explicitly supports the birth date " + "as **" + date + "**." + sources;
		}

		if (dates.size() > 1) {
			/*
			 * Name each conflicting date and its page: a follow-up question gets no tools, so the model must not have to recall them. (D-16)
			 */
			StringBuilder claims = new StringBuilder();
			for (Map.Entry<String, String> date : dates.entrySet()) {
				claims.append("\n- ").append(date.getValue()).append(" (").append(dateSources.getOrDefault(date.getKey(), "fetched page")).append(')');
			}
			return "I found conflicting explicit birth-date claims in the " + "fetched evidence, so I cannot safely confirm one exact " + "date:" + claims + sources;
		}

		/*
		 * A missing fetch is not evidence that a model-generated date is correct. Only
		 * an explicit user instruction not to browse permits an unverified
		 * knowledge-only birthday answer; otherwise fail closed when no reputable
		 * source was fetched or when fetched content does not support the requested
		 * date.
		 */
		if (!hasSuccessfulFetchedPage(history)) {
			if (explicitlyForbidsResearch(question)) {
				return answer;
			}
			return "I couldn't verify the requested birth date because no reputable source " + "was successfully fetched. I won't present an exact date from memory as verified." + sources;
		}
		return "I couldn't verify the requested birth date from the fetched evidence. " + "The available pages did not explicitly establish the person's birth date, "
				+ "so I won't repeat an unsupported date." + sources;
	}

	private static boolean explicitlyForbidsResearch(String question) {
		String normalized = Objects.requireNonNullElse(question, "").toLowerCase(Locale.ROOT);
		return Pattern.compile(
				"(?is)(?:\\b(?:do not|don't|dont|never)\\s+(?:search|browse|use|access|consult)\\b.{0,60}\\b(?:web|internet|online)\\b|\\bwithout\\s+(?:using\\s+)?(?:the\\s+)?(?:web|internet|online)\\b|\\banswer\\s+(?:only\\s+)?from\\s+(?:memory|existing knowledge|training)\\b)")
				.matcher(normalized).find();
	}

	private static Map<String, String> findSupportedBirthDates(String question, List<Message> history) {
		return findSupportedBirthDates(question, history, new LinkedHashMap<>());
	}

	/**
	 * "Subhas Chandra Bose (born January 23, 1897, Cuttack ... —died August 18,
	 * 1945?, ...)" (Britannica, 2026-11-25): the sentence says "born", so both dates
	 * used to count and the answer was "conflicting birth-date claims". A date
	 * counts only when a birth marker comes shortly before it, with no death marker
	 * or other date in between.
	 */
	static boolean followsBirthMarker(String content, int dateStart) {
		int from = Math.max(0, dateStart - 80);
		String before = content.substring(from, dateStart);
		Matcher marker = BIRTH_MARKER.matcher(before);
		int lastEnd = -1;
		while (marker.find()) {
			lastEnd = marker.end();
		}
		if (lastEnd < 0) {
			return false;
		}
		String between = before.substring(lastEnd);
		return between.length() <= 50 && !DEATH_MARKER.matcher(between).find() && !DATE.matcher(between).find();
	}

	private static final Pattern BIRTH_MARKER = Pattern.compile("(?i)\\b(?:born|birth\\s*date|date\\s+of\\s+birth|birthday)\\b");
	private static final Pattern DEATH_MARKER = Pattern.compile("(?i)\\b(?:died|death|d\\.)|[—–]");

	private static Map<String, String> findSupportedBirthDates(String question, List<Message> history, Map<String, String> dateSources) {
		Map<String, String> dates = new LinkedHashMap<>();

		for (Message message : history) {
			if (message.role() != MessageRole.TOOL) {
				continue;
			}

			String content = Objects.requireNonNullElse(message.content(), "");
			if (!isSuccessfulFetchedPage(content)) {
				continue;
			}

			String fetchedUrl = extractUrl(content);
			String title = extractTitle(content);

			if (isSocialMediaUrl(fetchedUrl) || !isTrustedBirthDateSource(fetchedUrl)) {
				continue;
			}

			Matcher dateMatcher = DATE.matcher(content);

			while (dateMatcher.find()) {
				String candidate = dateMatcher.group();
				String claimSentence = sentenceContext(content, dateMatcher.start(), dateMatcher.end());

				if (!isDirectBirthDateClaim(claimSentence) || !followsBirthMarker(content, dateMatcher.start())) {
					continue;
				}

				String normalizedSentence = normalizeForMatching(claimSentence);
				String normalizedTitle = normalizeForMatching(title);

				if (!subjectMatches(question, normalizedSentence, normalizedTitle, claimSentence)) {
					continue;
				}

				LocalDate parsed = parseDate(candidate);
				if (parsed == null) {
					continue;
				}
				dates.putIfAbsent(parsed.toString(), parsed.format(DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.ENGLISH)));
				dateSources.putIfAbsent(parsed.toString(), fetchedUrl);
			}
		}

		return dates;
	}

	private static boolean isDirectBirthDateClaim(String sentence) {
		return DIRECT_BIRTH_CLAIM.matcher(Objects.requireNonNullElse(sentence, "")).find();
	}

	/**
	 * A fetched page is usable evidence when it returned HTTP 2xx and names its
	 * URL. A Title line is not required: web_fetch omits it when the HTML has no
	 * &lt;title&gt;, which is the case for spring.io/projects/spring-boot. Requiring
	 * it made this guard ignore a page that AgentLoop had just used to build a
	 * correct "Spring Boot 4.2.0" answer, and then reject that answer.
	 */
	private static boolean isSuccessfulFetchedPage(String content) {
		return HTTP_SUCCESS.matcher(content).find() && URL.matcher(content).find();
	}

	private static boolean hasSuccessfulFetchedPage(List<Message> history) {
		for (Message message : history) {
			if (message.role() == MessageRole.TOOL && isSuccessfulFetchedPage(Objects.requireNonNullElse(message.content(), ""))) {
				return true;
			}
		}
		return false;
	}

	private static String sentenceContext(String content, int dateStart, int dateEnd) {
		int start = -1;
		for (int i = Math.min(dateStart, content.length()) - 1; i >= 0; i--) {
			if (isSentenceEnd(content, i)) {
				start = i;
				break;
			}
		}
		int paragraphStart = content.lastIndexOf("\n\n", dateStart);
		start = Math.max(start, paragraphStart < 0 ? -1 : paragraphStart + 1);

		int end = content.length();
		for (int i = Math.max(0, dateEnd); i < content.length(); i++) {
			if (isSentenceEnd(content, i)) {
				end = i;
				break;
			}
		}

		int paragraphEnd = content.indexOf("\n\n", dateEnd);
		if (paragraphEnd >= 0 && paragraphEnd < end) {
			end = paragraphEnd;
		}

		return content.substring(Math.max(0, start + 1), end).trim();
	}

	/*
	 * A period after an initial or an honorific does not end the sentence: "Born on 15th October 1931 at Rameswaram in
	 * Tamil Nadu, Dr. Avul Pakir Jainulabdeen Abdul Kalam, ..." and "A. P. J. Abdul Kalam was born on ..." keep the name
	 * and the date in one sentence. (D-75)
	 */
	private static final Pattern ABBREVIATION_BEFORE = Pattern.compile("(?i)(?:^|[^\\p{L}])(?:\\p{L}|dr|mr|mrs|ms|prof|st|sr|jr|lt|gen|col|capt|maj|rev|hon|shri|smt|sri|mt|no|vs|ft)$");

	private static boolean isSentenceEnd(String content, int index) {
		char c = content.charAt(index);
		if (c == '!' || c == '?') {
			return true;
		}
		if (c != '.') {
			return false;
		}
		return !ABBREVIATION_BEFORE.matcher(content.substring(Math.max(0, index - 6), index)).find();
	}

	private static boolean subjectMatches(String question, String dateContext, String titleContext, String claimSentence) {
		String normalizedQuestion = normalizeForMatching(question);
		boolean labelledBirthField = Pattern.compile("(?is)^\\s*(?:born|birth(?:\\s+date)?|date\\s+of\\s+birth)\\s*[:\\-]").matcher(claimSentence).find();
		if (normalizedQuestion.contains("netaji")) {
			boolean fullNameInClaim = dateContext.contains("subhas") && dateContext.contains("chandra") && dateContext.contains("bose");
			boolean fullNameInTitle = titleContext.contains("subhas") && titleContext.contains("chandra") && titleContext.contains("bose");
			return fullNameInClaim || (labelledBirthField && fullNameInTitle);
		}

		List<String> subjectTerms = new ArrayList<>();
		Matcher matcher = Pattern.compile("[\\p{L}\\p{N}]+").matcher(normalizedQuestion);

		while (matcher.find()) {
			String word = matcher.group();
			if (word.length() > 1 && !NON_SUBJECT_WORDS.contains(word)) {
				subjectTerms.add(word);
			}
		}

		if (subjectTerms.isEmpty()) {
			return false;
		}

		// "APJ" names A. P. J. Abdul Kalam and Avul Pakir Jainulabdeen Abdul Kalam (D-75).
		boolean allInClaim = subjectTerms.stream().allMatch(term -> com.java.ai.cli.source.NameMatching.containsName(dateContext, term));
		boolean allInTitle = subjectTerms.stream().allMatch(term -> com.java.ai.cli.source.NameMatching.containsName(titleContext, term));

		return allInClaim || (labelledBirthField && allInTitle);
	}

	private static boolean hasWholeToken(String text, String token) {
		return Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(token) + "(?![\\p{L}\\p{N}])").matcher(text).find();
	}

	private static String extractTitle(String content) {
		Matcher matcher = TITLE.matcher(Objects.requireNonNullElse(content, ""));
		return matcher.find() ? matcher.group().replaceFirst("(?i)^Title:\\s*", "").trim() : "";
	}

	/**
	 * Returns whether a fetched URL is on a recognized biographical/reference
	 * source domain suitable for validating a birth-date claim. This is a domain
	 * allow-list check; callers must still verify that the page actually states the
	 * requested person's birth date.
	 */
	public static boolean isTrustedBirthDateSourceUrl(String value) {
		return isTrustedBirthDateSource(value);
	}

	private static boolean isTrustedBirthDateSource(String value) {
		try {
			URI uri = URI.create(Objects.requireNonNullElse(value, ""));

			/*
			 * Trust is a property of the host, as on every other path: search engines return presidentofindia.nic.in and
			 * presidentofindia.gov.in as http:// URLs, and requiring https blocked the Government of India's own pages for
			 * "APJ Abdul Kalam birthday". (D-71)
			 */
			String scheme = uri.getScheme();
			if (!("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme)) || uri.getHost() == null) {
				return false;
			}

			String host = uri.getHost().toLowerCase(Locale.ROOT);
			return TrustedSources.hostMatches(TrustedSources.BIOGRAPHY, host);

		} catch (RuntimeException exception) {
			return false;
		}
	}

	private static LocalDate parseDate(String candidate) {
		String cleaned = candidate.replaceAll("(?i)(\\d)(st|nd|rd|th)\\b", "$1").replace(",", " ").replaceAll("\\s+", " ").trim();
		try {
			if (cleaned.matches("\\d{4}-\\d{1,2}-\\d{1,2}")) {
				return LocalDate.parse(cleaned);
			}
		} catch (DateTimeParseException ignored) {
			// Continue with human-readable date formats.
		}

		for (DateTimeFormatter formatter : DATE_FORMATS) {
			try {
				return LocalDate.parse(cleaned, formatter);
			} catch (DateTimeParseException ignored) {
				// Try the other supported date formats.
			}
		}

		return null;
	}

	/**
	 * Verifies a current-version answer against this turn's fetched pages.
	 *
	 * <p>
	 * Which product the question is about is decided once, by
	 * {@link VersionProfiles#detect(String)}, from the subject phrase of the
	 * question. A registered product (see {@code version-profiles.json}) must be
	 * proved by one of its own version sources; any other product goes through
	 * {@link #guardGenericCurrentVersion}.
	 */
	private static String guardCurrentVersion(String question, String answer, List<Message> history) {
		String sources = sourceSection(answer);

		if (UNCERTAINTY_ANSWER.matcher(answer).find()) {
			return answer;
		}

		VersionSubject subject = VersionProfiles.detect(question);
		/*
		 * Read the claim from the answer only. The application's source list (search
		 * result titles such as "How to get the Windows 11 2026 Update") is not part of
		 * what the model claimed; reading it made an off-topic paragraph look like a
		 * verified "Windows 11 2026" answer.
		 */
		String body = SourceCitations.stripApplicationFooter(answer);
		if (LtsEvidence.isLtsQuestion(question)) {
			return guardLtsVersion(question, answer, body, subject, history, sources);
		}
		if (!subject.isKnown()) {
			String verdict = guardGenericCurrentVersion(question, body, history, subject, sources);
			// On success the check returns the body it was given; keep the source list.
			return verdict.equals(body) ? answer : verdict;
		}

		VersionProfile profile = subject.profile();
		String claimedVersion = profile.claimedVersion(body);
		if (claimedVersion == null) {
			return versionFailure(sources);
		}
		boolean officialRequested = OFFICIAL_REQUEST.matcher(question).find();
		if (!hasVerifiedCurrentVersionEvidence(subject, profile, claimedVersion, history)
				&& (officialRequested || !(agreesWithIndependentReports(subject, claimedVersion, history) || statedAsWikipediaOnly(subject, claimedVersion, body, history)))) {
			return versionFailure(sources);
		}
		return answer;
	}

	private static final Pattern WIKIPEDIA_SINGLE_SOURCE = Pattern.compile("(?is)according to Wikipedia's infobox.*\\bsingle source\\b");

	/**
	 * The last-resort answer (AgentLoop.wikipediaInfoboxResponse): accepted only when
	 * the answer itself says it rests on Wikipedia's infobox alone, and a fetched
	 * Wikipedia page's "Latest release" field states that same version. A model answer
	 * that merely claims the number is still refused.
	 */
	private static boolean statedAsWikipediaOnly(VersionSubject subject, String claimedVersion, String body, List<Message> history) {
		if (!WIKIPEDIA_SINGLE_SOURCE.matcher(body).find()) {
			return false;
		}
		for (Message message : history) {
			if (message.role() != MessageRole.TOOL || message.content() == null || !isSuccessfulFetchedPage(message.content())) {
				continue;
			}
			Matcher url = URL.matcher(message.content());
			if (url.find() && com.java.ai.cli.version.IndependentReports.wikipediaLatestRelease(subject, url.group(1).trim(), message.content())
					.filter(release -> StructuredVersionEvidence.sameVersion(subject, claimedVersion, release.version())).isPresent()) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Fallback when the product's own pages do not state the version (Android): two
	 * independent trusted sites name the same version, and no trusted site names a
	 * higher stable one. See {@link IndependentReports}.
	 */
	/** "official Android version": the user wants the product's own word, not reports. */
	private static final Pattern OFFICIAL_REQUEST = Pattern.compile("(?i)\\bofficial(?:ly)?\\b");

	private static boolean agreesWithIndependentReports(VersionSubject subject, String claimedVersion, List<Message> history) {
		List<Map.Entry<String, String>> pages = new ArrayList<>();
		for (Message message : history) {
			if (message.role() != MessageRole.TOOL || message.content() == null || !isSuccessfulFetchedPage(message.content())) {
				continue;
			}
			Matcher url = URL.matcher(message.content());
			if (url.find()) {
				pages.add(Map.entry(FetchedPages.cleanSourceUrl(url.group(1).trim()), message.content()));
			}
		}
		return com.java.ai.cli.version.IndependentReports.agreement(subject, pages)
				.map(finding -> StructuredVersionEvidence.sameVersion(subject, claimedVersion, finding.version())).orElse(false);
	}

	/**
	 * "latest java LTS version": the claimed version must equal the version a
	 * trusted fetched page explicitly calls its latest LTS / long-term support
	 * release. Matching the newest release overall is not enough; that is how
	 * "the latest LTS is JDK 27" passed while Oracle's page says JDK 25.
	 */
	private static String guardLtsVersion(String question, String answer, String body, VersionSubject subject, List<Message> history, String sources) {
		String claimed = subject.isKnown() ? subject.profile().claimedVersion(body) : GenericVersionEvidenceExtractor.extract(question, body);
		List<Map.Entry<String, String>> pages = new ArrayList<>();
		for (Message message : history) {
			if (message.role() != MessageRole.TOOL || message.content() == null || !isSuccessfulFetchedPage(message.content())) {
				continue;
			}
			Matcher url = URL.matcher(message.content());
			if (url.find()) {
				pages.add(Map.entry(FetchedPages.cleanSourceUrl(url.group(1).trim()), message.content()));
			}
		}
		Optional<LtsEvidence.Finding> evidence = LtsEvidence.best(subject, pages);
		if (claimed != null && evidence.isPresent() && StructuredVersionEvidence.sameVersion(subject, claimed, evidence.get().version())) {
			return answer;
		}
		return "I couldn't verify the requested latest LTS (long-term support) version from the fetched evidence. "
				+ "None of the fetched official pages both stated which release is the latest LTS release and matched the answered version, "
				+ "so I won't present the newest release or a remembered version as the LTS." + sources;
	}

	/**
	 * Products without a profile. The claimed version must be stated as the
	 * current/latest release on a fetched page that is not version-scoped, and
	 * that evidence must come either from a source that plausibly belongs to the
	 * product (its own domain, GitHub repository or package-registry page) or
	 * from at least two independent sites that agree.
	 *
	 * <p>
	 * Before, any single fetched page with a matching sentence was enough, so a
	 * stale third-party blog post could "prove" a version.
	 */
	private static String guardGenericCurrentVersion(String question, String answer, List<Message> history, VersionSubject subject, String sources) {
		String claimedVersion = GenericVersionEvidenceExtractor.extract(question, answer);
		if (claimedVersion == null) {
			/*
			 * "gcc 16.2 is the latest current release" names the version right after the
			 * product. Reading it here is safe: it must still match the page evidence.
			 */
			claimedVersion = versionAfterProductName(subject, answer);
		}
		if (claimedVersion == null) {
			return versionFailure(sources);
		}
		Set<String> agreeingDomains = new java.util.LinkedHashSet<>();
		boolean officialAgreement = false;
		for (Message message : history) {
			if (message.role() != MessageRole.TOOL) {
				continue;
			}
			String content = Objects.requireNonNullElse(message.content(), "");
			if (!isSuccessfulFetchedPage(content)) {
				continue;
			}
			String url = extractUrl(content);
			if (VersionProfiles.isVersionScopedUrl(url)) {
				continue;
			}
			String sourceVersion = GenericVersionEvidenceExtractor.extract(question, content);
			if (sourceVersion == null || !normalizeVersionToken(sourceVersion).equals(normalizeVersionToken(claimedVersion))) {
				continue;
			}
			agreeingDomains.add(VersionProfiles.registrableDomain(url));
			officialAgreement |= VersionProfiles.isPlausiblyOfficial(url, subject);
		}
		officialAgreement |= matchesStructuredEvidence(subject, claimedVersion, history);
		return officialAgreement || agreeingDomains.size() >= 2 ? answer : versionFailure(sources);
	}

	private static String versionAfterProductName(VersionSubject subject, String answer) {
		if (subject.productTokens().isEmpty()) {
			return null;
		}
		String product = subject.productTokens().stream().map(Pattern::quote).collect(java.util.stream.Collectors.joining("\\s*"));
		Matcher matcher = Pattern.compile("(?i)\\b" + product + "\\s+v?(\\d+(?:\\.\\d+){0,3})\\b(?![.\\d])").matcher(Objects.requireNonNullElse(answer, ""));
		return matcher.find() ? matcher.group(1) : null;
	}

	private static String normalizeVersionToken(String version) {
		return Objects.requireNonNullElse(version, "").trim().replaceFirst("(?i)^v(?=\\d)", "");
	}

	private static boolean hasVerifiedCurrentVersionEvidence(VersionSubject subject, VersionProfile profile, String claimedVersion, List<Message> history) {
		for (Message message : history) {
			if (message.role() != MessageRole.TOOL) {
				continue;
			}
			String content = Objects.requireNonNullElse(message.content(), "");
			if (!isSuccessfulFetchedPage(content)) {
				continue;
			}
			if (profile.isVersionSource(extractUrl(content)) && containsExplicitCurrentStableClaim(profile, claimedVersion, content)) {
				return true;
			}
		}
		return matchesStructuredEvidence(subject, claimedVersion, history);
	}

	/**
	 * True when the claimed version is the highest version that the product's own
	 * pages identify through their structure (current-versions list, project-page
	 * heading, release-news list, ISO status). Comparing with the highest version
	 * across all pages means an answer naming an older listed version (for
	 * example the LTS) is still rejected.
	 */
	private static boolean matchesStructuredEvidence(VersionSubject subject, String claimedVersion, List<Message> history) {
		List<Map.Entry<String, String>> pages = new java.util.ArrayList<>();
		for (Message message : history) {
			String content = Objects.requireNonNullElse(message.content(), "");
			if (message.role() == MessageRole.TOOL && isSuccessfulFetchedPage(content)) {
				pages.add(Map.entry(extractUrl(content), content));
			}
		}
		return StructuredVersionEvidence.best(subject, pages).map(found -> StructuredVersionEvidence.sameVersion(subject, found.version(), claimedVersion)).orElse(false);
	}

	private static final Pattern CURRENT_CLAIM = Pattern.compile("(?i)\\b(?:latest|current|newest|most recent|stable|supported|generally available|general availability|production release)\\b");
	/*
	 * Phrases that mark a stable (non-preview) release. The product-flavoured ones
	 * ("current feature release" on JDK pages, "download the latest version" on
	 * python.org, "latest published ... standard" for language standards) are
	 * harmless for every product, so they are not keyed by product.
	 */
	private static final Pattern STABLE_CLAIM = Pattern.compile("(?i)\\b(?:stable|general availability|generally available|GA|production release|latest release|current release"
			+ "|current feature release|download the latest version|latest python(?:\\s+\\d+)?\\s+release|latest\\s+(?:published\\s+)?(?:[\\w-]+\\s+){0,3}(?:standard|revision))\\b");

	private static boolean containsExplicitCurrentStableClaim(VersionProfile profile, String version, String content) {
		String text = Objects.requireNonNullElse(content, "");
		String sourceUrl = extractUrl(text);

		if (profile.isVersionSource(sourceUrl)) {
			/*
			 * An official sentence naming the current release (Maven Central's <release>,
			 * Spring's "CURRENT GA", OpenJDK's "current feature release"): the claim holds
			 * when that sentence names this version.
			 */
			for (VersionProfile.Statement statement : profile.statements()) {
				Matcher stated = statement.pattern().matcher(text);
				while (stated.find()) {
					if (stated.group(1).equals(version)) {
						return true;
					}
				}
			}
		}
		if (profile.isVersionScoped(sourceUrl)) {
			/* A page about one release line cannot prove the newest release overall. */
			return false;
		}
		String product = Objects.requireNonNullElse(profile.evidenceProduct(), Pattern.quote(profile.displayName()));
		String quoted = Pattern.quote(version);
		Pattern productPattern = Pattern.compile("(?i)\\b(?:" + product + ")\\b[^\\r\\n.!?]{0,40}?(?<![\\p{L}\\p{N}.])v?" + quoted + "(?![\\p{L}\\p{N}]|\\.\\d)" + "|(?<![\\p{L}\\p{N}.])" + quoted
				+ "(?![\\p{L}\\p{N}]|\\.\\d)[^\\r\\n]{0,80}\\b(?:" + product + ")\\b");

		Matcher mention = productPattern.matcher(text);
		while (mention.find()) {
			int from = Math.max(0, mention.start() - 140);
			int to = Math.min(text.length(), mention.end() + 140);
			String window = text.substring(from, to);
			String mentionContext = text.substring(Math.max(0, mention.start() - 18), Math.min(text.length(), mention.end() + 18)).toLowerCase(Locale.ROOT);
			if (isPreviewOrEarlyAccessClause(mentionContext)) {
				continue;
			}
			/* "the latest stable release of the Kotlin 2.2.x runtime" on a Gradle page is Kotlin's version. (D-74) */
			Matcher at = Pattern.compile("(?<![\\p{L}\\p{N}.])v?" + quoted + "(?![\\p{L}\\p{N}]|\\.\\d)").matcher(text);
			if (at.find(mention.start()) && at.start() < mention.end()
					&& com.java.ai.cli.version.VersionOwner.belongsToAnotherName(text, at.start(), new com.java.ai.cli.version.VersionSubject(profile, profile.displayName()))) {
				continue;
			}
			if (CURRENT_CLAIM.matcher(window).find() && STABLE_CLAIM.matcher(window).find()) {
				return true;
			}
		}
		return false;
	}

	private static boolean isPreviewOrEarlyAccessClause(String clause) {
		return Pattern.compile("(?i)\\b(?:early access|\\bEA\\b|preview|pre-release|prerelease|alpha|beta|" + "release candidate|\\bRC\\b|nightly|snapshot|dev build|developer preview)\\b")
				.matcher(clause).find();
	}

	private static String versionFailure(String sources) {
		return "I couldn't verify the requested latest/current version from " + "the fetched evidence. The available pages did not establish "
				+ "a current stable or generally available release that supports " + "a specific version claim. I won't infer the answer from a "
				+ "download page, preview build, support date, or model memory." + sources;
	}

	private static String extractUrl(String content) {
		Matcher matcher = URL.matcher(Objects.requireNonNullElse(content, ""));
		return matcher.find() ? matcher.group(1).trim() : "";
	}


	private static boolean isSocialMediaUrl(String value) {
		try {
			URI uri = URI.create(value);
			String host = Objects.requireNonNullElse(uri.getHost(), "").toLowerCase(Locale.ROOT);
			return host.equals("instagram.com") || host.endsWith(".instagram.com") || host.equals("facebook.com") || host.endsWith(".facebook.com") || host.equals("linkedin.com")
					|| host.endsWith(".linkedin.com") || host.equals("tiktok.com") || host.endsWith(".tiktok.com") || host.equals("x.com") || host.endsWith(".x.com") || host.equals("twitter.com")
					|| host.endsWith(".twitter.com") || host.equals("youtube.com") || host.endsWith(".youtube.com") || host.equals("youtu.be");
		} catch (RuntimeException exception) {
			return true;
		}
	}

	private static String normalizeForMatching(String value) {
		return Objects.requireNonNullElse(value, "").toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").replaceAll("\\s+", " ").trim();
	}

	private static String sourceSection(String answer) {
		String marker = SourceCitations.APP_SOURCES_HEADER;
		int index = Objects.requireNonNullElse(answer, "").indexOf(marker);
		return index < 0 ? "" : "\n\n" + answer.substring(index).trim();
	}
}