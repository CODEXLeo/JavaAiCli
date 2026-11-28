package com.java.ai.cli.agent.question;

import com.java.ai.cli.agent.question.QuestionClassifier;

import com.java.ai.cli.version.StructuredVersionEvidence;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Classifies a user question before any research: whether it concerns a current event, a current version,
 * a plain fact, a release date. Pure functions of the question text and today's date.
 */
public final class QuestionClassifier {

	private static final Pattern BIRTH_QUESTION = Pattern.compile("(?is)\\b(?:birthday|birth\\s+date|date\\s+of\\s+birth|" + "when\\s+(?:was|were|is)\\b.{0,100}\\b(?:born|birthday|birth))\\b");

	/** "Netaji birthday", "When was Ada Lovelace born?" */
	public static boolean isBirthDateQuestion(String question) {
		return question != null && BIRTH_QUESTION.matcher(question).find();
	}

	public static final String MONTH = "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?";

	private QuestionClassifier() {
	}

	public static final Pattern FACTUAL_QUESTION_START = Pattern.compile("(?i)^\\s*(?:who|what|when|where|which|why|how)\\b");

	public static final Pattern YEAR_TOKEN = Pattern.compile("\\b((?:19|20)\\d{2})\\b");

	public static final Pattern DATED_REFERENCE = Pattern.compile("(?i)\\b(?:" + MONTH + "\\s+\\d{1,2}(?:st|nd|rd|th)?,?\\s+((?:19|20)\\d{2})|\\d{1,2}(?:st|nd|rd|th)?\\s+" + MONTH
			+ ",?\\s+((?:19|20)\\d{2})|((?:19|20)\\d{2})-\\d{2}-\\d{2}|(?:as\\s+of|on|by|since|in)\\s+" + MONTH + ",?\\s+((?:19|20)\\d{2}))\\b");

	public static final Pattern WRITING_TASK = Pattern.compile("(?i)^\\s*(?:please\\s+)?(?:write|draft|compose|create|generate|make|translate|summari[sz]e|rewrite|plan|schedule|remind)\\b");

	/**
	 * "How far away is Voyager 1 from Earth on November 18 2026": a question about a specific
	 * date after the model's training period needs research, whatever the topic. Writing tasks
	 * that merely mention a date ("write a reminder for December 5 2026") are not questions and
	 * are left alone. (D-39)
	 */
	public static boolean isDatedQuestionAfterCutoff(String question) {
		String text = Objects.requireNonNullElse(question, "").strip();
		// A noun phrase counts too; only writing tasks are excluded. (D-40)
		if (WRITING_TASK.matcher(text).find()) {
			return false;
		}
		int cutoff = modelKnowledgeCutoffYear();
		int currentYear = java.time.Year.now().getValue();
		Matcher dated = DATED_REFERENCE.matcher(text);
		while (dated.find()) {
			for (int group = 1; group <= dated.groupCount(); group++) {
				if (dated.group(group) != null) {
					int year = Integer.parseInt(dated.group(group));
					if (year > cutoff || year >= currentYear) {
						return true;
					}
				}
			}
		}
		return false;
	}

	public static boolean isCurrentEventQuestion(String question) {
		String normalized = Objects.requireNonNullElse(question, "").toLowerCase(Locale.ROOT);
		if (isDatedQuestionAfterCutoff(question)) {
			return true;
		}
		if (!CURRENT_EVENT_REQUEST.matcher(normalized).matches()) {
			return false;
		}
		int cutoff = modelKnowledgeCutoffYear();
		int currentYear = java.time.Year.now().getValue();
		Matcher years = YEAR_TOKEN.matcher(normalized);
		while (years.find()) {
			try {
				int year = Integer.parseInt(years.group(1));
				if (year > cutoff || year >= currentYear) {
					return true;
				}
			} catch (NumberFormatException ignored) {
				// Ignore malformed year tokens.
			}
		}
		return false;
	}

