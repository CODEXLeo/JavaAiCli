package com.java.ai.cli.agent.answer;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a tournament result ("X won the 2026 FIFA World Cup") from a fetched page, accepting only a
 * statement whose winner is a plausible team name.
 */
public final class EventResults {

	private EventResults() {
	}

	public static final Set<String> TWO_WORD_TEAM_PREFIXES = Set.of("united", "south", "north", "new", "saudi", "costa", "ivory", "cape", "el", "czech", "bosnia", "dr", "republic", "sri", "puerto",
			"trinidad", "burkina", "dominican");

	/*
	 * Capitalised words on one line only (single spaces); case-sensitive even
	 * inside (?i) patterns.
	 */
	public static final String TEAM_NAME = "(?-i:[A-Z][\\p{L}'’.-]*(?: [A-Z][\\p{L}'’.-]*){0,2})";

	/**
	 * Extracts the champion of the requested tournament from one fetched page.
	 *
	 * FIFA brands the 2026 tournament "FIFA World Cup 26™", so a year-exact pattern
	 * ("won the 2026 FIFA World Cup") never matched FIFA's own final report. The
	 * page must identify the requested tournament (full year, the two-digit brand,
	 * or the year in its URL); team names must be capitalised words. The first
	 * matching pattern, in priority order, decides the page's winner.
	 */
	public static String extractFifaWorldCupWinner(String year, String sourceUrl, String content) {
		String text = Objects.requireNonNullElse(content, "").replace('\u00a0', ' ').replaceAll("[™®]", "");
		String shortYear = year.substring(2);
		String yearAlt = "(?:" + Pattern.quote(year) + "|" + Pattern.quote(shortYear) + ")";
		String lower = text.toLowerCase(Locale.ROOT).replaceAll("\\bworldcup\\b", "world cup");
		boolean pageAboutYear = Pattern.compile("(?i)world\\s+cup\\s+" + yearAlt + "\\b|\\b" + Pattern.quote(year) + "\\s+(?:fifa\\s+)?world\\s+cup").matcher(lower).find()
				|| Objects.requireNonNullElse(sourceUrl, "").contains(year);
		if (!pageAboutYear || !lower.contains("world cup")) {
			return null;
		}
		String team = TEAM_NAME;
		String cup = "(?:(?:the\\s+)?(?:" + Pattern.quote(year) + "\\s+)?(?:FIFA\\s+)?World\\s+Cup(?:\\s+" + yearAlt + ")?)";
		List<Pattern> patterns = List.of(
				// "Spain won the FIFA World Cup 26", "Spain lift the World Cup", "Spain claimed their second World Cup title"
				Pattern.compile("(?i)\\b(" + team + ")\\s+(?:have\\s+|has\\s+)?(?:won|win|wins|lifted|lift|lifts|claimed|claim|claims|clinched|clinch|clinches|secured|secure|secures)\\s+"
						+ "(?:the|their|its|a)?\\s*(?:first|second|third|fourth|fifth|sixth|maiden|\\d+(?:st|nd|rd|th))?\\s*" + cup + "(?:\\s+(?:title|trophy|crown|final))?"),
				// "2026 FIFA World Cup ... won by Spain"
				Pattern.compile("(?i)" + cup + "[^.!?]{0,100}?\\bwon\\s+by\\s+(" + team + ")"),
				// "Spain beat Argentina 2-1 in the World Cup 26 final" / "... to win the World Cup"
				Pattern.compile("(?i)\\b(" + team + ")\\s+(?:beat|beats|defeated|defeat|defeats|overcame|edged(?:\\s+past)?|downed|stunned)\\s+" + team
						+ "[^.!?]{0,60}?\\b(?:in\\s+the\\s+(?:" + cup + "\\s+)?final|to\\s+(?:win|lift|claim)\\s+" + cup + ")"),
				// "Spain are world champions", "Spain were crowned world champions"
				Pattern.compile("(?i)\\b(" + team + ")\\s+(?:are|were|have\\s+been|has\\s+been)?\\s*(?:crowned\\s+)?(?:the\\s+)?(?:new\\s+)?(?:world|" + cup + ")\\s+champions?\\b"),
				// "World champions Spain"
				Pattern.compile("(?i)\\b(?:new\\s+)?world\\s+champions\\s+(" + team + ")"));
		/*
		 * The page title first: extracted body text has no punctuation between blocks, so
		 * "...Champions in New York New Jersey Spain claim second FIFA World Cup title" gave "New
		 * Jersey Spain". The title ("Spain crowned FIFA World Cup 2026 Champions in New York New
		 * Jersey") names the team cleanly. (D-28)
		 */
		Matcher titleLine = Pattern.compile("(?m)^Title:\\s*(.+)$").matcher(text);
		String titleTeam = titleLine.find() ? firstTeamMatch(patterns, titleLine.group(1)) : null;
		if (titleTeam != null) {
			return titleTeam;
		}
		return firstTeamMatch(patterns, text);
	}

	public static String firstTeamMatch(List<Pattern> patterns, String text) {
		for (Pattern pattern : patterns) {
			Matcher matcher = pattern.matcher(text);
			while (matcher.find()) {
				String candidate = matcher.group(1).trim().replaceFirst("^(?:The|A|An|In|On|As|And|But|After|When)\\s+", "");
				if (isPlausibleTeamName(candidate)) {
					return candidate;
				}
			}
		}
		return null;
	}

	public static boolean isPlausibleTeamName(String candidate) {
		if (candidate == null || candidate.isBlank() || candidate.length() < 3) {
			return false;
		}
		String lower = candidate.toLowerCase(Locale.ROOT);
		return !Set.of("fifa", "world cup", "fifa world cup", "the world cup", "world", "champions", "they", "it", "he", "she", "we", "who", "which", "final", "the final", "this", "that")
				.contains(lower) && !lower.startsWith("fifa ") && !lower.startsWith("world cup");
	}
}
