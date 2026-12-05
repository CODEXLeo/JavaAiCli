package com.java.ai.cli.console;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * The LaTeX a model writes by habit becomes plain text. The main fixture is a real answer from
 * qwen2.5-coder:3b ("how to find volume of cube?", 2026-12-02), shown raw in the terminal.
 */
class TerminalTextTest {

	@Test
	void displayFormulaFromTheCubeAnswer() {
		String raw = "\\[ \\text{Volume} = \\text{side}^3 \\]";
		assertEquals("Volume = side³", TerminalText.toPlainText(raw, true));
		assertEquals("Volume = side^3", TerminalText.toPlainText(raw, false));
	}

	@Test
	void workedExampleFromTheCubeAnswer() {
		String raw = "\\[ \\text{Volume} = 5 \\times 5 \\times 5 = 125 \\text{ cubic units} \\]";
		assertEquals("Volume = 5 × 5 × 5 = 125 cubic units", TerminalText.toPlainText(raw, true));
		assertEquals("Volume = 5 * 5 * 5 = 125 cubic units", TerminalText.toPlainText(raw, false));
	}

	@Test
	void inlineMathInsideASentenceKeepsTheWordsApart() {
		String raw = "This can be written as \\( \\text{side} \\times \\text{side} \\times \\text{side} \\).";
		assertEquals("This can be written as side × side × side.", TerminalText.toPlainText(raw, true));
	}

	@Test
	void displayMathOnItsOwnLineKeepsTheLineBreaks() {
		String raw = "the volume would be:\n\n\\[ \\text{Volume} = 5 \\times 5 \\times 5 \\]\n\nMake sure";
		assertEquals("the volume would be:\n\nVolume = 5 × 5 × 5\n\nMake sure", TerminalText.toPlainText(raw, true));
	}

	@Test
	void fractionsRootsAndComparisons() {
		assertEquals("1/2 × b × h", TerminalText.toPlainText("\\frac{1}{2} \\times b \\times h", true));
		assertEquals("(a + b)/2", TerminalText.toPlainText("\\frac{a + b}{2}", true));
		assertEquals("√(x) ≤ 3", TerminalText.toPlainText("\\sqrt{x} \\leq 3", true));
		assertEquals("sqrt(x) <= 3", TerminalText.toPlainText("\\sqrt{x} \\leq 3", false));
	}

	@Test
	void exponentsThatAreNotPlainNumbersKeepTheCaret() {
		assertEquals("x^(n + 1)", TerminalText.toPlainText("x^{n + 1}", true));
		assertEquals("2¹⁰", TerminalText.toPlainText("2^{10}", true));
	}

	@Test
	void boxedAnswerFromTheProfitAnswerKeepsOnlyTheValue() {
		// qwen2.5-coder:3b, cost price question, 2026-12-05
		assertEquals("The value of x is 12.", TerminalText.toPlainText("The value of x is \\boxed{12}.", true));
		assertEquals("1/2", TerminalText.toPlainText("\\boxed{\\frac{1}{2}}", true));
	}

	@Test
	void ordinaryTextIsUnchanged() {
		String text = "Copy C:\\Users\\swata\\.env, it costs $5, and Java 25 is current.";
		assertEquals(text, TerminalText.toPlainText(text, true));
	}

	@Test
	void unknownCommandsAreLeftAsTheyAre() {
		assertEquals("\\mathcal{F} × 2", TerminalText.toPlainText("\\mathcal{F} \\times 2", true));
	}
}