	public static int modelKnowledgeCutoffYear() {
		String configured = System.getProperty("java-ai-cli.model.knowledge-cutoff-year");
		if (configured == null || configured.isBlank()) {
			configured = System.getenv("AI_MODEL_KNOWLEDGE_CUTOFF_YEAR");
		}
		if (configured == null || configured.isBlank()) {
			return java.time.Year.now().getValue();
		}
		try {
			int year = Integer.parseInt(configured.trim());
			return year >= 1900 && year <= 3000 ? year : java.time.Year.now().getValue();
		} catch (NumberFormatException ignored) {
			return java.time.Year.now().getValue();
		}
	}

	public static int requestedSourceCount(String question) {
		Matcher matcher = Pattern.compile("(?i)\\b(\\d{1,2})\\s+(?:distinct\\s+)?(?:web\\s+)?(?:sources?|pages?|websites?|references?)\\b").matcher(question);
		int requested = 0;
		while (matcher.find()) {
			try {
				requested = Math.max(requested, Integer.parseInt(matcher.group(1)));
			} catch (NumberFormatException ignored) {
				/* Ignore malformed counts. */ }
		}
		return requested;
	}

	public static final Pattern PLAIN_FACT_QUESTION = Pattern.compile(
			"(?is)^(?=.{0,160}$).*\\b(?:when|what\\s+year|which\\s+year|in\\s+which\\s+year|what\\s+date|who|whom|whose|where|how\\s+many|how\\s+old|how\\s+far|how\\s+long|how\\s+tall|born|birth\\s*day|birthday|died|death|founded|invented|discovered|independence|anniversary|capital|population|father\\s+of|mother\\s+of|inventor\\s+of|day|year|date)\\b.*");

	public static boolean isPlainFactQuestion(String question) {
		return question != null && PLAIN_FACT_QUESTION.matcher(question.strip()).matches();
	}

	/**
	 * Answer from the structure of the product's own pages (current-versions list,
	 * project-page heading, release-news list, ISO status) when no page states the
	 * current release in a sentence. See {@link StructuredVersionEvidence}. The
	 * highest version across all fetched official pages wins.
	 */
	public static final Pattern RELEASE_DATE_QUESTION = Pattern.compile("(?i)\\brelease\\s+date\\b|\\breleased\\b|\\bwhen\\b.*\\brelease");

	public static boolean asksForReleaseDate(String question) {
		String text = Objects.requireNonNullElse(question, "");
		return RELEASE_DATE_QUESTION.matcher(text).find() || Pattern.compile("(?i)\\b(?:dat[ea]|dtae|daet)\\b").matcher(text).find();
	}

	public static boolean isFifaWorldCupWinnerQuestion(String question) {
		String normalized = Objects.requireNonNullElse(question, "").toLowerCase(Locale.ROOT).replaceAll("(?i)\\bworldcup\\b", "world cup");
		/*
		 * "fifa 2026 winner" (no "world cup") is how people actually ask. Requiring
		 * the words "world cup" skipped the deterministic extractor for exactly the
		 * question in the failing session. Fetched pages must still mention the World
		 * Cup before a winner is extracted.
		 */
		return Pattern.compile("(?is).*\\bfifa\\b.*\\b(?:winner|winners|champion|champions|won|result|results|final)\\b.*").matcher(normalized).matches()
				&& YEAR_TOKEN.matcher(normalized).find() && !normalized.contains("club world cup") && !normalized.contains("women");
	}

	public static String normalizeResearchQuestion(String question) {
		String query = Objects.requireNonNullElse(question, "");
		query = query.replaceAll("(?i)\\bfifas?\\b", "FIFA");
		query = query.replaceAll("(?i)\\bfifa['’]s\\b", "FIFA");
		query = query.replaceAll("(?i)\\bspringboot\\b", "Spring Boot");
		query = query.replaceAll("(?i)\\bworldcup\\b", "World Cup");
		return query;
	}

