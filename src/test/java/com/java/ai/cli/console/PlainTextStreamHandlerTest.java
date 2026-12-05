package com.java.ai.cli.console;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.model.ToolCall;

/**
 * Streaming delivers text in arbitrary pieces; the result on screen must not depend on where
 * the pieces were cut, and code must come through untouched.
 */
class PlainTextStreamHandlerTest {

	/** The answer qwen2.5-coder:3b gave to "how to find volume of cube?" (2026-12-02). */
	private static final String CUBE_ANSWER = """
			To find the volume of a cube, you can use the following formula:

			\\[ \\text{Volume} = \\text{side}^3 \\]

			2. **Cube the side length**: Once you have the side length, multiply it by itself twice. \
			This can be written as \\( \\text{side} \\times \\text{side} \\times \\text{side} \\).

			For example, if the side length of the cube is 5 units, then the volume would be:

			\\[ \\text{Volume} = 5 \\times 5 \\times 5 = 125 \\text{ cubic units} \\]
			""";

	private static final String CUBE_ANSWER_ON_SCREEN = """
			To find the volume of a cube, you can use the following formula:

			Volume = side³

			2. **Cube the side length**: Once you have the side length, multiply it by itself twice. \
			This can be written as side × side × side.

			For example, if the side length of the cube is 5 units, then the volume would be:

			Volume = 5 × 5 × 5 = 125 cubic units
			""";

	@Test
	void theCubeAnswerComesOutTheSameWhereverTheStreamIsCut() {
		for (int pieceLength = 1; pieceLength <= 12; pieceLength++) {
			assertEquals(CUBE_ANSWER_ON_SCREEN, stream(CUBE_ANSWER, pieceLength, true), "piece length " + pieceLength);
		}
	}

	/** Part of qwen2.5-coder:3b's answer to the cost price question (2026-12-05): display math on its own lines. */
	private static final String PROFIT_ANSWER = """
			2. **Relationship Between CP and SP:**
			   - According to the problem, the cost price of 15 articles is equal to the selling price of x articles.
			   \\[
			   15 \\cdot CP = x \\cdot SP
			   \\]

			3. **Profit Percentage:**
			   - The profit is 25%.
			```python
			def cost(sp):
			    return sp / 1.25


			print(cost(15))
			```
			The value of x is \\boxed{12}.
			""";

	/** One blank line where the delimiters stood, indentation of real text kept, code untouched. */
	private static final String PROFIT_ANSWER_ON_SCREEN = """
			2. **Relationship Between CP and SP:**
			   - According to the problem, the cost price of 15 articles is equal to the selling price of x articles.

			15 · CP = x · SP

			3. **Profit Percentage:**
			   - The profit is 25%.
			```python
			def cost(sp):
			    return sp / 1.25


			print(cost(15))
			```
			The value of x is 12.
			""";

	@Test
	void displayMathOnItsOwnLinesLeavesOneBlankLineWhereverTheStreamIsCut() {
		for (int pieceLength = 1; pieceLength <= 12; pieceLength++) {
			assertEquals(PROFIT_ANSWER_ON_SCREEN, stream(PROFIT_ANSWER, pieceLength, true), "piece length " + pieceLength);
		}
	}

	@Test
	void aCommandSplitAcrossPiecesIsStillConverted() {
		assertEquals("5 × 5 = 25", stream(List.of("5 \\ti", "mes 5 = 25"), true));
		assertEquals("125 cubic units now", stream(List.of("125 \\text{cub", "ic units} now"), true));
	}

	@Test
	void codeBlocksAndInlineCodeAreNotConverted() {
		String text = "Area is r^2.\n```java\nint mask = flags^2; // \\times stays\n```\nUse `a^2` for XOR, not 2^3.";
		String expected = "Area is r².\n```java\nint mask = flags^2; // \\times stays\n```\nUse `a^2` for XOR, not 2³.";
		for (int pieceLength = 1; pieceLength <= 6; pieceLength++) {
			assertEquals(expected, stream(text, pieceLength, true), "piece length " + pieceLength);
		}
	}

	@Test
	void textBeforeAToolCallIsPrintedBeforeIt() {
		List<String> events = new ArrayList<>();
		PlainTextStreamHandler handler = new PlainTextStreamHandler(recorder(events), true);
		handler.onText("Searching for x^2");
		handler.onToolCall(new ToolCall("call-1", "web_search", "{}"));
		assertEquals("Searching for x²[tool web_search]", String.join("", events));
		assertEquals("[tool web_search]", events.get(events.size() - 1));
	}

	@Test
	void asciiConsolesGetAsciiSymbols() {
		assertEquals("Volume = 5 * 5 * 5 = 125", stream(List.of("\\[ \\text{Volume} = 5 \\times 5 \\times 5 = 125 \\]"), false));
	}

	private static String stream(String text, int pieceLength, boolean unicode) {
		List<String> pieces = new ArrayList<>();
		for (int i = 0; i < text.length(); i += pieceLength) {
			pieces.add(text.substring(i, Math.min(text.length(), i + pieceLength)));
		}
		return stream(pieces, unicode);
	}

	private static String stream(List<String> pieces, boolean unicode) {
		List<String> events = new ArrayList<>();
		PlainTextStreamHandler handler = new PlainTextStreamHandler(recorder(events), unicode);
		pieces.forEach(handler::onText);
		handler.flush();
		return String.join("", events);
	}

	private static ModelStreamHandler recorder(List<String> events) {
		return new ModelStreamHandler() {
			@Override
			public void onText(String text) {
				events.add(text);
			}

			@Override
			public void onToolCall(ToolCall toolCall) {
				events.add("[tool " + toolCall.name() + "]");
			}
		};
	}
}
