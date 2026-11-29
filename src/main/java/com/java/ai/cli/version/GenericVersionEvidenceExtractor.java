package com.java.ai.cli.version;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts explicit current-version claims from fetched source text.
 *
 * This class deliberately does not: - assume that the largest version number is
 * the newest; - treat a copyright year as a version; - accept a preview or
 * nightly release as stable; - claim that a source is official; - infer a
 * version when the page does not explicitly identify it as current.
 *
 * Source authority and HTTP status must be validated by the caller.
 */
public final class GenericVersionEvidenceExtractor {

	private static final Pattern VERSION = Pattern.compile("(?<![\\p{L}\\p{N}])v?" + "(\\d{1,4}(?:\\.\\d{1,4}){0,4})" + "(?![\\p{L}\\p{N}.])", Pattern.CASE_INSENSITIVE);
	private static final Pattern CURRENTNESS = Pattern.compile("(?i)\\b(?:latest|current|newest|most recent|" + "stable|generally available|general availability)\\b");
	private static final Pattern RELEASE_TERM = Pattern.compile("(?i)\\b(?:release|version|stable|lts|long[- ]term support|" + "feature release|production release|current version)\\b");
	private static final Pattern PRE_RELEASE = Pattern
			.compile("(?i)\\b(?:alpha|beta|rc\\s*\\d*|release candidate|" + "preview|pre-release|prerelease|nightly|snapshot|" + "canary|early access|ea build|development build)\\b");
	private static final Pattern VERSION_LABEL = Pattern.compile("(?i)\\b(?:version|release|v)\\s*(?::|=|\\bis\\b)?\\s*v?" + "(\\d{1,4}(?:\\.\\d{1,4}){0,4})\\b");
	private static final Pattern LATEST_THEN_VERSION = Pattern.compile("(?i)\\b(?:latest|current|newest|stable)\\s+" + "(?:stable\\s+)?(?:release|version)" + "(?:\\s+of\\s+[^.;:\\n]{1,100})?"
			+ "\\s*(?:is|:|=|-)\\s*" + "(?:version\\s+|v)?" + "(\\d{1,4}(?:\\.\\d{1,4}){0,4})\\b");
	private static final Pattern VERSION_THEN_LATEST = Pattern
			.compile("(?i)\\b(?:version\\s+|v)?" + "(\\d{1,4}(?:\\.\\d{1,4}){0,4})" + "\\s+(?:is\\s+)?(?:the\\s+)?" + "(?:latest|current|newest|stable)" + "\\s+(?:stable\\s+)?(?:release|version)\\b");
	private static final Pattern LATEST_PRODUCT_VERSION = Pattern.compile("(?i)\\b(?:latest|current|newest|stable)" + "\\s+(?:stable\\s+)?(?:release|version)" + "\\s+(?:of\\s+)?" + "([^\\n.;:]{1,100}?)"
			+ "\\s*(?:is|:|=)\\s*(?:version\\s+|v)?" + "(\\d{1,4}(?:\\.\\d{1,4}){0,4})\\b");

	private GenericVersionEvidenceExtractor() {
	}

	/**
	 * Extracts a current version from source text.
	 *
	 * @param question original user question
	 * @param source   fetched page output, including any title and content
	 * @return a version string when explicit evidence is found, otherwise null
	 */
	public static String extract(String question, String source) {
		if (question == null || question.isBlank() || source == null || source.isBlank()) {
			return null;
		}
		String requestedProduct = productDescription(question);
		if (requestedProduct.isBlank()) {
			return null;
		}
		boolean stableRequested = Pattern.compile("(?i)\\b(?:stable|production)\\b").matcher(question).find();
		boolean ltsRequested = Pattern.compile("(?i)\\bLTS\\b|long[- ]term support").matcher(question).find();
		List<String> clauses = splitIntoClauses(source);
		for (String clause : clauses) {
			if (clause.isBlank()) {
				continue;
			}
			if (PRE_RELEASE.matcher(clause).find()) {
				continue;
			}
			if (!CURRENTNESS.matcher(clause).find() || !RELEASE_TERM.matcher(clause).find()) {
				continue;
			}
			if (!mentionsRequestedProduct(requestedProduct, clause)) {
				continue;
			}
			String version = extractExplicitVersion(clause);
			if (version == null || ownedByAnotherName(question, clause, version)) {
				continue;
			}
			if (stableRequested && PRE_RELEASE.matcher(clause).find()) {
				continue;
			}
			if (ltsRequested && !Pattern.compile("(?i)\\bLTS\\b|long[- ]term support").matcher(clause).find()) {
				continue;
			}
			return version;
		}
		return null;
	}

	/** True when every mention of the version in the clause follows another name ("Kotlin language version 2.2"). (D-74) */
	private static boolean ownedByAnotherName(String question, String clause, String version) {
		VersionSubject subject = VersionProfiles.detect(question);
		Matcher at = Pattern.compile("(?<![\\p{L}\\p{N}.])v?" + Pattern.quote(version) + "(?![\\p{L}\\p{N}]|\\.\\d)").matcher(clause);
		boolean any = false;
		while (at.find()) {
			any = true;
			if (!VersionOwner.belongsToAnotherName(clause, at.start(), subject)) {
				return false;
			}
		}
		return any;
	}

