package com.java.ai.cli.search;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cleans model-generated search queries and applies intent-aware filtering.
 *
 * Search results are candidates, not proof. The fetched-page evidence must be
 * checked separately by the research-answer guard.
 */
public final class SearchQueryNormalizer {

	private static final Pattern BIRTH_INTENT = Pattern.compile("(?i)\\b(?:birthday|birth\\s+date|date\\s+of\\s+birth|" + "born|birth|jayanti|birth\\s+anniversary)\\b");
	private static final Pattern BIRTH_EVIDENCE = Pattern.compile("(?i)\\b(?:birthday|birth\\s+date|date\\s+of\\s+birth|" + "born|birth|jayanti|birth\\s+anniversary)\\b");
	private static final Pattern DATE_EVIDENCE = Pattern.compile("(?i)\\b(?:" + "\\d{1,2}(?:st|nd|rd|th)?\\s+" + "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|"
			+ "jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|" + "oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)" + "|" + "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|"
			+ "jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|" + "oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\s+" + "\\d{1,2}(?:st|nd|rd|th)?" + ")(?:,?\\s+\\d{4})?\\b");
	private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}]+");

	private static final Set<String> QUERY_NOISE_WORDS = Set.of("when", "was", "is", "the", "of", "for", "who", "what", "exact", "correct", "answer", "please", "search", "web", "online", "internet",
			"find", "look", "up", "tell", "give", "show", "me", "verify", "confirm", "fact", "facts", "right", "true", "accurate", "now");
	private static final Set<String> BIRTH_INTENT_WORDS = Set.of("birthday", "birth", "date", "born", "jayanti", "anniversary");
	private static final Set<String> SOCIAL_MEDIA_HOSTS = Set.of("instagram.com", "facebook.com", "linkedin.com", "tiktok.com", "x.com", "twitter.com", "youtube.com", "youtu.be");

	private SearchQueryNormalizer() {
	}

	/**
	 * Removes conversational instructions while preserving the subject and
	 * requested fact.
	 */
	public static String normalize(String rawQuery) {
		if (rawQuery == null || rawQuery.isBlank()) {
			throw new IllegalArgumentException("Search query must not be blank.");
		}
		String query = rawQuery.replaceAll("[\\r\\n\\t]+", " ").trim();
		/*
		 * Search operators ("site:jdk.java.net", "filetype:pdf") must survive the
		 * punctuation cleanup below, which removes '.' and ':'. Before this, the
		 * fallback query "site:jdk.java.net current JDK feature release" reached the
		 * engines as "site jdk java net current JDK feature release" and returned
		 * unrelated pages. Operators are set aside here and put back in front.
		 */
		List<String> operators = new ArrayList<>();
		Matcher operator = SEARCH_OPERATOR.matcher(query);
		while (operator.find()) {
			operators.add(operator.group(1).toLowerCase(Locale.ROOT) + ":" + operator.group(2));
		}
		query = SEARCH_OPERATOR.matcher(query).replaceAll(" ").trim();
		if (query.isBlank() && !operators.isEmpty()) {
			return String.join(" ", operators);
		}
		query = stripTrailingResearchInstructions(query);
		query = query.replaceAll("(?i)\\b(?:give|provide|show|tell)\\s+(?:me\\s+)?" + "(?:the\\s+)?(?:exact\\s+)?" + "(?:correct\\s+)?answer\\b", " ");
		query = query.replaceAll("(?i)\\b(?:the\\s+)?exact\\s+correct\\s+answer\\b", " ");
		query = query.replaceAll("(?i)\\b(?:the\\s+)?correct\\s+answer\\b", " ");
		query = query.replaceAll("(?i)\\bexact\\s+answer\\b", " ");
		query = query.replaceAll("(?i)\\b(?:search|browse|look\\s+up)\\s+" + "(?:the\\s+)?(?:web|internet|online)\\b", " ");
		query = query.replaceAll("(?i)\\b(?:search\\s+web|search\\s+online|" + "search\\s+again|deep\\s+search(?:\\s+the)?\\s+web)\\b", " ");
		query = query.replaceAll("(?i)\\b(?:please|can\\s+you|could\\s+you|" + "would\\s+you|i\\s+need|i\\s+want)\\b", " ");
		query = query.replaceAll("[.!?;,:]+", " ").replaceAll("\\s+", " ").trim();
		List<String> tokens = new ArrayList<>();
		var matcher = TOKEN.matcher(query);
		while (matcher.find()) {
			String token = matcher.group();
			if (!QUERY_NOISE_WORDS.contains(token.toLowerCase(Locale.ROOT))) {
				tokens.add(token);
			}
		}
		String cleaned = String.join(" ", tokens).trim();
		if (cleaned.isBlank()) {
			cleaned = query;
		}
		if (!operators.isEmpty()) {
			cleaned = String.join(" ", operators) + " " + cleaned;
		}
		return cleaned.replaceAll("\\s+", " ").trim();
	}

	/** site:, filetype:, inurl:, intitle: followed by a non-blank value. */
	private static final Pattern SEARCH_OPERATOR = Pattern.compile("(?i)(?<![\\p{L}\\p{N}])(site|filetype|inurl|intitle):(\\S+)");


	private static String stripTrailingResearchInstructions(String query) {
		return query.replaceFirst(
				"(?is)(?:[.!?]\\s+|\\s+)(?:"
						+ "use\\s+(?:current\\s+)?(?:web\\s+)?research\\b"
						+ "|verify\\b(?:\\s+it)?\\s+(?:using|with|against)\\b"
						+ "|search\\s+(?:the\\s+)?(?:web|internet|online)\\b"
						+ "|browse\\s+(?:the\\s+)?(?:web|internet|online)\\b"
						+ "|distinguish\\s+(?:between\\s+)?confirmed\\b"
						+ "|cite\\s+(?:the\\s+)?sources?\\b"
						+ "|and\\s+cite\\s+(?:the\\s+)?sources?\\b"
						+ ").*$",
				"").trim();
	}

	public static boolean isBirthDateQuery(String query) {
		return query != null && BIRTH_INTENT.matcher(query).find();
	}

	/**
	 * Filters search-result candidates for birth-date intent.
	 *
	 * This method does not verify the actual birth date. It only identifies
	 * candidates that may be worth fetching and inspecting.
	 */
	public static List<SearchResult> filterForIntent(String query, List<SearchResult> results) {
		if (results == null || results.isEmpty()) {
			return List.of();
		}
		if (!isBirthDateQuery(query)) {
			return List.copyOf(results);
		}
		List<String> subjectTokens = subjectTokens(query);
		List<SearchResult> filtered = new ArrayList<>();
		for (SearchResult result : results) {
			if (result == null || isSocialMediaUrl(safe(result.url()))) {
				continue;
			}
			String searchable = searchableText(result);
			boolean hasSubject = hasRequestedSubject(query, searchable, subjectTokens);
			if (!hasSubject || looksLikeQuizPage(result)) {
				continue;
			}
			/*
			 * A candidate can be relevant because it explicitly mentions birth context,
			 * contains a date, or appears to be a biography.
			 *
			 * This is candidate selection only. The fetched page must still state the
			 * requested date before the answer can be verified.
			 */
			boolean hasBirthContext = BIRTH_EVIDENCE.matcher(searchable).find();
			boolean hasDate = DATE_EVIDENCE.matcher(searchable).find();
			boolean likelyBiography = isLikelyBiography(result);
			if (hasBirthContext || hasDate || likelyBiography) {
				filtered.add(result);
			}
		}
		filtered.sort(Comparator.comparingInt(SearchQueryNormalizer::birthSourceRank).reversed());
		return List.copyOf(filtered);
	}

	private static boolean isLikelyBiography(SearchResult result) {
		String title = safe(result.title()).toLowerCase(Locale.ROOT);
		String url = safe(result.url()).toLowerCase(Locale.ROOT);
		String host;
		try {
			host = Objects.requireNonNullElse(URI.create(url).getHost(), "").toLowerCase(Locale.ROOT);
		} catch (RuntimeException exception) {
			return false;
		}
		boolean referenceSource = host.equals("britannica.com") || host.endsWith(".britannica.com") || host.equals("wikipedia.org") || host.endsWith(".wikipedia.org") || host.endsWith(".gov.in")
				|| host.endsWith(".nic.in") || host.equals("history.com") || host.endsWith(".history.com");
		boolean biographyWording = title.contains("biography") || title.contains("life of") || title.contains("profile") || title.contains("history") || title.contains("facts")
				|| url.contains("/biography") || url.contains("/biographies/") || url.contains("/wiki/");
		return referenceSource || biographyWording;
	}

	private static boolean hasRequestedSubject(String query, String searchable, List<String> subjectTokens) {
		if (subjectTokens.isEmpty()) {
			return false;
		}
		String normalizedQuery = query.toLowerCase(Locale.ROOT);
		if (hasToken(normalizedQuery, "netaji")) {
			boolean explicitlyRequestedFullName = hasToken(normalizedQuery, "subhas") || hasToken(normalizedQuery, "chandra") || hasToken(normalizedQuery, "bose");
			boolean fullNameMatches = hasToken(searchable, "subhas") && hasToken(searchable, "chandra") && hasToken(searchable, "bose");
			if (explicitlyRequestedFullName) {
				return fullNameMatches;
			}
			boolean institutionPage = hasToken(searchable, "university") || hasToken(searchable, "college") || hasToken(searchable, "admissions") || hasToken(searchable, "campus");
			return !institutionPage && (hasToken(searchable, "netaji") || fullNameMatches);
		}
		// "APJ" names A. P. J. Abdul Kalam, as in the other two name checks (D-75).
		return subjectTokens.stream().allMatch(token -> hasToken(searchable, token) || com.java.ai.cli.source.NameMatching.containsName(searchable, token));
	}

	/**
	 * The query without search operators and domains: "site:en.wikipedia.org Ada Lovelace born" is about Ada Lovelace, not
	 * about "site", "en", "wikipedia" and "org". Both relevance filters (this class and SearchManager) use it. (D-77)
	 */
	public static String withoutOperators(String query) {
		String text = Objects.requireNonNullElse(query, "");
		text = text.replaceAll("(?i)(?:^|\\s)-?(?:site|inurl|intitle|filetype)\\s*:\\s*\\S+", " ");
		text = text.replaceAll("(?i)https?://\\S+", " ");
		text = text.replaceAll("(?i)\\b(?:[a-z0-9-]+\\.)+(?:com|org|net|edu|gov|io|dev|in|uk|ca)\\b", " ");
		return text.replaceAll("\\s+", " ").trim();
	}

	private static List<String> subjectTokens(String query) {
		LinkedHashSet<String> tokens = new LinkedHashSet<>();
		var matcher = TOKEN.matcher(withoutOperators(query).toLowerCase(Locale.ROOT));
		while (matcher.find()) {
			String token = matcher.group();
			if (token.length() >= 2 && !BIRTH_INTENT_WORDS.contains(token) && !QUERY_NOISE_WORDS.contains(token)) {
				tokens.add(token);
			}
		}
		return List.copyOf(tokens);
	}

	private static String searchableText(SearchResult result) {
		return (safe(result.title()) + " " + safe(result.url()) + " " + safe(result.snippet())).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").replaceAll("\\s+", " ").trim();
	}

	private static boolean hasToken(String searchable, String token) {
		Pattern pattern = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(token) + "(?![\\p{L}\\p{N}])");
		return pattern.matcher(searchable).find();
	}

	private static boolean looksLikeQuizPage(SearchResult result) {
		String text = (safe(result.title()) + " " + safe(result.url())).toLowerCase(Locale.ROOT);
		return text.contains("testbook.com") || text.contains("question-answer") || text.contains("quiz") || text.contains("mcq") || text.contains("solved");
	}

	private static boolean isSocialMediaUrl(String value) {
		try {
			URI uri = URI.create(value);
			String host = Objects.requireNonNullElse(uri.getHost(), "").toLowerCase(Locale.ROOT);
			if (host.isBlank()) {
				return true;
			}
			for (String blockedHost : SOCIAL_MEDIA_HOSTS) {
				if (host.equals(blockedHost) || host.endsWith("." + blockedHost)) {
					return true;
				}
			}
			return false;
		} catch (RuntimeException exception) {
			return true;
		}
	}

	private static int birthSourceRank(SearchResult result) {
		String text = searchableText(result);
		String url = safe(result.url()).toLowerCase(Locale.ROOT);
		int rank = DATE_EVIDENCE.matcher(text).find() ? 4 : 0;
		if (url.contains(".gov.in/") || url.contains(".nic.in/") || url.contains("britannica.com") || url.contains("en.wikipedia.org")) {
			rank += 3;
		} else if (url.contains("vajiramandravi.com") || url.contains("historyofindia.org")) {
			rank += 2;
		}
		if (looksLikeQuizPage(result)) {
			rank -= 5;
		}
		return rank;
	}

	private static String safe(String value) {
		return value == null ? "" : value;
	}
}