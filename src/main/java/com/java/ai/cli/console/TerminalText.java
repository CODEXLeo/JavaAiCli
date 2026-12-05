package com.java.ai.cli.console;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the LaTeX math markup models write by habit ({@code \times}, {@code \[ ... \]},
 * {@code \text{...}}, {@code side^3}) into plain text a terminal can show.
 *
 * <p>Models are trained largely on text written for renderers such as chat apps, so they
 * write formulas as LaTeX source; a terminal prints that source as-is. The system prompt asks
 * for plain text, but a small model does not always comply, so this conversion runs on
 * everything shown to the user. It changes only the display: conversation history, evidence
 * checks and evaluation still see the model's own text.
 *
 * <p>With {@code unicode} the output uses symbols such as × and ³. Without it, only ASCII
 * ({@code *}, {@code ^3}), for consoles whose encoding is not UTF-8 and would garble them.
 */
public final class TerminalText {

	private static final Pattern DISPLAY_DELIMITERS = Pattern.compile("\\s*\\\\[\\[\\]()]\\s*|\\s*\\$\\$\\s*");
	private static final Pattern TEXT_COMMAND = Pattern.compile("\\\\(?:text|mathrm|textrm|textbf|mathbf|mathit|operatorname|boxed)\\{([^{}]*)}");
	private static final Pattern FRACTION = Pattern.compile("\\\\[dt]?frac\\{([^{}]*)}\\{([^{}]*)}");
	private static final Pattern SQUARE_ROOT = Pattern.compile("\\\\sqrt\\{([^{}]*)}");
	private static final Pattern SUPERSCRIPT = Pattern.compile("\\^(?:\\{([^{}]*)}|(\\d+))");
	private static final Pattern SUBSCRIPT_BRACES = Pattern.compile("_\\{([^{}]*)}");
	private static final Pattern SIZING = Pattern.compile("\\\\(?:left|right|big|Big|bigg|Bigg)(?![A-Za-z])");
	private static final Pattern SPACING = Pattern.compile("\\\\(?:quad|qquad)(?![A-Za-z])|\\\\[,;:! ]");
	private static final Pattern EXTRA_SPACES = Pattern.compile("(?<=\\S) {2,}(?=\\S)");
	private static final String SUPERSCRIPT_DIGITS = "⁰¹²³⁴⁵⁶⁷⁸⁹";

	/** Command name to {unicode symbol, ASCII fallback}. */
	private static final Map<String, String[]> SYMBOLS = new LinkedHashMap<>();
	static {
		SYMBOLS.put("times", new String[] { "×", "*" });
		SYMBOLS.put("cdot", new String[] { "·", "*" });
		SYMBOLS.put("div", new String[] { "÷", "/" });
		SYMBOLS.put("pm", new String[] { "±", "+/-" });
		SYMBOLS.put("leq", new String[] { "≤", "<=" });
		SYMBOLS.put("le", new String[] { "≤", "<=" });
		SYMBOLS.put("geq", new String[] { "≥", ">=" });
		SYMBOLS.put("ge", new String[] { "≥", ">=" });
		SYMBOLS.put("neq", new String[] { "≠", "!=" });
		SYMBOLS.put("ne", new String[] { "≠", "!=" });
		SYMBOLS.put("approx", new String[] { "≈", "~" });
		SYMBOLS.put("infty", new String[] { "∞", "infinity" });
		SYMBOLS.put("pi", new String[] { "π", "pi" });
		SYMBOLS.put("rightarrow", new String[] { "→", "->" });
		SYMBOLS.put("to", new String[] { "→", "->" });
		SYMBOLS.put("Rightarrow", new String[] { "⇒", "=>" });
		SYMBOLS.put("ldots", new String[] { "…", "..." });
		SYMBOLS.put("dots", new String[] { "…", "..." });
		SYMBOLS.put("degree", new String[] { "°", " degrees" });
		SYMBOLS.put("circ", new String[] { "°", " degrees" });
		SYMBOLS.put("%", new String[] { "%", "%" });
	}
	private static final Pattern SYMBOL_COMMAND = Pattern.compile(
			"\\\\(" + String.join("|", SYMBOLS.keySet().stream().map(Pattern::quote).toList()) + ")(?![A-Za-z])");

