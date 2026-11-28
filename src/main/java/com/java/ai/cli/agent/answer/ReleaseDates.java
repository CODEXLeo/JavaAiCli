package com.java.ai.cli.agent.answer;

import com.java.ai.cli.agent.evidence.FetchedPages;
import com.java.ai.cli.agent.question.QuestionClassifier;
import com.java.ai.cli.version.StructuredVersionEvidence;
import com.java.ai.cli.version.VersionProfile;
import com.java.ai.cli.version.VersionProfiles;
import com.java.ai.cli.version.VersionSubject;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Adds the release date, the cadence note or the source label to a version answer, taken only from text on
 * the fetched pages.
 */
public final class ReleaseDates {

	private ReleaseDates() {
	}

	public static final String MONTH_NAME = "(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|June?|July?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\\.?";

	public static final Pattern PAGE_DATE = Pattern.compile("(?i)\\b(?:(?:19|20)\\d{2}-\\d{2}-\\d{2}|" + MONTH_NAME + "\\s+\\d{1,2}(?:st|nd|rd|th)?,?\\s+(?:19|20)\\d{2}|\\d{1,2}\\s+" + MONTH_NAME
			+ ",?\\s+(?:19|20)\\d{2})\\b");

	/*
	 * The date is taken only from the same page, written next to that version. (D-30)
	 */
	public static String releaseDateNote(String question, String version, String url, List<Map.Entry<String, String>> pages) {
		if (version == null || !QuestionClassifier.RELEASE_DATE_QUESTION.matcher(Objects.requireNonNullElse(question, "")).find()) {
			return "";
		}
		Pattern versionPattern = Pattern.compile("(?<![\\d.])" + Pattern.quote(version) + "(?![\\d]|\\.\\d)");
		for (Map.Entry<String, String> page : pages) {
			if (!FetchedPages.cleanSourceUrl(page.getKey()).replaceAll("/+$", "").equalsIgnoreCase(FetchedPages.cleanSourceUrl(url).replaceAll("/+$", ""))) {
				continue;
			}
			String text = page.getValue();
			String best = null;
			int bestDistance = Integer.MAX_VALUE;
			Matcher mention = versionPattern.matcher(text);
			while (mention.find()) {
				int from = Math.max(0, mention.start() - 40);
				int to = Math.min(text.length(), mention.end() + 40);
				Matcher date = PAGE_DATE.matcher(text).region(from, to);
				while (date.find()) {
					int distance = date.end() <= mention.start() ? mention.start() - date.end() : date.start() - mention.end();
					if (distance >= 0 && distance < bestDistance) {
						bestDistance = distance;
						best = date.group();
					}
				}
			}
			return best != null ? " It was released on " + best + ", according to the same page." : " The page does not say when it was released.";
		}
		return " The page does not say when it was released.";
	}

	public static final Pattern TEXT_SOURCE = Pattern.compile("(?m)^Text-Source: (\\S+)'s extracted copy of this page \\((.+)\\)$");

	/** Says when the answer was read from a search provider's copy, not from the site itself. */
	public static String copiedPageNote(String url, List<Map.Entry<String, String>> pages) {
		for (Map.Entry<String, String> page : pages) {
			if (!FetchedPages.cleanSourceUrl(page.getKey()).replaceAll("/+$", "").equalsIgnoreCase(FetchedPages.cleanSourceUrl(url).replaceAll("/+$", ""))) {
				continue;
			}
			Matcher source = TEXT_SOURCE.matcher(page.getValue());
			if (source.find() && source.group(2).startsWith("the site answered")) {
				return " (Read from " + source.group(1) + "'s copy of the page: " + source.group(2) + ".)";
			}
		}
		return "";
	}

	/*
	 * Only an explicit statement counts: the infobox's latest-release date, or "<product>
	 * <version> is the current/latest version ... released on <date>" on a trusted page. A
	 * nearby date is not enough: news articles about a release are full of beta dates. (D-31)
	 */
	public static String reportsReleaseDateNote(String question, VersionSubject subject, String version, List<Map.Entry<String, String>> pages) {
		if (!QuestionClassifier.asksForReleaseDate(question) || version == null) {
			return "";
		}
		String name = Pattern.quote(StructuredVersionEvidence.displayName(subject, version)).replace(" ", "\\E\\s+\\Q");
		Pattern statement = Pattern.compile("(?i)\\b" + name + "(?![\\d.])\\s+is\\s+the\\s+(?:current|latest)(?:\\s+stable)?\\s+(?:version|release)\\b[^.]{0,60}?\\breleased\\s+(?:on\\s+)?(" + PAGE_DATE.pattern().substring(4) + ")");
		for (Map.Entry<String, String> page : pages) {
			if (!com.java.ai.cli.version.IndependentReports.isTrusted(page.getKey())) {
				continue;
			}
			java.util.Optional<com.java.ai.cli.version.IndependentReports.InfoboxRelease> infobox = com.java.ai.cli.version.IndependentReports.wikipediaLatestRelease(subject, page.getKey(),
					page.getValue());
			if (infobox.isPresent() && version.equals(infobox.get().version()) && infobox.get().date() != null && !infobox.get().date().isBlank()) {
				return " It was released on " + infobox.get().date() + ", according to " + VersionProfiles.registrableDomain(page.getKey()) + ".";
			}
			Matcher stated = statement.matcher(page.getValue());
			if (stated.find()) {
				return " It was released on " + stated.group(1) + ", according to " + VersionProfiles.registrableDomain(page.getKey()) + ".";
			}
		}
		return " The fetched pages do not state its release date.";
	}

	/**
	 * " That release is over a year old, ..." when the release date is older than
	 * the product's usual gap between major releases plus one month; "" otherwise,
	 * or when the profile has no cadence or the date cannot be read. A note, never
	 * a refusal: a late release leaves the answer correct, and an infobox that has
	 * not caught up is flagged instead of stated with full confidence.
	 */
	public static String cadenceNote(com.java.ai.cli.version.VersionProfile profile, String releaseDate, java.time.LocalDate today) {
		if (profile == null || profile.releaseCadenceMonths() == null || releaseDate == null || releaseDate.isBlank()) {
			return "";
		}
		java.time.LocalDate released = null;
		String value = releaseDate.trim().replaceAll("\\s+", " ");
		for (String format : List.of("MMMM d, uuuu", "MMMM d uuuu", "d MMMM uuuu", "MMM d, uuuu", "d MMM uuuu", "uuuu-MM-dd")) {
			try {
				released = java.time.LocalDate.parse(value, new java.time.format.DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(format).toFormatter(Locale.ENGLISH));
				break;
			} catch (java.time.format.DateTimeParseException ignored) {
				// Try the next format.
			}
		}
		int cadence = profile.releaseCadenceMonths();
		if (released == null || !released.plusMonths(cadence + 1L).isBefore(today)) {
			return "";
		}
		long months = java.time.temporal.ChronoUnit.MONTHS.between(released, today);
		String age = months >= 24 ? (months / 12) + " years old" : months >= 12 ? "over a year old" : months + " months old";
		return " That release is " + age + ", longer than " + profile.displayName() + "'s usual " + (cadence == 12 ? "yearly" : cadence + "-month")
				+ " gap between versions, so a newer version may exist that these sources do not show yet.";
	}
}
