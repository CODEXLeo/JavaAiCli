package com.java.ai.cli.agent.evidence;

import com.java.ai.cli.source.TrustedSources;


import com.java.ai.cli.agent.evidence.FetchedPages;
import com.java.ai.cli.agent.question.QuestionClassifier;
import com.java.ai.cli.version.VersionProfiles;
import com.java.ai.cli.version.VersionSubject;
import java.net.URI;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Orders candidate URLs from search results: which page to fetch first for a question, which pages are
 * scoped to one old release, and which sites are trusted for a kind of fact.
 */
public final class SourceRanking {

	private SourceRanking() {
	}

	public static final Set<String> TRUSTED_FIFA_RESULT_DOMAINS = TrustedSources.list(TrustedSources.SPORTS_RESULTS);


	public static int birthDateUrlPriority(String question, String url) {
		String lower = Objects.requireNonNullElse(url, "").toLowerCase(Locale.ROOT);
		int score = 0;
		if (lower.contains(".gov.in/") || lower.contains(".nic.in/") || lower.contains("culture.gov.in/") || lower.contains("amritmahotsav.nic.in/"))
			score += 40;
		if (lower.contains("britannica.com/") || lower.contains("history.com/") || lower.contains("biography.com/"))
			score += 30;
		if (lower.contains("computerhistory.org/"))
			score += 25;
		if (lower.contains("wikipedia.org/wiki/"))
			score += 15;
		if (lower.contains("biography") || lower.contains("biographies") || lower.contains("/people/") || lower.contains("/leaders/"))
			score += 10;
		if (lower.contains("/wiki/"))
			score += 5;
		if (lower.contains("studocu.com/") || lower.contains("scribd.com/") || lower.contains("coursehero.com/") || lower.contains("slideshare.net/"))
			score -= 40;
		if (lower.matches("https?://[^/]+/?$"))
			score -= 15;
		if (lower.contains("facebook.com") || lower.contains("instagram.com") || lower.contains("x.com/") || lower.contains("twitter.com/"))
			score -= 100;
		/*
		 * Pages about a celebration of the person give the day, not the year. (D-34)
		 */
		if (lower.matches(".*(?:jayanti|diwas|divas|_day\\b|-day\\b|anniversary|festival|celebrat|holiday|pressrelease|press-release|/product/).*"))
			score -= 35;
		String subject = Objects.requireNonNullElse(question, "").toLowerCase(Locale.ROOT)
				.replaceAll("(?i)\\b(?:birthday|birth\\s+date|date\\s+of\\s+birth|when|was|were|is|born|the|of|please|what|exact|correct)\\b", " ").replaceAll("[^a-z0-9]+", " ").trim();
		for (String token : subject.split("\\s+")) {
			if (token.length() > 2 && lower.contains(token))
				score += 3;
		}
		return score;
	}

	/**
	 * The article the product's profile names (/wiki/Android_(operating_system)) or,
	 * after a rename, another "/wiki/Android_(...)" title; never
	 * /wiki/Android_(disambiguation), /wiki/Android or /wiki/Android_version_history.
	 */
	public static boolean isMainWikipediaArticle(VersionSubject subject, String url) {
		if (!subject.isKnown() || subject.profile().wikipediaArticle() == null) {
			return false;
		}
		try {
			URI uri = URI.create(url);
			String host = Objects.requireNonNullElse(uri.getHost(), "").toLowerCase(Locale.ROOT);
			String path = Objects.requireNonNullElse(uri.getPath(), "");
			if (!host.endsWith("wikipedia.org") || !path.startsWith("/wiki/")) {
				return false;
			}
			String title = java.net.URLDecoder.decode(path.substring("/wiki/".length()), java.nio.charset.StandardCharsets.UTF_8).replace('_', ' ').trim();
			if (title.equalsIgnoreCase(subject.profile().wikipediaArticle())) {
				return true;
			}
			/*
			 * After a rename the search finds the new title. Accept "<Product> (...)", the
			 * way Wikipedia names a topic that shares its name, but never the
			 * disambiguation page or the bare name (which is one for Android).
			 */
			String lower = title.toLowerCase(Locale.ROOT);
			String product = subject.profile().displayName().toLowerCase(Locale.ROOT);
			return lower.startsWith(product + " (") && lower.endsWith(")") && !lower.contains("disambiguation");
		} catch (RuntimeException exception) {
			return false;
		}
	}