	private TerminalText() {
	}

	public static String toPlainText(String text, boolean unicode) {
		if (text == null || text.indexOf('\\') < 0 && text.indexOf('^') < 0 && !text.contains("$$")) {
			return text;
		}
		String result = removeDelimiters(text);
		// Commands with arguments resolve from the inside out, so \boxed{\frac{1}{2}} needs repeated passes.
		String before;
		do {
			before = result;
			result = replaceUntilStable(TEXT_COMMAND, result, match -> match.group(1));
			result = replaceUntilStable(FRACTION, result, match -> operand(match.group(1)) + "/" + operand(match.group(2)));
			result = replaceUntilStable(SQUARE_ROOT, result, match -> (unicode ? "√" : "sqrt") + "(" + match.group(1) + ")");
		} while (!result.equals(before));
		result = SIZING.matcher(result).replaceAll("");
		result = SPACING.matcher(result).replaceAll(" ");
		result = SYMBOL_COMMAND.matcher(result).replaceAll(match -> Matcher.quoteReplacement(SYMBOLS.get(match.group(1))[unicode ? 0 : 1]));
		result = result.replace("^{\\circ}", unicode ? "°" : " degrees");
		result = SUPERSCRIPT.matcher(result).replaceAll(match -> Matcher.quoteReplacement(superscript(match, unicode)));
		result = SUBSCRIPT_BRACES.matcher(result).replaceAll(match -> Matcher.quoteReplacement("_" + operand(match.group(1))));
		return EXTRA_SPACES.matcher(result).replaceAll(" ");
	}

	/**
	 * Removes \[ \] \( \) and $$ with the spaces around them. Line breaks they swallowed are kept;
	 * between two words one space remains, so "written as \( x \)." becomes "written as x.".
	 */
	private static String removeDelimiters(String text) {
		Matcher matcher = DISPLAY_DELIMITERS.matcher(text);
		StringBuilder out = new StringBuilder(text.length());
		while (matcher.find()) {
			String lineBreaks = matcher.group().replaceAll("[^\\n]", "");
			boolean wordBefore = matcher.start() > 0 && !Character.isWhitespace(text.charAt(matcher.start() - 1));
			boolean wordAfter = matcher.end() < text.length() && !Character.isWhitespace(text.charAt(matcher.end()))
					&& ".,;:!?)".indexOf(text.charAt(matcher.end())) < 0;
			String replacement = !lineBreaks.isEmpty() ? lineBreaks : wordBefore && wordAfter ? " " : "";
			matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
		}
		matcher.appendTail(out);
		return out.toString();
	}

	private static String superscript(MatchResult match, boolean unicode) {
		String exponent = match.group(1) != null ? match.group(1).trim() : match.group(2);
		if (unicode && exponent.matches("\\d+")) {
			StringBuilder digits = new StringBuilder();
			exponent.chars().forEach(c -> digits.append(SUPERSCRIPT_DIGITS.charAt(c - '0')));
			return digits.toString();
		}
		return "^" + operand(exponent);
	}

	/** A simple term stays as it is; anything with spaces or operators gets parentheses. */
	private static String operand(String term) {
		String trimmed = term.trim();
		return trimmed.matches("[\\w.]+") ? trimmed : "(" + trimmed + ")";
	}

	/** Repeats a replacement so nested forms such as \frac{\text{a}}{b} resolve from the inside out. */
	private static String replaceUntilStable(Pattern pattern, String text,
			java.util.function.Function<MatchResult, String> replacement) {
		String previous;
		String current = text;
		do {
			previous = current;
			current = pattern.matcher(previous).replaceAll(match -> Matcher.quoteReplacement(replacement.apply(match)));
		} while (!current.equals(previous));
		return current;
	}
}
