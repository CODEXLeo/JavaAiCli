package com.java.ai.cli.source;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Whether a person's name, as the user typed it, appears in a page. The user writes "APJ Abdul Kalam"; Wikipedia's title
 * is "A. P. J. Abdul Kalam" and the Government of India's profile says "Dr. Avul Pakir Jainulabdeen Abdul Kalam". Both
 * name him, and an exact-token check rejected both: the search filter dropped the Wikipedia biography and the birth-date
 * check found no page naming "apj". (D-75)
 *
 * <p>
 * A token of two to four letters that is not in the text as a word also matches its letters written as initials
 * ("a p j", after punctuation is turned into spaces) or the first letters of as many consecutive words of two or more
 * letters ("avul pakir jainulabdeen"). Everything else must match as a whole word.
 */
public final class NameMatching {

	private NameMatching() {
	}

	/**
	 * @param normalizedText lower-case text with every run of non-letters and non-digits replaced by one space
	 * @param token          a lower-case name token from the question
	 */
	public static boolean containsName(String normalizedText, String token) {
		String text = Objects.requireNonNullElse(normalizedText, "");
		if (token == null || token.isEmpty()) {
			return false;
		}
		if (wholeWord(Pattern.quote(token)).matcher(text).find()) {
			return true;
		}
		if (token.length() < 2 || token.length() > 4 || !token.chars().allMatch(Character::isLetter)) {
			return false;
		}
		StringBuilder initials = new StringBuilder();
		StringBuilder words = new StringBuilder();
		for (int i = 0; i < token.length(); i++) {
			String letter = Pattern.quote(String.valueOf(token.charAt(i)));
			if (i > 0) {
				initials.append(' ');
				words.append(' ');
			}
			initials.append(letter);
			words.append(letter).append("\\p{L}+");
		}
		return wholeWord(initials.toString()).matcher(text).find() || wholeWord(words.toString()).matcher(text).find();
	}

	private static Pattern wholeWord(String body) {
		return Pattern.compile("(?<![\\p{L}\\p{N}])" + body + "(?![\\p{L}\\p{N}])");
	}
}