	/**
	 * Extracts a version only from an explicit current/latest release statement.
	 */
	private static String extractExplicitVersion(String clause) {
		Matcher latestFirst = LATEST_THEN_VERSION.matcher(clause);
		while (latestFirst.find()) {
			if (!isYearOfADate(clause, latestFirst.start(1), latestFirst.group(1))) {
				return latestFirst.group(1);
			}
		}
		Matcher versionFirst = VERSION_THEN_LATEST.matcher(clause);
		while (versionFirst.find()) {
			if (!isYearOfADate(clause, versionFirst.start(1), versionFirst.group(1))) {
				return versionFirst.group(1);
			}
		}
		Matcher productFirst = LATEST_PRODUCT_VERSION.matcher(clause);
		while (productFirst.find()) {
			if (!isYearOfADate(clause, productFirst.start(2), productFirst.group(2))) {
				return productFirst.group(2);
			}
		}
		/*
		 * Handle declarations such as:
		 *
		 * Latest stable version: 3.14.1 Current release version = 5.2.0
		 *
		 * The product must also be identified in the same clause.
		 */
		Matcher label = VERSION_LABEL.matcher(clause);
		if (label.find()) {
			String version = label.group(1);
			int versionStart = label.start();
			int versionEnd = label.end();
			String before = clause.substring(0, versionStart);
			String after = clause.substring(versionEnd);
			boolean currentBefore = CURRENTNESS.matcher(before).find() && RELEASE_TERM.matcher(before).find();
			boolean currentAfter = CURRENTNESS.matcher(after).find() && RELEASE_TERM.matcher(after).find();
			if (currentBefore || currentAfter) {
				return version;
			}
		}
		/*
		 * Do not fall back to the first arbitrary number on a page.
		 */
		return null;
	}

	private static final Pattern MONTH = Pattern.compile("(?i)(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?");
	private static final Pattern DATE_BEFORE_YEAR = Pattern
			.compile("(?i)(?:\\b" + MONTH.pattern() + "\\s+\\d{1,2}(?:st|nd|rd|th)?,?|\\b\\d{1,2}(?:st|nd|rd|th)?\\s+" + MONTH.pattern() + ",?|\\b" + MONTH.pattern() + ",?)\\s*$");

	/*
	 * A year that ends a date is not a version; year-named releases (Windows Server 2025) are
	 * not preceded by a month. (D-14)
	 */
	static boolean isYearOfADate(String clause, int start, String candidate) {
		if (candidate == null || !candidate.matches("(?:19|20)\\d{2}")) {
			return false;
		}
		String before = clause.substring(Math.max(0, start - 24), start);
		return DATE_BEFORE_YEAR.matcher(before).find();
	}

	private static boolean mentionsRequestedProduct(String requestedProduct, String clause) {
		String normalizedClause = normalize(clause);
		/*
		 * A registered product is named in several ways (Java/JDK/JRE, Kubernetes/k8s,
		 * Go/golang, Node/Node.js). Its subject pattern in version-profiles.json lists
		 * all of them, so any of the names in the clause counts.
		 */
		for (com.java.ai.cli.version.VersionProfile profile : com.java.ai.cli.version.VersionProfiles.all()) {
			if (profile.mentionedIn(requestedProduct) && profile.mentionedIn(clause)) {
				return true;
			}
		}
		List<String> tokens = new ArrayList<>();
		for (String token : requestedProduct.split("\\s+")) {
			if (token.length() >= 2) {
				tokens.add(token);
			}
		}
		if (tokens.isEmpty()) {
			return false;
		}
		/*
		 * Require at least one meaningful product token in the same clause as the
		 * current-version declaration.
		 */
		for (String token : tokens) {
			Pattern tokenPattern = Pattern.compile("(?i)(?<![\\p{L}\\p{N}])" + Pattern.quote(token) + "(?![\\p{L}\\p{N}])");
			if (tokenPattern.matcher(normalizedClause).find()) {
				return true;
			}
		}
		return false;
	}

	private static List<String> splitIntoClauses(String source) {
		String cleaned = Objects.requireNonNullElse(source, "").replace('\u00a0', ' ').replace('\u2013', '-').replace('\u2014', '-');
		/*
		 * Keep line boundaries so that a release declaration does not accidentally
		 * borrow "latest" wording from a nearby unrelated paragraph.
		 */
		String[] lines = cleaned.split("\\R");
		List<String> clauses = new ArrayList<>();
		for (String line : lines) {
			String trimmed = line.trim();
			if (trimmed.isEmpty()) {
				continue;
			}
			/*
			 * Split sentence-like text while preserving version punctuation. A period
			 * between digits is part of a version, not a sentence end.
			 */
			String[] parts = trimmed.split("(?:(?<!\\d)\\.|\\.(?!\\d))\\s+|[!?;]+\\s+");
			for (String part : parts) {
				String clause = part.trim();
				if (!clause.isEmpty()) {
					clauses.add(clause);
				}
			}
		}
		return clauses;
	}

	private static String productDescription(String question) {
		String normalized = normalize(question);
		normalized = normalized.replaceAll("(?i)\\b(?:what|is|the|a|an|latest|current|newest|" + "most recent|as of today|as of now|stable|" + "release|version|edition|build|revision|"
				+ "please|tell me|find|look up|search|" + "official|online|on the web|of|for|" + "lts|long term support)\\b", " ");
		normalized = normalized.replaceAll("\\s+", " ").trim();
		return normalized;
	}

	private static String normalize(String value) {
		return Objects.requireNonNullElse(value, "").toLowerCase(Locale.ROOT).replaceAll("https?://\\S+", " ").replaceAll("[^\\p{L}\\p{N}._+/#-]+", " ").replaceAll("\\s+", " ").trim();
	}
}