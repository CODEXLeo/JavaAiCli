package com.java.ai.cli.eval;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The outcome of one question.
 *
 * <ul>
 * <li>{@link #CORRECT}: the answer contains an expected value.</li>
 * <li>{@link #REFUSED}: the answer says it could not verify or does not know.
 * For this application a refusal is the safe failure: better than a wrong
 * answer, worse than a right one.</li>
 * <li>{@link #WRONG}: anything else, including a confident wrong value.</li>
 * <li>{@link #ERROR}: the run threw, or the replay left its recording.</li>
 * </ul>
 */
public enum Grade {
	CORRECT, REFUSED, WRONG, ERROR;

	private static final Pattern REFUSAL = Pattern.compile("(?i)\\b(?:couldn'?t|could not|cannot|can'?t|unable to|was not able to|wasn'?t able to)\\s+(?:verify|confirm|find|determine|establish)"
			+ "|\\bI (?:don'?t|do not) (?:have|know)\\b|\\bno (?:reliable|verified|official) (?:source|evidence|information)\\b|\\bnot (?:able|possible) to (?:verify|confirm)\\b");

	public static Grade of(EvalCase evalCase, String answer) {
		String text = Objects.requireNonNullElse(answer, "");
		if (evalCase.matches(text)) {
			return CORRECT;
		}
		return REFUSAL.matcher(text).find() ? REFUSED : WRONG;
	}

	/** One-character mark for the report table. */
	public String mark() {
		return switch (this) {
		case CORRECT -> "✓";
		case REFUSED -> "–";
		case WRONG -> "✗";
		case ERROR -> "!";
		};
	}
}
