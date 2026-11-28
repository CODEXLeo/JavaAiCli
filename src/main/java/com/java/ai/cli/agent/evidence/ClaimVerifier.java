package com.java.ai.cli.agent.evidence;

import com.java.ai.cli.agent.evidence.FetchedPages;
import com.java.ai.cli.agent.evidence.SourceRanking;
import com.java.ai.cli.agent.question.QuestionClassifier;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.MessageRole;
import com.java.ai.cli.version.VersionProfile;
import com.java.ai.cli.version.VersionProfiles;
import com.java.ai.cli.version.VersionSubject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks a drafted answer against the pages fetched in the same turn. Every number, decimal, version,
 * release date and named outcome in a time-sensitive answer must appear on a fetched page; otherwise the
 * answer is rejected and {@link #lastReason()} says why.
 */
public final class ClaimVerifier {


	/** Why the last call to hasUnsupportedTimeSensitiveClaims returned true, for the debug log. */
	private String unsupportedClaimReason = "";

	public String lastReason() {
		return unsupportedClaimReason;
	}


	public boolean hasUnsupportedTimeSensitiveClaims(String question, String answer, List<Message> history) {
		unsupportedClaimReason = "";
		String lowerQuestion = Objects.requireNonNullElse(question, "").toLowerCase(Locale.ROOT);
		boolean currentEvent = QuestionClassifier.isCurrentEventQuestion(lowerQuestion);
		boolean timeSensitive = QuestionClassifier.TIME_SENSITIVE_FACT_REQUEST.matcher(lowerQuestion).matches();
		boolean currentVersion = QuestionClassifier.CURRENT_VERSION_REQUEST.matcher(lowerQuestion).matches();
		/*
		 * Plain factual questions ("India Independence day", "Father of computer") get the number
		 * check alone. (D-32)
		 */
		boolean numbersOnly = !currentEvent && !timeSensitive && !currentVersion;
		if (numbersOnly && !QuestionClassifier.isPlainFactQuestion(question)) {
			return false;
		}
		StringBuilder fetched = new StringBuilder();
		for (Message message : history) {
			if (message.role() != MessageRole.TOOL || message.content() == null || message.content().isBlank()) {
				continue;
			}
			Matcher status = FetchedPages.HTTP_STATUS_PATTERN.matcher(message.content());
			if (!status.find()) {
				continue;
			}
			if (currentVersion) {
				Matcher sourceUrl = FetchedPages.URL_PATTERN.matcher(message.content());
				if (sourceUrl.find() && SourceRanking.isVersionScopedFor(question, FetchedPages.cleanSourceUrl(sourceUrl.group(1)))) {
					// A page about one release line cannot support "latest" overall.
					continue;
				}
			}
			if (currentEvent && QuestionClassifier.isFifaWorldCupWinnerQuestion(question)) {
				Matcher sourceUrl = FetchedPages.URL_PATTERN.matcher(message.content());
				if (!sourceUrl.find() || !SourceRanking.isTrustedFifaResultSourceUrl(FetchedPages.cleanSourceUrl(sourceUrl.group(1)))) {
					continue;
				}
			}
			try {
				int code = Integer.parseInt(status.group(1));
				if (code >= 200 && code < 300) {
					fetched.append('\n').append(message.content().toLowerCase(Locale.ROOT));
				}
			} catch (NumberFormatException ignored) {
				// Malformed status metadata is not evidence.
			}
		}
		if (fetched.isEmpty()) {
			unsupportedClaimReason = "no successful fetched page";
			return true;
		}
		String rawEvidence = fetched.toString();
		String evidence = ClaimVerifier.normalizeForEvidence(rawEvidence);
		if (currentEvent) {
			/*
			 * The page URL identifies the page (".../canadamexicousa2026/...") and FIFA
			 * brands tournaments with two-digit years ("FIFA World Cup 26"). Both
			 * establish the tournament year even when the body never spells out "2026".
			 */
			StringBuilder yearEvidence = new StringBuilder();
			Matcher fetchedUrls = Pattern.compile("(?im)^url:\\s*(\\S+)").matcher(rawEvidence);
			while (fetchedUrls.find()) {
				Matcher urlYear = QuestionClassifier.YEAR_TOKEN.matcher(fetchedUrls.group(1).replaceAll("[^0-9]+", " "));
				while (urlYear.find()) {
					yearEvidence.append(' ').append(urlYear.group(1));
				}
			}
			Matcher questionYear = QuestionClassifier.YEAR_TOKEN.matcher(lowerQuestion);
			while (questionYear.find()) {
				String fullYear = questionYear.group(1);
				if (evidence.contains("world cup " + fullYear.substring(2))) {
					yearEvidence.append(' ').append(fullYear);
				}
			}
			evidence = evidence + yearEvidence;
		}
		// List numbering ("1. ", "2) ") is formatting, not a claim.
		String normalizedAnswer = ClaimVerifier.normalizeForEvidence(Objects.requireNonNullElse(answer, "").replaceAll("(?m)^\\s*\\d{1,2}[.)]\\s+", ""));
		/*
		 * A version string is a single claim. Checking its digits independently (for
		 * example, "17", "0", "20", "1") can accidentally accept an old JDK version
		 * because each component appears somewhere on a downloads page.
		 */
		if (currentVersion && (!ClaimVerifier.hasSupportedCurrentVersionClaim(lowerQuestion, answer, rawEvidence) || ClaimVerifier.hasUnsupportedReleaseDateClaim(answer, rawEvidence))) {
			unsupportedClaimReason = "version or release date not stated by the fetched pages";
			return true;
		}
		/*
		 * A decimal is one number. Versions (two or more points) are checked above. (D-33)
		 */
		if (!currentVersion) {
			Matcher decimals = ClaimVerifier.DECIMAL_NUMBER.matcher(Objects.requireNonNullElse(answer, ""));
			while (decimals.find()) {
				String decimal = decimals.group();
				if (!Pattern.compile("(?<![\\d.,])" + Pattern.quote(decimal) + "(?![\\d]|\\.\\d)").matcher(rawEvidence).find()) {
					unsupportedClaimReason = "number \"" + decimal + "\" does not occur in the fetched pages";
					return true;
				}
			}
		}
		// Any numeric date, score, count, or year asserted in the answer must occur
		// in the fetched page text. A URL alone is not evidence for the claim.
		Matcher numbers = Pattern.compile("\\b\\d{1,4}(?:[-–:/]\\d{1,4})?\\b").matcher(normalizedAnswer);
		while (numbers.find()) {
			String number = numbers.group().replace('–', '-');
			if (!evidence.contains(number)) {
				unsupportedClaimReason = "number \"" + number + "\" does not occur in the fetched pages";
				return true;
			}
		}
		if (numbersOnly) {
			return false;
		}
		// Validate direct sports/result claims as a phrase, not merely by checking
		// whether each team's name happens to appear somewhere on a long page.
		Matcher outcome = Pattern.compile("(?i)\\b([a-z][a-z.'-]*(?:\\s+[a-z][a-z.'-]*){0,2})\\s+(won|defeated|beat|beats)\\s+([a-z][a-z.'-]*(?:\\s+[a-z][a-z.'-]*){0,2})\\b")
				.matcher(Objects.requireNonNullElse(answer, ""));
		while (outcome.find()) {
			String claim = ClaimVerifier.normalizeForEvidence(outcome.group(1) + " " + outcome.group(2) + " " + outcome.group(3));
			if (!evidence.contains(claim) && !ClaimVerifier.isOutcomeClaimSupported(outcome.group(1), outcome.group(3), evidence)) {
				unsupportedClaimReason = "outcome \"" + claim + "\" not supported by the fetched pages";
				return true;
			}
		}
		/*
		 * Models sometimes return only a team/candidate name ("Spain") instead of a
		 * sentence. Such an answer has no verb for the check above to inspect. For
		 * event-result questions, require the named answer to occur near an explicit
		 * outcome term in the fetched source; otherwise retry and then fail closed.
		 */
		if (currentEvent && !ClaimVerifier.hasEventResultSupport(answer, evidence)) {
			unsupportedClaimReason = "named result not near an outcome word in the fetched pages";
			return true;
		}
		return false;
	}

	/**
	 * A short question asking for a date, year, person, place or count: the kind a
	 * small model's memory gets wrong ("26 August 1947", "Ada Lovelace").
	 */
	/** "16.1", "25.9", "1.3": a number with one decimal point, not a version like "3.15.2". */
	public static final Pattern DECIMAL_NUMBER = Pattern.compile("(?<![\\d.])\\d+\\.\\d+(?![\\d]|\\.\\d)");

	/**
	 * Pages rarely repeat the model's exact wording ("Spain won the" versus "Spain
	 * beat Argentina 2-1 to lift the trophy"). Accept an outcome claim when the
	 * subject appears close to an explicit outcome word and, if the claim names an
	 * opponent, that opponent appears in the same passage.
	 */
	public static boolean isOutcomeClaimSupported(String subject, String object, String normalizedEvidence) {
		Set<String> filler = Set.of("the", "a", "an", "their", "its", "his", "her", "this", "that", "it", "them");
		String subjectText = normalizeForEvidence(subject).replaceFirst("^(?:the|a|an)\\s+", "");
		if (subjectText.isBlank() || filler.contains(subjectText)) {
			return false;
		}
		String objectText = normalizeForEvidence(object);
		String firstObjectWord = objectText.split(" ")[0];
		boolean hasOpponent = !objectText.isBlank() && !filler.contains(firstObjectWord) && !Set.of("world", "fifa", "final", "title", "trophy", "cup").contains(firstObjectWord);
		String outcome = "(?:winner|winners|champion|champions|won|wins|win|victory|defeated|beat|beats|crowned|title|trophy|triumph|lift|lifted|final)";
		Matcher near = Pattern.compile("(?s)\\b" + Pattern.quote(subjectText) + "\\b.{0,160}?\\b" + outcome + "\\b|\\b" + outcome + "\\b.{0,160}?\\b" + Pattern.quote(subjectText) + "\\b")
				.matcher(normalizedEvidence);
		while (near.find()) {
			if (!hasOpponent) {
				return true;
			}
			int from = Math.max(0, near.start() - 200);
			int to = Math.min(normalizedEvidence.length(), near.end() + 200);
			if (Pattern.compile("\\b" + Pattern.quote(objectText) + "\\b").matcher(normalizedEvidence.substring(from, to)).find()) {
				return true;
			}
		}
		return false;
	}

	public static boolean hasSupportedCurrentVersionClaim(String question, String answer, String rawEvidence) {
		String safeAnswer = Objects.requireNonNullElse(answer, "").trim();
		String safeEvidence = Objects.requireNonNullElse(rawEvidence, "");
		if (safeAnswer.isBlank() || safeEvidence.isBlank()) {
			return false;
		}
		String normalizedQuestion = normalizeForEvidence(question);
		VersionSubject subject = VersionProfiles.detect(question);
		if (subject.isKnown() && !subject.is("c")) {
			VersionProfile profile = subject.profile();
			Matcher knownVersion = Pattern
					.compile("(?i)\\b(?:" + profile.evidenceProduct() + ")\\s*(?:(?:version|release|stable\\s+release)\\s*)?(?:is\\s*)?(?:v)?(\\d+(?:\\.\\d+){0,3}|\\d{2}H[12])\\b")
					.matcher(safeAnswer);
			boolean foundKnownVersion = false;
			while (knownVersion.find()) {
				foundKnownVersion = true;
				if (!explicitCurrentVersionEvidence(question, knownVersion.group(1), safeEvidence)) {
					return false;
				}
			}
			if (foundKnownVersion) {
				return true;
			}
			boolean mentionsKnownProduct = profile.mentionedIn(safeAnswer);
			Matcher standaloneVersion = Pattern.compile("(?<![\\d.])\\d{1,3}(?:\\.\\d+){0,3}(?![\\d.])").matcher(safeAnswer);
			if (mentionsKnownProduct && standaloneVersion.find()) {
				Matcher versionAtEnd = Pattern.compile("(?i)(?:^|\\s)(\\d{1,3}(?:\\.\\d+){0,3})(?=\\s|[,.!?;:]|$)").matcher(safeAnswer);
				return versionAtEnd.find() && explicitCurrentVersionEvidence(question, versionAtEnd.group(1), safeEvidence);
			}
			return false;
		}
		String topic = normalizedQuestion.replaceAll(
				"(?i)\\b(?:what|is|the|a|an|latest|current|newest|most recent|as of today|as of now|stable|release|version|edition|build|revision|standard|operating system|os|please|tell me|find|look up|search|again|deep search|web|online|19\\d{2}|20\\d{2})\\b",
				" ").replaceAll("[^\\p{L}\\p{N}]+", " ").replaceAll("\\s+", " ").trim();
		List<String> topicTokens = java.util.Arrays.stream(topic.split("\\s+")).filter(token -> token.length() >= 2 || token.equals("c")).distinct().toList();
		if (topicTokens.isEmpty()) {
			return false;
		}
		String[] clauses = safeEvidence.split("(?<=[.!?])\\s+|[\\r\\n;]+");
		Pattern versionPattern = Pattern.compile("(?i)(?<![\\p{L}\\p{N}])(?:[a-z]{1,20}\\s*)?\\d{1,4}(?:\\.\\d+){0,3}(?![\\p{L}\\p{N}])");
		Pattern currentnessPattern = Pattern.compile("(?i)\\b(?:latest|current|newest|stable|most recent|supported|ratified|approved)\\b");
		Pattern releasePattern = Pattern.compile("(?i)\\b(?:version|release|standard|revision|edition|build|lts|long term support)\\b");
		for (String clause : clauses) {
			if (clause.isBlank()) {
				continue;
			}
			String normalizedClause = normalizeForEvidence(clause);
			boolean topicPresent;
			boolean cLanguageTopic = topicTokens.size() == 1 && topicTokens.get(0).equals("c");
			if (cLanguageTopic) {
				topicPresent = containsCStandardEvidence(clause);
			} else {
				topicPresent = topicTokens.stream().anyMatch(token -> Pattern.compile("(?i)(?<![\\p{L}\\p{N}])" + Pattern.quote(token) + "(?![\\p{L}\\p{N}])").matcher(normalizedClause).find());
			}
			if (!topicPresent || !currentnessPattern.matcher(clause).find() || !releasePattern.matcher(clause).find()) {
				continue;
			}
			Matcher versionMatcher = versionPattern.matcher(clause);
			while (versionMatcher.find()) {
				if (!versionMatcher.group().trim().matches("(?:19|20)\\d{2}")) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * A date appearing somewhere on a product page does not prove that it is the
	 * release date. In particular, support/update end dates must not be repeated as
	 * release dates.
	 *
	 * Require the claimed product version, date, and release-specific wording to
	 * occur together in a fetched-source clause.
	 */
	public static boolean hasUnsupportedReleaseDateClaim(String answer, String rawEvidence) {
		String safeAnswer = Objects.requireNonNullElse(answer, "");
		String safeEvidence = Objects.requireNonNullElse(rawEvidence, "");
		Pattern claim = Pattern.compile(
				"(?i)(?:\\b(?:JDK|Java(?:\\s+SE)?)\\s*" + "(\\d{1,2}(?:\\.\\d+)*)\\s+" + "(?:was\\s+)?released\\s+(?:(?:on|in)\\s+)?" + "(\\d{4}-\\d{2}-\\d{2}" + "|[A-Z][a-z]+\\s+\\d{1,2}(?:,?\\s+)\\d{4}"
						+ "|[A-Z][a-z]+\\s+\\d{4}" + "|\\d{1,2}\\s+[A-Z][a-z]+\\s+\\d{4})" + "|\\brelease date\\s+(?:for\\s+)?" + "(?:JDK|Java(?:\\s+SE)?)\\s*" + "(\\d{1,2}(?:\\.\\d+)*)\\s*"
						+ "(?:is|was|:)?\\s*" + "(\\d{4}-\\d{2}-\\d{2}" + "|[A-Z][a-z]+\\s+\\d{1,2}(?:,?\\s+)\\d{4}" + "|[A-Z][a-z]+\\s+\\d{4}" + "|\\d{1,2}\\s+[A-Z][a-z]+\\s+\\d{4}))");
		Matcher claims = claim.matcher(safeAnswer);
		while (claims.find()) {
			String version = claims.group(1) != null ? claims.group(1) : claims.group(3);
			String date = normalizeReleaseDateEvidence(claims.group(2) != null ? claims.group(2) : claims.group(4));
			boolean supported = false;
			String[] clauses = safeEvidence.split("(?<=[.!?])\\s+|[\\r\\n;]+");
			for (String clause : clauses) {
				String normalizedClause = normalizeReleaseDateEvidence(clause);
				boolean sameVersion = Pattern.compile("(?i)(?<![\\p{L}\\p{N}])" + "(?:jdk|java(?: se)?)\\s*" + Pattern.quote(version) + "(?![\\p{L}\\p{N}.])").matcher(normalizedClause).find();
				boolean sameDate = normalizedClause.contains(date);
				String quotedDate = Pattern.quote(date);
				boolean releaseDateWordingNearDate = Pattern.compile("(?i)(?:\\b(?:released|release date|date of release|" + "general availability|ga date)\\b[^.!?]{0,30}" + quotedDate + "|" + quotedDate
						+ "[^.!?]{0,30}\\b(?:release date|date of release|" + "general availability|ga date|released)\\b)").matcher(normalizedClause).find();
				if (sameVersion && sameDate && releaseDateWordingNearDate) {
					supported = true;
					break;
				}
			}
			if (!supported) {
				return true;
			}
		}
		return false;
	}

	public static String normalizeReleaseDateEvidence(String value) {
		return Objects.requireNonNullElse(value, "").toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").replaceAll("\\s+", " ").trim();
	}

	public static boolean containsCStandardEvidence(String value) {
		String evidence = Objects.requireNonNullElse(value, "");
		return Pattern.compile("(?i)\\bc(?:11|17|23)\\b|\\bc\\s+(?:programming\\s+)?language\\b|\\bc\\s+standard\\b|\\bwg14\\b|\\biso\\s*/?\\s*iec\\s+9899\\b").matcher(evidence).find();
	}

	public static boolean explicitCurrentVersionEvidence(String question, String version, String rawEvidence) {
		String evidence = Objects.requireNonNullElse(rawEvidence, "");
		if (version == null || version.isBlank() || evidence.isBlank()) {
			return false;
		}
		Pattern exactVersion = Pattern.compile("(?<![\\d.])" + Pattern.quote(version) + "(?![\\d.])");
		String productPattern = evidenceProductPattern(question);
		Pattern productVersion = Pattern
				.compile("(?i)\\b" + productPattern + "[^\\r\\n.!?;]{0,45}\\b" + Pattern.quote(version) + "\\b" + "|\\b" + Pattern.quote(version) + "\\b[^\\r\\n.!?;]{0,45}\\b" + productPattern + "\\b");
		/*
		 * Evaluate each statement independently. A nearby current-release statement
		 * must not make a different, older version look current.
		 */
		String[] clauses = evidence.split("(?<=[.!?])\\s+|[\\r\\n;]+");
		for (String clause : clauses) {
			if (clause.isBlank() || !exactVersion.matcher(clause).find()) {
				continue;
			}
			Matcher mention = productVersion.matcher(clause);
			while (mention.find()) {
				String near = clause.substring(Math.max(0, mention.start() - 18), Math.min(clause.length(), mention.end() + 18));
				if (Pattern.compile("(?i)\\b(?:early access|preview|pre-release|" + "prerelease|alpha|beta|release candidate|" + "nightly|snapshot|developer preview)\\b").matcher(near).find()) {
					continue;
				}
				boolean current = Pattern.compile("(?i)\\b(?:latest|current|newest|most recent|" + "stable|supported|generally available|" + "general availability|production release)\\b").matcher(clause)
						.find();
				boolean release = Pattern.compile("(?i)\\b(?:release|released|version|downloads?|" + "edition|build|revision|lts|long term support|" + "general availability|generally available|"
						+ "production release|feature release)\\b").matcher(clause).find();
				if (current && release) {
					return true;
				}
			}
		}
		return false;
	}

	public static int compareVersions(String left, String right) {
		String[] a = Objects.requireNonNullElse(left, "0").split("\\.");
		String[] b = Objects.requireNonNullElse(right, "0").split("\\.");
		for (int i = 0; i < Math.max(a.length, b.length); i++) {
			long x = i < a.length && a[i].matches("\\d{1,9}") ? Long.parseLong(a[i]) : 0;
			long y = i < b.length && b[i].matches("\\d{1,9}") ? Long.parseLong(b[i]) : 0;
			if (x != y) {
				return Long.compare(x, y);
			}
		}
		return 0;
	}

	/**
	 * Regex fragment naming the question's product inside a page clause: the
	 * registered profile's evidence pattern, the unregistered subject's own words,
	 * or (no subject) any registered product.
	 */
	public static String evidenceProductPattern(String question) {
		VersionSubject subject = VersionProfiles.detect(question);
		if (subject.isKnown() && subject.profile().evidenceProduct() != null) {
			return "(?:" + subject.profile().evidenceProduct() + ")";
		}
		if (!subject.productTokens().isEmpty()) {
			return "(?:" + subject.productTokens().stream().map(Pattern::quote).collect(java.util.stream.Collectors.joining("\\s*")) + ")";
		}
		return "(?:" + VersionProfiles.all().stream().map(VersionProfile::evidenceProduct).filter(Objects::nonNull).collect(java.util.stream.Collectors.joining("|")) + ")";
	}

	public static boolean hasEventResultSupport(String answer, String normalizedEvidence) {
		String original = Objects.requireNonNullElse(answer, "").trim();
		if (original.isBlank()) {
			return false;
		}
		if (Pattern.compile(
				"(?is)\\b(?:couldn['’]?t|could not|cannot|can['’]?t)\\s+(?:verify|confirm|determine)\\b|\\binconclusive\\b|\\bnot enough evidence\\b|\\bno verified result\\b|\\bnot yet determined\\b|\\bnot been determined\\b")
				.matcher(original).find()) {
			return true;
		}
		Matcher candidateMatcher = Pattern.compile("\\b([A-Z][a-z]+(?:[-’'][A-Z]?[a-z]+)*(?:\\s+[A-Z][a-z]+(?:[-’'][A-Z]?[a-z]+)*){0,2})\\b").matcher(original);
		List<String> candidates = new ArrayList<>();
		while (candidateMatcher.find()) {
			String candidate = normalizeForEvidence(candidateMatcher.group(1));
			if (!Set.of("the", "according", "world cup", "fifa", "fifa world cup", "the world cup", "the final", "winner", "champion", "champions").contains(candidate) && candidate.length() > 2) {
				candidates.add(candidate);
			}
		}
		if (candidates.isEmpty() && original.split("\\s+").length <= 5) {
			String candidate = normalizeForEvidence(original.replaceAll("[.!?,:;]+$", ""));
			if (candidate.length() > 2 && !Set.of("the winner", "the champion", "not yet determined").contains(candidate)) {
				candidates.add(candidate);
			}
		}
		if (candidates.isEmpty()) {
			return false;
		}
		Pattern outcomeWord = Pattern.compile("\\b(?:winner|winners|champion|champions|won|wins|victory|victories|defeated|beat|beats|claiming|claimed|crowned|crown|title|trophy|championship|triumph)\\b");
		for (String candidate : candidates) {
			String quoted = Pattern.quote(candidate);
			Pattern candidateNearOutcome = Pattern.compile("(?is)(?:\\b" + quoted + "\\b.{0,120}" + outcomeWord.pattern() + "|" + outcomeWord.pattern() + ".{0,120}\\b" + quoted + "\\b)");
			if (candidateNearOutcome.matcher(normalizedEvidence).find()) {
				return true;
			}
		}
		return false;
	}

	public static String normalizeForEvidence(String value) {
		return Objects.requireNonNullElse(value, "").toLowerCase(Locale.ROOT).replace('–', '-').replaceAll("https?://\\S+", " ").replaceAll("[^\\p{L}\\p{N}-]+", " ").replaceAll("\\s+", " ").trim();
	}
}
