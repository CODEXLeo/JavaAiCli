package com.java.ai.cli.agent;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Picks the passages of a fetched page that bear on the question, so a size limit
 * cuts navigation menus rather than the answer.
 *
 * <p>
 * "How far away is Voyager 1 from Earth on November 18 2026", 2026-11-25: NASA's
 * press release is 16,947 characters and its answer ("about 16.1 billion miles")
 * starts at character 9,272, after the site menu. The synthesis prompts kept the
 * first 4,200 (retry: 3,000) characters, so the model saw only the menu: once it
 * said it could not answer, once it guessed a number and the guard rejected it.
 *
 * <p>
 * The header lines (URL, HTTP status, Title, ...) are always kept. The body is cut
 * into sentences (long runs without punctuation, such as menus, into windows); each
 * scores by the distinct question words it contains, with extra weight for a number
 * with a unit and less for text that does not read as a sentence. The best ones,
 * each with the sentence after it, are returned in page order.
 * (D-12)
 */
final class EvidenceExcerpt {

	private static final int WINDOW = 320;
	private static final String OMITTED = " [...]";
	private static final String NOTE = "\n[Passages selected by the application as relevant to the question; the rest of the page is omitted.]\n";

	private static final Set<String> STOP_WORDS = Set.of("the", "and", "for", "are", "was", "were", "with", "from", "that", "this", "what", "when", "where", "which", "who", "whom", "whose",
			"how", "why", "does", "did", "has", "have", "had", "will", "would", "can", "could", "should", "about", "into", "than", "then", "there", "their", "they", "them", "you", "your", "its",
			"his", "her", "our", "not", "but", "all", "any", "some", "is", "on", "in", "at", "of", "to", "a", "an", "be", "by", "as", "or", "it", "me", "my", "tell", "please", "today", "now", "current",
			"currently", "latest", "far", "away", "much", "many");

	/** Question words that ask for a quantity, and the words a page answers them with. */
	private static final List<String[]> EXPANSIONS = List.of(new String[] { "(?:how far|distance|away)", "distance miles kilometers km light-day light-days au" },
			new String[] { "(?:how (?:old|long ago)|age|born)", "born age years" }, new String[] { "(?:how many|number of|count)", "total number" },
			new String[] { "(?:how much|cost|price)", "price cost usd dollars" }, new String[] { "(?:population)", "population people inhabitants" },
			new String[] { "(?:how (?:tall|high)|height)", "height tall meters feet" }, new String[] { "(?:speed|how fast)", "speed mph kph per hour second" });

