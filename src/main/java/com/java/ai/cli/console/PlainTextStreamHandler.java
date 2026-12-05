package com.java.ai.cli.console;

import java.util.Objects;

import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.model.ToolCall;

/**
 * Sits between the agent and the console: converts LaTeX math in streamed text to plain text
 * ({@link TerminalText}) before it is printed.
 *
 * <p>Streaming delivers text in arbitrary pieces, so a command can arrive split ({@code "\ti"},
 * then {@code "mes"}). Text is therefore passed on only up to the last whitespace outside braces;
 * the unfinished rest waits for the next piece, or for {@link #flush()} at the end of the answer.
 * Code is never converted: inside a fenced block or inline backticks, {@code a^2} and backslashes
 * mean something else.
 */
public final class PlainTextStreamHandler implements ModelStreamHandler {

	private final ModelStreamHandler delegate;
	private final boolean unicode;
	private final StringBuilder pending = new StringBuilder();
	private boolean inFence;
	private boolean inInlineCode;
	/** The last character already passed on: context for the next conversion, never re-sent. */
	private char previous = '\n';
	/** Line breaks just printed in a row, across pieces: prose gets at most two (one blank line). */
	private int lineBreaksInARow = 1;
	/** Spaces after a line break, held until it is known whether the line has any text. */
	private final StringBuilder indent = new StringBuilder();

	public PlainTextStreamHandler(ModelStreamHandler delegate, boolean unicode) {
		this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
		this.unicode = unicode;
	}

	@Override
	public void onText(String text) {
		if (text == null || text.isEmpty()) {
			return;
		}
		pending.append(text);
		int cut = safeCut(pending);
		if (cut > 0) {
			String ready = pending.substring(0, cut);
			pending.delete(0, cut);
			emit(ready);
		}
	}

	@Override
	public void onToolCall(ToolCall toolCall) {
		flush();
		delegate.onToolCall(toolCall);
	}

	@Override
	public void onComplete(ModelResponse response) {
		flush();
		delegate.onComplete(response);
	}

	@Override
	public void onError(RuntimeException exception) {
		flush();
		delegate.onError(exception);
	}

	/** Prints whatever is still held back. Call when the answer is complete. */
	public void flush() {
		if (!pending.isEmpty()) {
			String rest = pending.toString();
			pending.setLength(0);
			emit(rest);
		}
	}

	/**
	 * The end of the longest prefix that is safe to convert: it ends where a run of whitespace
	 * starts, outside {...}, so no command, argument or exponent is cut in half. The whitespace
	 * stays with what follows it, because "x \\]" must be seen whole to drop the space with the
	 * delimiter. Brace depth restarts at each line break: LaTeX arguments do not span lines, and
	 * code (a Java class body, say) would otherwise hold output back until its closing brace.
	 */
	private static int safeCut(CharSequence text) {
		int depth = 0;
		int cut = 0;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			boolean runStarts = i > 0 && !Character.isWhitespace(text.charAt(i - 1));
			if (Character.isWhitespace(c) && runStarts && (depth == 0 || c == '\n') && !afterOpeningDelimiter(text, i)) {
				cut = i;
			}
			if (c == '\n') {
				depth = 0;
			} else if (c == '{') {
				depth++;
			} else if (c == '}' && depth > 0) {
				depth--;
			}
		}
		return cut;
	}

	/** An opening \\[ \\( or $$ keeps the space after it, which is removed together with it. */
	private static boolean afterOpeningDelimiter(CharSequence text, int i) {
		if (i < 2) {
			return false;
		}
		String two = text.subSequence(i - 2, i).toString();
		return two.equals("\\[") || two.equals("\\(") || two.equals("$$");
	}

	/** Converts one piece and passes it on, remembering its last character as context. */
	private void emit(String raw) {
		String converted = convert(raw, previous);
		previous = raw.charAt(raw.length() - 1);
		delegate.onText(converted);
	}

	/**
	 * Converts the parts outside code, tracking code fences and inline code across pieces.
	 * {@code before} is the character printed just before this piece: the first stretch of prose
	 * is converted with it in front (and it is then removed again), so rules that look at the
	 * neighbouring character, such as dropping the space before a delimiter, work across pieces.
	 */
	private String convert(String text, char before) {
		StringBuilder out = new StringBuilder(text.length());
		StringBuilder prose = new StringBuilder();
		boolean firstProse = true;
		int i = 0;
		while (i < text.length()) {
			boolean fence = text.startsWith("```", i);
			char c = text.charAt(i);
			if (fence || (!inFence && c == '`')) {
				writeProse(out, plain(prose, firstProse ? before : '\n'));
				firstProse = false;
				if (fence) {
					inFence = !inFence;
					inInlineCode = false;
					writeCode(out, "```");
					i += 3;
				} else {
					inInlineCode = !inInlineCode;
					writeCode(out, String.valueOf(c));
					i++;
				}
				continue;
			}
			if (inFence || inInlineCode) {
				writeProse(out, plain(prose, firstProse ? before : '\n'));
				firstProse = false;
				writeCode(out, String.valueOf(c));
				if (c == '\n') {
					inInlineCode = false; // inline code never spans lines
				}
			} else {
				prose.append(c);
			}
			i++;
		}
		writeProse(out, plain(prose, firstProse ? before : '\n'));
		return out.toString();
	}

	/**
	 * Writes converted prose, allowing at most one blank line in a row. Removing a display
	 * delimiter that stood on its own line ("\\]") leaves extra line breaks; a line holding only
	 * spaces counts as blank, while the indentation of a line with text is kept.
	 */
	private void writeProse(StringBuilder out, String text) {
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '\n') {
				indent.setLength(0); // the line had no text
				if (lineBreaksInARow < 2) {
					out.append(c);
				}
				lineBreaksInARow++;
			} else if ((c == ' ' || c == '\t') && lineBreaksInARow > 0) {
				indent.append(c);
			} else {
				out.append(indent);
				indent.setLength(0);
				out.append(c);
				lineBreaksInARow = 0;
			}
		}
	}

	/** Writes code exactly as it is; it only updates the line-break count that prose continues from. */
	private void writeCode(StringBuilder out, String code) {
		out.append(indent);
		indent.setLength(0);
		out.append(code);
		for (int i = 0; i < code.length(); i++) {
			lineBreaksInARow = code.charAt(i) == '\n' ? lineBreaksInARow + 1 : 0;
		}
	}

	/** Converts and clears the collected prose, using {@code context} only to look at, not to print. */
	private String plain(StringBuilder prose, char context) {
		if (prose.isEmpty()) {
			return "";
		}
		String text = prose.toString();
		prose.setLength(0);
		boolean usable = context != '\\' && context != '`' && !Character.isWhitespace(context);
		if (usable) {
			String converted = TerminalText.toPlainText(context + text, unicode);
			if (!converted.isEmpty() && converted.charAt(0) == context) {
				return converted.substring(1);
			}
		}
		return TerminalText.toPlainText(text, unicode);
	}
}
