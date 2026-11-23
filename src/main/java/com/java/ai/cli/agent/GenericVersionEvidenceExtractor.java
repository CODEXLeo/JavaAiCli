package com.java.ai.cli.agent;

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
			if (version == null) {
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

	/**
	 * Extracts a version only from an explicit current/latest release statement.
	 */
	private static String extractExplicitVersion(String clause) {
		Matcher latestFirst = LATEST_THEN_VERSION.matcher(clause);
		if (latestFirst.find()) {
			return latestFirst.group(1);
		}
		Matcher versionFirst = VERSION_THEN_LATEST.matcher(clause);
		if (versionFirst.find()) {
			return versionFirst.group(1);
		}
		Matcher productFirst = LATEST_PRODUCT_VERSION.matcher(clause);
		if (productFirst.find()) {
			return productFirst.group(2);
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

	private static boolean mentionsRequestedProduct(String requestedProduct, String clause) {
		String normalizedClause = normalize(clause);
		/*
		 * Java, JDK, and JRE are closely related labels used interchangeably on
		 * official Java release pages. A request for Java must therefore accept an
		 * explicit JDK/JRE release statement in the same clause.
		 */
		boolean javaFamilyRequested = Pattern.compile("(?i)(?<![\\p{L}\\p{N}])(?:java|jdk|jre)(?![\\p{L}\\p{N}])").matcher(requestedProduct).find();
		if (javaFamilyRequested && Pattern.compile("(?i)(?<![\\p{L}\\p{N}])(?:java|jdk|jre)(?![\\p{L}\\p{N}])").matcher(normalizedClause).find()) {
			return true;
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