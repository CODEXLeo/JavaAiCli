package com.java.ai.cli.agent.query;

import com.java.ai.cli.agent.question.QuestionClassifier;
import com.java.ai.cli.version.LtsEvidence;
import com.java.ai.cli.version.VersionProfiles;
import com.java.ai.cli.version.VersionSubject;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Builds and checks web-search queries: recovery queries named after a recognised product, reference-site
 * queries for birth dates, and whether a model's query is still about the user's question.
 */
public final class ResearchQueries {

	private ResearchQueries() {
	}

	/** "When was Netaji born?" -> "site:en.wikipedia.org Netaji born". */
	public static String birthDateRecoveryQuery(String question) {
		String subject = com.java.ai.cli.search.WebSearchDirective.strip(Objects.requireNonNullElse(question, ""))
				.replaceAll("(?i)\\b(?:birthday|birth\\s+date|date\\s+of\\s+birth|when|was|were|is|born|the|of|please|what|exact|correct|tell|me|answer)\\b", " ")
				.replaceAll("[^\\p{L}\\p{N}.' -]+", " ").replaceAll("\\s+", " ").trim();
		return "site:en.wikipedia.org " + subject + " born";
	}

	public static boolean searchQueryMatchesQuestion(String question, String query) {
		/*
		 * A query naming the product the question was recognized as is on topic. (D-37)
		 */
		VersionSubject subject = VersionProfiles.detect(question);
		if (subject.isKnown() && namesProduct(query, subject.profile().displayName())) {
			return true;
		}
		List<String> questionTokens = researchTopicTokens(question);
		if (questionTokens.isEmpty()) {
			return true;
		}
		List<String> queryTokens = researchTopicTokens(query);
		if (queryTokens.isEmpty()) {
			return false;
		}
		long overlap = questionTokens.stream().filter(queryTokens::contains).distinct().count();
		int requiredOverlap = Math.max(1, (int) Math.ceil(questionTokens.size() * 0.5));
		return overlap >= requiredOverlap;
	}

	public static boolean namesProduct(String query, String displayName) {
		String compactQuery = Objects.requireNonNullElse(query, "").toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "");
		String compactName = Objects.requireNonNullElse(displayName, "").toLowerCase(Locale.ROOT).replaceAll("\\(.*?\\)", "").replaceAll("[^\\p{L}\\p{N}]+", "");
		return compactName.length() >= 2 && compactQuery.contains(compactName);
	}

	public static List<String> researchTopicTokens(String value) {
		String normalized = QuestionClassifier.normalizeResearchQuestion(Objects.requireNonNullElse(value, "")).toLowerCase(Locale.ROOT);
		normalized = normalized.replaceAll(
				"(?i)\\b(?:who|what|when|where|which|why|how|is|are|am|was|were|do|does|did|the|a|an|and|or|for|of|to|in|on|at|by|with|me|you|your|please|can|could|would|should|tell|show|find|look|up|search|research|deep|web|online|again|created|creator|founded|invented|developed|built|made|introduced|official|source|latest|current|newest|most|recent|as|today|now|stable|release|released|version|versions|edition|build|revision|standard|operating|system|lts|long|term|support|about|explain|describe|verify|check)\\b",
				" ");
		normalized = normalized.replaceAll("[^\\p{L}\\p{N}]+", " ").replaceAll("\\s+", " ").trim();
		if (normalized.isBlank()) {
			return List.of();
		}
		Set<String> tokens = new LinkedHashSet<>();
		for (String token : normalized.split(" ")) {
			if (token.matches("(?:19|20)\\d{2}") || token.matches("\\d+(?:\\.\\d+)*")) {
				continue;
			}
			if (token.length() >= 2 || token.equals("c")) {
				tokens.add(token);
			}
		}
		return List.copyOf(tokens);
	}

	/** Products whose official page has its own recovery query (see buildRecoverySearchQuery). */
	/*
	 * For a registered product the recovery queries are built from its name instead of the
	 * user's wording. (D-38)
	 */
	public static String profiledVersionTopic(String question) {
		String lower = Objects.requireNonNullElse(question, "").toLowerCase(Locale.ROOT);
		if (!QuestionClassifier.CURRENT_VERSION_REQUEST.matcher(lower).matches() || LtsEvidence.isLtsQuestion(question)) {
			return null;
		}
		VersionSubject subject = VersionProfiles.detect(question);
		if (!subject.isKnown()) {
			return null;
		}
		boolean dateAsked = QuestionClassifier.RELEASE_DATE_QUESTION.matcher(question).find() || Pattern.compile("(?i)\\b(?:dat[ea]|dtae|daet|when)\\b").matcher(question).find();
		return subject.profile().displayName() + " latest version" + (dateAsked ? " release date" : "");
	}

	public static boolean hasOfficialRecoveryQuery(String question) {
		VersionSubject subject = VersionProfiles.detect(question);
		return subject.isKnown() && subject.profile().officialQuery() != null;
	}
}