	public static boolean isOracleDownloadsPage(String value) {
		try {
			URI uri = URI.create(value);
			return "https".equalsIgnoreCase(uri.getScheme())
					&& ("oracle.com".equalsIgnoreCase(uri.getHost()) || Objects.requireNonNullElse(uri.getHost(), "").toLowerCase(Locale.ROOT).endsWith(".oracle.com"))
					&& Objects.requireNonNullElse(uri.getPath(), "").toLowerCase(Locale.ROOT).contains("/java/technologies/downloads");
		} catch (RuntimeException exception) {
			return false;
		}
	}

	/**
	 * True for official Java URLs whose path pins one feature release, for example
	 * oracle.com/java/technologies/javase/24all-relnotes.html,
	 * .../javase/24-0-2-relnotes.html, docs.oracle.com/en/java/javase/24/,
	 * jdk.java.net/24/ or openjdk.org/projects/jdk/24/. Such a page can say
	 * "latest" about its own update line but not about Java as a whole.
	 */
	public static boolean isVersionScopedJavaUrl(String value) {
		return VersionProfiles.require("java").isVersionScoped(value);
	}

	/**
	 * True when the URL covers one release line of the question's product only
	 * (generic rule plus the product's own scoped-URL patterns).
	 */
	public static boolean isVersionScopedFor(String question, String url) {
		VersionSubject subject = VersionProfiles.detect(question);
		if (VersionProfiles.isSeriesPageUrl(url, subject)) {
			return true;
		}
		return subject.isKnown() ? subject.profile().isVersionScoped(url) : VersionProfiles.isVersionScopedUrl(url);
	}

	public static boolean isTrustedFifaResultSourceUrl(String value) {
		String host = FetchedPages.hostOfUrl(value);
		return TRUSTED_FIFA_RESULT_DOMAINS.stream().anyMatch(domain -> host.equals(domain) || host.endsWith("." + domain));
	}

	public static final Pattern C_STANDARD_TITLE = Pattern.compile("(?i)\\bISO/IEC\\s*9899\\b");

	public static final Pattern OTHER_STANDARD_TITLE = Pattern.compile("(?i)\\bISO/IEC\\s*14882\\b|C\\+\\+");

	/**
	 * Ranking from the search result's title, where the URL says nothing. (D-35)
	 */
	public static int titlePriority(String question, String title) {
		if (title == null || !VersionProfiles.detect(question).is("c")) {
			return 0;
		}
		if (OTHER_STANDARD_TITLE.matcher(title).find()) {
			return -60;
		}
		return C_STANDARD_TITLE.matcher(title).find() ? 30 : 0;
	}

	/** iso.org/standard/82075.html -> 82075; ISO numbers its pages in order, so a newer edition has a higher number. */
	public static final Pattern ISO_STANDARD_PAGE = Pattern.compile("(?i)^https?://(?:www\\.)?iso\\.org/standard/(\\d+)\\.html");

	/**
	 * Prefer current-release pages over archives and API documentation when the
	 * user asks for the latest/current version. The URL must still have come from a
	 * real search result; this method only ranks already-provenanced URLs.
	 */
	public static final Pattern SOCIAL_MEDIA_URL = Pattern.compile(
			"^https?://(?:[a-z0-9-]+\\.)*(?:facebook\\.com|fb\\.watch|instagram\\.com|x\\.com|twitter\\.com|tiktok\\.com|threads\\.net|linkedin\\.com|pinterest\\.com|reddit\\.com|quora\\.com)/");