	public static String cleanResearchQuery(String question) {
		String query = com.java.ai.cli.search.WebSearchDirective.strip(normalizeResearchQuestion(question));
		query = query.replaceAll("(?i)\\b(?:deep\\s+search(?:\\s+the)?\\s+web|deep\\s+search|search\\s+(?:the\\s+)?web|search\\s+again|search\\s+online|browse\\s+the\\s+web|research\\s+online)\\b", " ");
		query = query.replaceAll("(?i)^\\s*(?:please\\s+)?(?:find|look\\s+up|search\\s+for|search|research)\\s+", " ");
		query = query.replaceAll("[\\r\n\\t]+", " ").replaceAll("\\s+", " ").trim();
		return query.isBlank() ? "official source documentation" : query;
	}

	public static String limitQuery(String query) {
		String normalized = Objects.requireNonNullElse(query, "").replaceAll("\\s+", " ").trim();
		if (normalized.length() <= 120) {
			return normalized;
		}
		return normalized.substring(0, 120).trim();
	}

	public static final Pattern EXPLICIT_FETCH_REQUEST = Pattern.compile("(?is)(?:\\b(?:fetch|retrieve|open|read)\\s+(?:the\\s+)?" + "(?:(?:official|primary|source)\\s+)*(?:source\\s+)?"
			+ "(?:page|url|website|article|documentation|docs)\\b|" + "\\bbased\\s+on\\s+(?:the\\s+)?(?:fetched|retrieved)\\s+" + "(?:source\\s+)?(?:page\\s+)?content\\b|"
			+ "\\bsearch\\b.{0,300}\\bfetch\\b|" + "\\bresearch\\b.{0,200}\\bofficial\\b.{0,120}" + "\\b(?:documentation|docs|guide|reference)\\b)");

	/*
	 * These are application-level requirements, not model suggestions. A model
	 * cannot bypass them by returning a confident-looking answer immediately.
	 */
	public static final Pattern EXPLICIT_WEB_RESEARCH_REQUEST = Pattern.compile(
			"(?is)\\b(?:deep\\s+search|deep\\s+serach|search\\s+(?:the\\s+)?web|serach\\s+(?:the\\s+)?web|search\\s+again|serach\\s+again|search\\s+online|look\\s+up\\s+online|browse\\s+the\\s+web|research\\s+online)\\b");

	/*
	 * Current-version intent is topic-agnostic. Do not require the product or
	 * language to appear in a maintained allowlist: that made questions about C,
	 * Windows, Android, standards, and unfamiliar software bypass research.
	 */
	public static final Pattern CURRENT_VERSION_REQUEST = Pattern.compile("(?is)(?=.*\\b(?:latest|current|newest|most\\s+recent|as\\s+of\\s+today|as\\s+of\\s+now|stable|release)\\b)"
			+ "(?=.*\\b(?:version|release|edition|build|revision|standard|lts|operating\\s+system|os)\\b).*");

	/*
	 * A year plus an outcome/result intent is a time-sensitive factual request even
	 * when the user does not explicitly say "latest" or "search the web". This
	 * prevents the model from answering sports/election/award results from
	 * parametric memory.
	 */
	public static final Pattern CURRENT_EVENT_REQUEST = Pattern.compile(
			"(?is)(?=.*\\b(?:19|20)\\d{2}\\b)(?=.*\\b(?:winner|won|champion|championship|final|score|result|results|hosted|election|president|award|awards|schedule|standings|ranking|rankings|medal|medals)\\b).*");

	public static final Pattern TIME_SENSITIVE_FACT_REQUEST = Pattern
			.compile("(?is)(?=.*\\b(?:today|tonight|yesterday|this\\s+week|this\\s+month|this\\s+year|right\\s+now|currently|latest|current|recent)\\b)"
					+ "(?=.*\\b(?:winner|won|champion|championship|final|score|result|results|election|president|award|awards|schedule|standings|ranking|rankings|price|weather|news|update)\\b).*");

	/**
	 * Year-specific outcomes require research when the year is beyond the selected
	 * model's configured knowledge cutoff, or is the current/future year. Configure
	 * -Djava-ai-cli.model.knowledge-cutoff-year=YYYY or
	 * AI_MODEL_KNOWLEDGE_CUTOFF_YEAR to match the selected model.
	 */
	/*
	 * A specific date: "November 18 2026", "18 November 2026", "Nov. 18, 2026",
	 * "2026-11-18", "as of March 2027", "on November 2026".
	 */
}
