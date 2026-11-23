package com.java.ai.cli.agent;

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
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.MessageRole;

/**
 * Deterministic evidence guard for researched birth-date and current-version
 * questions.
 *
 * A model-generated answer is not evidence. Claims must be supported by
 * successfully fetched page content from this turn.
 */
public final class ResearchAnswerGuard {

	private static final Pattern BIRTH_QUESTION = Pattern.compile("(?is)\\b(?:birthday|birth\\s+date|date\\s+of\\s+birth|" + "when\\s+(?:was|were|is)\\b.{0,100}\\b(?:born|birthday|birth))\\b");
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
		return question != null && BIRTH_QUESTION.matcher(question).find();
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
		Map<String, String> dates = findSupportedBirthDates(question, history);
		String sources = sourceSection(answer);

		if (dates.size() == 1) {
			String date = dates.values().iterator().next();
			return "The fetched source explicitly supports the birth date " + "as **" + date + "**." + sources;
		}

		if (dates.size() > 1) {
			return "I found conflicting explicit birth-date claims in the " + "fetched evidence, so I cannot safely confirm one exact " + "date." + sources;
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

				if (!isDirectBirthDateClaim(claimSentence)) {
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
			}
		}

		return dates;
	}

	private static boolean isDirectBirthDateClaim(String sentence) {
		return DIRECT_BIRTH_CLAIM.matcher(Objects.requireNonNullElse(sentence, "")).find();
	}

	private static boolean isSuccessfulFetchedPage(String content) {
		return HTTP_SUCCESS.matcher(content).find() && TITLE.matcher(content).find() && URL.matcher(content).find();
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
		int start = Math.max(content.lastIndexOf('.', dateStart), Math.max(content.lastIndexOf('!', dateStart), content.lastIndexOf('?', dateStart)));
		int paragraphStart = content.lastIndexOf("\n\n", dateStart);
		start = Math.max(start, paragraphStart < 0 ? -1 : paragraphStart + 1);

		int end = content.length();

		for (char delimiter : new char[] { '.', '!', '?' }) {
			int candidate = content.indexOf(delimiter, dateEnd);
			if (candidate >= 0 && candidate < end) {
				end = candidate;
			}
		}

		int paragraphEnd = content.indexOf("\n\n", dateEnd);
		if (paragraphEnd >= 0 && paragraphEnd < end) {
			end = paragraphEnd;
		}

		return content.substring(Math.max(0, start + 1), end).trim();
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

		boolean allInClaim = subjectTerms.stream().allMatch(term -> hasWholeToken(dateContext, term));
		boolean allInTitle = subjectTerms.stream().allMatch(term -> hasWholeToken(titleContext, term));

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

			if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
				return false;
			}

			String host = uri.getHost().toLowerCase(Locale.ROOT);
			Set<String> trusted = Set.of("britannica.com", "wikipedia.org", "history.com", "biography.com", "computerhistory.org", "oracle.com", "sun.com", "java.com", "openjdk.org", "loc.gov",
					"archives.gov", "nationalarchives.gov.uk", "canada.ca", "amritmahotsav.nic.in", "culture.gov.in", "knowindia.india.gov.in");
			if (trusted.stream().anyMatch(domain -> host.equals(domain) || host.endsWith("." + domain))) {
				return true;
			}
			return host.endsWith(".gov") || host.endsWith(".gov.in") || host.endsWith(".nic.in") || host.endsWith(".gov.uk") || host.endsWith(".gc.ca") || host.endsWith(".edu") || host.endsWith(".edu.in")
					|| host.endsWith(".ac.in");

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

	private static String guardCurrentVersion(String question, String answer, List<Message> history) {
		String sources = sourceSection(answer);

		if (UNCERTAINTY_ANSWER.matcher(answer).find()) {
			return answer;
		}

		VersionTopic topic = identifyVersionTopic(question);

		if (topic == VersionTopic.UNKNOWN) {
			/*
			 * Do not reject every product outside the small built-in topic list. For other
			 * software, require an explicit current-version statement in the fetched page
			 * and the same version in the answer.
			 */
			String claimedVersion = GenericVersionEvidenceExtractor.extract(question, answer);
			if (claimedVersion == null || !hasGenericCurrentVersionEvidence(question, claimedVersion, history)) {
				return versionFailure(sources);
			}

			return answer;
		}

		if (topic == null) {
			if (!hasAnyVersionEvidence(question, answer, history)) {
				return versionFailure(sources);
			}
			return answer;
		}

		String claimedVersion = extractClaimedVersion(answer, topic);

		if (claimedVersion == null) {
			return versionFailure(sources);
		}

		if (!hasVerifiedCurrentVersionEvidence(question, topic, claimedVersion, history)) {
			return versionFailure(sources);
		}

		return answer;
	}

	private static boolean hasGenericCurrentVersionEvidence(String question, String claimedVersion, List<Message> history) {
		for (Message message : history) {
			if (message.role() != MessageRole.TOOL) {
				continue;
			}

			String content = Objects.requireNonNullElse(message.content(), "");
			if (!isSuccessfulFetchedPage(content)) {
				continue;
			}

			String sourceVersion = GenericVersionEvidenceExtractor.extract(question, content);
			if (sourceVersion != null && normalizeVersionToken(sourceVersion).equals(normalizeVersionToken(claimedVersion))) {
				return true;
			}
		}

		return false;
	}

	private static String normalizeVersionToken(String version) {
		return Objects.requireNonNullElse(version, "").trim().replaceFirst("(?i)^v(?=\\d)", "");
	}

	private static boolean hasVerifiedCurrentVersionEvidence(String question, VersionTopic topic, String claimedVersion, List<Message> history) {
		for (Message message : history) {
			if (message.role() != MessageRole.TOOL) {
				continue;
			}

			String content = Objects.requireNonNullElse(message.content(), "");
			if (!isSuccessfulFetchedPage(content)) {
				continue;
			}

			String fetchedUrl = extractUrl(content);
			if (!isOfficialVersionUrl(topic, fetchedUrl)) {
				continue;
			}

			if (containsExplicitCurrentStableClaim(topic, claimedVersion, content)) {
				return true;
			}
		}

		return false;
	}

	private static boolean containsExplicitCurrentStableClaim(VersionTopic topic, String version, String content) {
		String text = Objects.requireNonNullElse(content, "");
		String sourceUrl = extractUrl(text);

		if (topic == VersionTopic.SPRING_BOOT && isSpringBootMavenMetadataUrl(sourceUrl)) {
			/*
			 * Maven Central's <release> field identifies the latest non-snapshot artifact
			 * release.
			 */
			return Pattern.compile("(?is)<release>\\s*" + Pattern.quote(version) + "\\s*</release>").matcher(text).find();
		}

		if (topic == VersionTopic.SPRING_BOOT && AgentLoop.isSpringBootProjectPage(sourceUrl)) {
			Matcher currentGa = AgentLoop.SPRING_CURRENT_GA.matcher(text);
			while (currentGa.find()) {
				if (currentGa.group(1).equals(version)) {
					return true;
				}
			}
		}
		if (topic == VersionTopic.JAVA && AgentLoop.isVersionScopedJavaUrl(sourceUrl)) {
			/* A page about one feature line cannot prove the newest Java release. */
			return false;
		}
		Pattern productPattern = switch (topic) {
		case JAVA -> Pattern.compile("(?i)\\b(?:JDK|Java(?:\\s+SE)?)\\s*" + "(?:version\\s*)?" + Pattern.quote(version) + "\\b|\\b" + Pattern.quote(version) + "\\b[^\\r\\n]{0,80}\\b(?:JDK|Java)\\b");
		case PYTHON -> Pattern.compile("(?i)\\bPython\\s+(?:version\\s*)?" + Pattern.quote(version) + "\\b");
		case ANDROID -> Pattern.compile("(?i)\\bAndroid\\s+(?:version\\s*)?" + Pattern.quote(version) + "\\b");
		case WINDOWS -> Pattern.compile("(?i)\\bWindows(?:\\s+11)?[^\\r\\n]{0,40}\\b" + Pattern.quote(version) + "\\b|\\b" + Pattern.quote(version) + "\\b[^\\r\\n]{0,40}\\bWindows\\b");
		case SPRING_BOOT -> Pattern.compile("(?i)\\bSpring\\s*Boot\\s+(?:version\\s*)?" + Pattern.quote(version) + "\\b");
		case NODE -> Pattern.compile("(?i)\\bNode(?:\\.js)?\\s+(?:v)?" + Pattern.quote(version) + "\\b");
		case OLLAMA -> Pattern.compile("(?i)\\bOllama\\s+(?:version\\s*)?" + Pattern.quote(version) + "\\b");
		case UNKNOWN -> Pattern.compile("(?!)");
		};

		Matcher mention = productPattern.matcher(text);

		while (mention.find()) {
			int from = Math.max(0, mention.start() - 140);
			int to = Math.min(text.length(), mention.end() + 140);
			String window = text.substring(from, to).toLowerCase(Locale.ROOT);

			int nearFrom = Math.max(0, mention.start() - 18);
			int nearTo = Math.min(text.length(), mention.end() + 18);
			String mentionContext = text.substring(nearFrom, nearTo).toLowerCase(Locale.ROOT);

			if (isPreviewOrEarlyAccessClause(mentionContext)) {
				continue;
			}
			boolean currentClaim = Pattern.compile("(?i)\\b(?:latest|current|newest|most recent|stable|" + "supported|generally available|general availability|production release)\\b").matcher(window)
					.find();
			boolean stableClaim = Pattern.compile("(?i)\\b(?:stable|general availability|generally available|" + "GA|production release|latest python \\d+ release|latest release|current release)\\b")
					.matcher(window).find();
			if (topic == VersionTopic.JAVA && Pattern.compile("(?i)\\bcurrent feature release\\b").matcher(window).find()) {
				stableClaim = true;
			}
			if (topic == VersionTopic.PYTHON && Pattern.compile("(?i)\\blatest python(?:\\s+\\d+)?\\s+release\\b|\\bdownload the latest version\\b").matcher(window).find()) {
				stableClaim = true;
			}

			if (currentClaim && stableClaim) {
				return true;
			}
		}

		return false;
	}

	private static boolean containsTopicVersion(String clause, VersionTopic topic, String version) {
		String quotedVersion = Pattern.quote(version);

		String productPattern = switch (topic) {
		case JAVA -> "(?:JDK|Java(?:\\s+SE)?)";
		case PYTHON -> "Python";
		case ANDROID -> "Android";
		case WINDOWS -> "Windows(?:\\s+11)?";
		case SPRING_BOOT -> "Spring\\s*Boot";
		case NODE -> "Node(?:\\.js|\\s+JS)?";
		case OLLAMA -> "Ollama";
		case UNKNOWN -> "";
		};

		if (productPattern.isEmpty()) {
			return false;
		}
		Pattern pattern = Pattern.compile("(?i)\\b" + productPattern + "\\s*(?:version\\s*)?" + quotedVersion + "\\b|\\b" + quotedVersion + "\\b[^.!?]{0,80}\\b" + productPattern + "\\b");
		return pattern.matcher(clause).find();
	}

	private static boolean isPreviewOrEarlyAccessClause(String clause) {
		return Pattern.compile("(?i)\\b(?:early access|\\bEA\\b|preview|pre-release|prerelease|alpha|beta|" + "release candidate|\\bRC\\b|nightly|snapshot|dev build|developer preview)\\b")
				.matcher(clause).find();
	}

	private static boolean isOfficialVersionUrl(VersionTopic topic, String value) {
		try {
			URI uri = URI.create(value);
			String host = Objects.requireNonNullElse(uri.getHost(), "").toLowerCase(Locale.ROOT);
			String path = Objects.requireNonNullElse(uri.getPath(), "").toLowerCase(Locale.ROOT);

			if (!"https".equalsIgnoreCase(uri.getScheme())) {
				return false;
			}

			return switch (topic) {
			case JAVA ->
				host.equals("oracle.com") || host.endsWith(".oracle.com") || host.equals("openjdk.org") || host.endsWith(".openjdk.org") || host.equals("jdk.java.net") || host.endsWith(".jdk.java.net");
			case PYTHON -> (host.equals("python.org") || host.endsWith(".python.org")) && path.startsWith("/downloads");
			case ANDROID -> host.equals("android.com") || host.endsWith(".android.com") || host.equals("developer.android.com");
			case WINDOWS -> host.equals("microsoft.com") || host.endsWith(".microsoft.com") || host.equals("windows.com") || host.endsWith(".windows.com");
			case SPRING_BOOT -> host.equals("spring.io") || host.endsWith(".spring.io") || host.equals("repo.maven.apache.org");
			case NODE -> host.equals("nodejs.org") || host.endsWith(".nodejs.org");
			case OLLAMA -> host.equals("ollama.com") || host.endsWith(".ollama.com") || (host.equals("github.com") && path.startsWith("/ollama/"));
			case UNKNOWN -> false;
			};

		} catch (RuntimeException exception) {
			return false;
		}
	}

	private static VersionTopic identifyVersionTopic(String question) {
		String q = Objects.requireNonNullElse(question, "").toLowerCase(Locale.ROOT);

		if (Pattern.compile("\\b(?:java|jdk|jre)\\b").matcher(q).find()) {
			return VersionTopic.JAVA;
		}
		if (q.contains("python")) {
			return VersionTopic.PYTHON;
		}
		if (q.contains("android")) {
			return VersionTopic.ANDROID;
		}
		if (q.contains("windows")) {
			return VersionTopic.WINDOWS;
		}
		if (Pattern.compile("\\bspring\\s*boot\\b|\\bspringboot\\b").matcher(q).find()) {
			return VersionTopic.SPRING_BOOT;
		}
		if (Pattern.compile("\\bnode(?:\\.js|\\s+js)?\\b").matcher(q).find()) {
			return VersionTopic.NODE;
		}
		if (q.contains("ollama")) {
			return VersionTopic.OLLAMA;
		}

		return VersionTopic.UNKNOWN;
	}

	private static String extractClaimedVersion(String answer, VersionTopic topic) {
		String text = Objects.requireNonNullElse(answer, "");

		Pattern pattern = switch (topic) {
		case JAVA -> Pattern.compile("(?i)\\b(?:JDK|Java(?:\\s+SE)?)\\s*(?:version\\s*)?(\\d{1,2}(?:\\.\\d+)*)\\b");
		case PYTHON -> Pattern.compile("(?i)\\bPython\\s+(\\d+\\.\\d+\\.\\d+)\\b");
		case ANDROID -> Pattern.compile("(?i)\\bAndroid\\s+(\\d{1,2})\\b");
		case WINDOWS -> Pattern.compile("(?i)\\bWindows\\s+11\\b[^\\n.!?]{0,50}?\\b(?:version\\s*)?(\\d{2}H[12]|\\d{4})\\b" + "|\\bWindows\\s+11\\s+version\\s+(\\d{2}H[12]|\\d{4})\\b");
		case SPRING_BOOT -> Pattern.compile("(?i)\\bSpring\\s*Boot\\s+(\\d+\\.\\d+(?:\\.\\d+){0,2})\\b");
		case NODE -> Pattern.compile("(?i)\\bNode(?:\\.js)?\\s+(?:v)?(\\d+\\.\\d+\\.\\d+)\\b");
		case OLLAMA -> Pattern.compile("(?i)\\bOllama\\s+(?:version\\s*)?(\\d+\\.\\d+\\.\\d+)\\b");
		case UNKNOWN -> Pattern.compile("(?i)\\bversion\\s+(\\d+(?:\\.\\d+){0,3})\\b");
		};

		Matcher matcher = pattern.matcher(text);

		if (!matcher.find()) {
			return null;
		}

		for (int i = 1; i <= matcher.groupCount(); i++) {
			if (matcher.group(i) != null) {
				return matcher.group(i);
			}
		}

		return null;
	}

	private static boolean hasAnyVersionEvidence(String question, String answer, List<Message> history) {
		if (!Pattern.compile("\\b\\d+(?:\\.\\d+){0,3}\\b").matcher(Objects.requireNonNullElse(answer, "")).find()) {
			return false;
		}

		for (Message message : history) {
			if (message.role() == MessageRole.TOOL && isSuccessfulFetchedPage(Objects.requireNonNullElse(message.content(), ""))) {
				return true;
			}
		}

		return false;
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

	private static boolean isSpringBootMavenMetadataUrl(String value) {
		try {
			URI uri = URI.create(Objects.requireNonNullElse(value, ""));
			return "https".equalsIgnoreCase(uri.getScheme()) && "repo.maven.apache.org".equalsIgnoreCase(uri.getHost())
					&& "/maven2/org/springframework/boot/spring-boot/maven-metadata.xml".equalsIgnoreCase(uri.getPath());

		} catch (RuntimeException exception) {
			return false;
		}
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
		String marker = AgentLoop.APP_SOURCES_HEADER;
		int index = Objects.requireNonNullElse(answer, "").indexOf(marker);
		return index < 0 ? "" : "\n\n" + answer.substring(index).trim();
	}

	private enum VersionTopic {
		JAVA, PYTHON, ANDROID, WINDOWS, SPRING_BOOT, NODE, OLLAMA, UNKNOWN
	}
}