	public static int researchUrlPriority(String question, String url) {
		String lowerQuestion = Objects.requireNonNullElse(question, "").toLowerCase(Locale.ROOT);
		String lowerUrl = Objects.requireNonNullElse(url, "").toLowerCase(Locale.ROOT);
		int score = 0;
		/*
		 * A social-media page yields one line of description, no figures. (Birth-date questions
		 * already scored these -100 below.) (D-36)
		 */
		if (!QuestionClassifier.isBirthDateQuestion(question) && SOCIAL_MEDIA_URL.matcher(lowerUrl).find()) {
			score -= 60;
		}
		boolean birthDateQuestion = QuestionClassifier.isBirthDateQuestion(question);
		boolean currentVersion = lowerQuestion
				.matches("(?s).*(?:\\blatest\\b|\\bcurrent\\b|\\bnewest\\b|" + "\\bmost\\s+recent\\b|" + "\\bas\\s+of\\s+(?:today|now)\\b|" + "\\bversion\\b|\\brelease\\b).*");
		if (birthDateQuestion) {
			if (lowerUrl.contains("britannica.com")) {
				score += 40;
			}
			if (lowerUrl.contains("computerhistory.org")) {
				score += 40;
			}
			if (lowerUrl.contains("wikipedia.org/wiki/")) {
				score += 25;
			}
			if (lowerUrl.contains("/biography/") || lowerUrl.contains("/biography") || lowerUrl.contains("/people/") || lowerUrl.contains("/person/") || lowerUrl.contains("/profile/")) {
				score += 20;
			}
			if (lowerUrl.matches("^https?://[^/]+/?$")) {
				score -= 25;
			}
			if (lowerUrl.contains("facebook.com") || lowerUrl.contains("instagram.com") || lowerUrl.contains("twitter.com") || lowerUrl.contains("x.com/")) {
				score -= 100;
			}
			if (lowerUrl.contains("university") || lowerUrl.contains("admissions") || lowerUrl.contains("campus")) {
				score -= 40;
			}
		}
		if (currentVersion) {
			VersionSubject subject = VersionProfiles.detect(question);
			if (subject.isKnown()) {
				// Registry-driven ranking for every product: own release pages first,
				// pages about a single release line last.
				if (subject.profile().isReleasePage(url)) {
					score += 20;
				} else if (subject.profile().isVersionSource(url)) {
					score += 10;
				}
				if (subject.profile().isVersionScoped(url)) {
					score -= 15;
				}
				if (subject.profile().isRejected(url)) {
					// The product's own site, but the wrong page (library versions, older OS).
					score -= 40;
				}
			} else if (VersionProfiles.isPlausiblyOfficial(url, subject)) {
				score += 20;
			}
			if (subject.is("c")) {
				Matcher isoPage = ISO_STANDARD_PAGE.matcher(url);
				if (isoPage.find()) {
					// Newer edition first: 82075 (9899:2024) before 74528 (9899:2018, withdrawn).
					score += 20 + Math.min(15, Integer.parseInt(isoPage.group(1)) / 10000);
				}
			}
			if (subject.isKnown()) {
				// Product fetch-order rules: version-profiles.json fetchScores.
				score += (int) Math.round(subject.profile().fetchScore(url));
			}
			if (lowerUrl.matches("^https?://[^/]+/?$")) {
				score -= 25;
			}
		}
		if (QuestionClassifier.isFifaWorldCupWinnerQuestion(question) && isTrustedFifaResultSourceUrl(url)) {
			score += 30;
		}
		String normalizedQuestion = lowerQuestion
				.replaceAll("(?i)\\b(?:birthday|birth\\s+date|date\\s+of\\s+birth|" + "when|was|were|is|born|the|of|please|" + "what|exact|correct|latest|current|newest|" + "version|release|stable)\\b",
						" ")
				.replaceAll("[^a-z0-9]+", " ").trim();
		for (String token : normalizedQuestion.split("\\s+")) {
			if (token.length() > 2 && lowerUrl.contains(token)) {
				score += 3;
			}
		}
		return score;
	}
}