	private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N}'’-]*");
	/* Not after "Nov." ("reached ... on Nov. 18, 2026") or "a.m.". */
	private static final Pattern SENTENCE_END = Pattern.compile(
			"(?<=[.!?])(?<!\\b(?:Jan|Feb|Mar|Apr|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec|Mr|Mrs|Ms|Dr|St|Jr|Sr|vs|No|Inc|Corp|a\\.m|p\\.m|U\\.S|U\\.K)\\.)[\"”’)\\]]*\\s+(?=[\\p{Lu}\\p{N}\"“(])");
	private static final Pattern NUMBER_WITH_UNIT = Pattern.compile(
			"(?i)\\b\\d[\\d,.]*\\s*(?:billion|million|thousand|trillion)?\\s*(?:miles?|kilometers?|kilometres?|km|kph|mph|meters?|metres?|feet|ft|au|light-?(?:days?|years?|hours?)|percent|%|years?|days?|hours?|kg|tons?|people|usd|dollars?)\\b|[$€£₹]\\s?\\d");
	private static final Pattern MONTHS = Pattern.compile("(?i)^(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)$");

	private EvidenceExcerpt() {
	}

	/**
	 * The page unchanged when it fits in {@code maxCharacters}; otherwise its header
	 * plus the passages most relevant to {@code question}, at most about
	 * {@code maxCharacters} long.
	 */
	static String of(String question, String page, int maxCharacters) {
		String text = Objects.requireNonNullElse(page, "");
		if (text.length() <= maxCharacters) {
			return text;
		}
		int bodyStart = headerEnd(text);
		String header = text.substring(0, bodyStart).stripTrailing();
		String body = text.substring(bodyStart).strip();
		List<String> sentences = sentences(body);
		Set<String> keywords = keywords(question);
		if (sentences.isEmpty() || keywords.isEmpty()) {
			return text.substring(0, maxCharacters) + OMITTED;
		}
		double[] scores = new double[sentences.size()];
		Integer[] order = new Integer[sentences.size()];
		Set<String> seen = new LinkedHashSet<>();
		for (int i = 0; i < sentences.size(); i++) {
			order[i] = i;
			String sentence = sentences.get(i);
			// Pages often repeat their lead paragraph (meta description, og:description).
			scores[i] = seen.add(sentence.toLowerCase(Locale.ROOT)) ? score(sentence, keywords) : 0;
		}
		java.util.Arrays.sort(order, (a, b) -> scores[b] != scores[a] ? Double.compare(scores[b], scores[a]) : Integer.compare(a, b));
		int budget = maxCharacters - header.length() - NOTE.length();
		TreeSet<Integer> chosen = new TreeSet<>();
		int used = 0;
		for (int index : order) {
			if (scores[index] <= 0 || used >= budget) {
				break;
			}
			for (int candidate : new int[] { index, index + 1 }) {
				if (candidate < sentences.size() && !chosen.contains(candidate) && (candidate == index || scores[candidate] > 0 || endsLikeSentence(sentences.get(index)))) {
					// The sentence, a space, and room for a " [...] " gap marker.
					int length = sentences.get(candidate).length() + 1 + OMITTED.length();
					if (used + length > budget) {
						continue;
					}
					chosen.add(candidate);
					used += length;
				}
			}
		}
		if (chosen.isEmpty()) {
			return text.substring(0, maxCharacters) + OMITTED;
		}
		StringBuilder excerpt = new StringBuilder(header).append(NOTE);
		int previous = -2;
		for (int index : chosen) {
			if (previous >= 0 && index != previous + 1) {
				excerpt.append(OMITTED.strip()).append(' ');
			}
			excerpt.append(sentences.get(index)).append(' ');
			previous = index;
		}
		return excerpt.toString().stripTrailing();
	}

	/** Index after the "Key: value" header lines that precede the first blank line. */
	private static int headerEnd(String text) {
		int blank = text.indexOf("\n\n");
		if (blank < 0 || blank > 1500) {
			return 0;
		}
		for (String line : text.substring(0, blank).split("\n")) {
			if (!line.matches("[A-Za-z][A-Za-z -]{0,30}:\\s.*")) {
				return 0;
			}
		}
		return blank;
	}

	private static List<String> sentences(String body) {
		List<String> sentences = new ArrayList<>();
		for (String paragraph : body.split("\\n\\s*\\n|\\n")) {
			for (String piece : SENTENCE_END.split(paragraph.strip())) {
				String sentence = piece.strip();
				while (sentence.length() > WINDOW) {
					int cut = sentence.lastIndexOf(' ', WINDOW);
					if (cut < WINDOW / 2) {
						cut = WINDOW;
					}
					sentences.add(sentence.substring(0, cut).strip());
					sentence = sentence.substring(cut).strip();
				}
				if (!sentence.isEmpty()) {
					sentences.add(sentence);
				}
			}
		}
		return sentences;
	}

	static Set<String> keywords(String question) {
		String lower = Objects.requireNonNullElse(question, "").toLowerCase(Locale.ROOT);
		Set<String> keywords = new LinkedHashSet<>();
		Matcher words = WORD.matcher(lower);
		while (words.find()) {
			String word = words.group().replace('’', '\'').replaceAll("'s$", "");
			if (STOP_WORDS.contains(word) || (word.length() < 3 && !word.matches("\\d{2}"))) {
				continue;
			}
			keywords.add(word);
			if (MONTHS.matcher(word).matches()) {
				keywords.add(word.substring(0, 3));
			}
		}
		for (String[] expansion : EXPANSIONS) {
			if (Pattern.compile("\\b" + expansion[0] + "\\b").matcher(lower).find()) {
				keywords.addAll(List.of(expansion[1].split(" ")));
			}
		}
		return keywords;
	}

	private static double score(String sentence, Set<String> keywords) {
		Set<String> words = new LinkedHashSet<>();
		Matcher matcher = WORD.matcher(sentence.toLowerCase(Locale.ROOT));
		while (matcher.find()) {
			String word = matcher.group().replace('’', '\'').replaceAll("'s$", "").replaceAll("[.]$", "");
			words.add(word);
			if (word.length() > 3 && word.endsWith("s")) {
				words.add(word.substring(0, word.length() - 1));
			}
		}
		double score = 0;
		for (String keyword : keywords) {
			if (words.contains(keyword) || words.contains(keyword + "s")) {
				score += 1;
			}
		}
		if (score == 0) {
			return 0;
		}
		if (NUMBER_WITH_UNIT.matcher(sentence).find()) {
			score += 1.5;
		}
		if (!endsLikeSentence(sentence)) {
			// Menus and link lists run on without sentence punctuation.
			score *= 0.5;
		}
		return score;
	}

	private static boolean endsLikeSentence(String sentence) {
		return sentence.matches("(?s).*[.!?][\"”’)\\]]*$");
	}
}
