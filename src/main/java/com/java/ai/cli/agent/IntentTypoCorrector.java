package com.java.ai.cli.agent;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Corrects misspellings of the small set of intent keywords that decide whether
 * a request needs live web research ("latest", "current", "version", ...).
 *
 * Why this exists: every research classifier in the agent (current-version,
 * time-sensitive, search ranking) matches exact words. A single typo such as
 * "python latets version" therefore bypassed research completely, and a small
 * local model answered from stale memory.
 *
 * The correction is deliberately conservative:
 * <ul>
 * <li>only a fixed vocabulary of intent words is ever produced;</li>
 * <li>only words of five or more letters are considered;</li>
 * <li>the first letter must match;</li>
 * <li>the Damerau-Levenshtein distance must be exactly 1 (one insertion,
 * deletion, substitution, or adjacent transposition);</li>
 * <li>real English words that are one edit away (latent, stale, ...) are never
 * rewritten.</li>
 * </ul>
 * Product names and all other user words are left untouched.
 */
public final class IntentTypoCorrector {

	/*
	 * "winner" and "champion" decide whether a dated question is about an event
	 * after the model's training period. "Fifa 2026 worldcup winer" (2026-11-25) got
	 * no research and the model answered from 2023 memory ("held in Qatar").
	 */
	private static final List<String> VOCABULARY = List.of("latest", "current", "newest", "version", "versions", "release", "released", "releases", "winner", "winners", "champion",
			"champions");
	/* Real English words that are exactly one edit away from a vocabulary word. */
	private static final Set<String> PROTECTED = Set.of("latent", "latter", "lasted", "currant", "currents", "currency", "reverse", "relapse", "winter", "winters", "winder", "winders",
			"wiener", "wieners", "winger", "wingers", "winier", "whiner", "whiners", "champing");
	private static final Pattern WORD = Pattern.compile("\\p{L}+");

	private IntentTypoCorrector() {
	}

	/**
	 * Returns the input with misspelled intent keywords corrected. Case of the
	 * first letter is preserved. Returns the original instance when nothing
	 * changed.
	 */
	public static String correct(String input) {
		if (input == null || input.isBlank()) {
			return input;
		}
		Matcher matcher = WORD.matcher(input);
		StringBuilder corrected = null;
		int last = 0;
		while (matcher.find()) {
			String word = matcher.group();
			String replacement = correctWord(word);
			if (replacement == null) {
				continue;
			}
			if (corrected == null) {
				corrected = new StringBuilder(input.length() + 8);
			}
			corrected.append(input, last, matcher.start()).append(replacement);
			last = matcher.end();
		}
		if (corrected == null) {
			return input;
		}
		corrected.append(input, last, input.length());
		return corrected.toString();
	}

	static String correctWord(String word) {
		if (word == null || word.length() < 5) {
			return null;
		}
		String lower = word.toLowerCase(Locale.ROOT);
		if (VOCABULARY.contains(lower) || PROTECTED.contains(lower)) {
			return null;
		}
		String best = null;
		for (String candidate : VOCABULARY) {
			if (candidate.charAt(0) != lower.charAt(0) || Math.abs(candidate.length() - lower.length()) > 1) {
				continue;
			}
			if (damerauLevenshtein(lower, candidate) == 1) {
				if (best != null && !best.equals(candidate)) {
					// Ambiguous (for example equally close to two vocabulary words).
					// Prefer the singular/base form when the candidates share a stem.
					if (!(candidate.startsWith(best) || best.startsWith(candidate))) {
						return null;
					}
					best = best.length() <= candidate.length() ? best : candidate;
					continue;
				}
				best = candidate;
			}
		}
		if (best == null) {
			return null;
		}
		return Character.isUpperCase(word.charAt(0)) ? Character.toUpperCase(best.charAt(0)) + best.substring(1) : best;
	}

	/** Optimal string alignment distance (restricted Damerau-Levenshtein). */
	static int damerauLevenshtein(String a, String b) {
		int[][] d = new int[a.length() + 1][b.length() + 1];
		for (int i = 0; i <= a.length(); i++) {
			d[i][0] = i;
		}
		for (int j = 0; j <= b.length(); j++) {
			d[0][j] = j;
		}
		for (int i = 1; i <= a.length(); i++) {
			for (int j = 1; j <= b.length(); j++) {
				int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
				d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost);
				if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
					d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
				}
			}
		}
		return d[a.length()][b.length()];
	}
}
