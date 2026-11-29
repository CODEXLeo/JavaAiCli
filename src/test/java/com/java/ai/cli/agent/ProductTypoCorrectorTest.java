package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** D-72. */
class ProductTypoCorrectorTest {

	private static String correct(String input) {
		return ProductTypoCorrector.correct(IntentTypoCorrector.correct(input));
	}

	@Test
	void theHeldOutQuestion() {
		assertEquals("latest java version", correct("latset jva verison"));
	}

	@Test
	void shortAndLongNames() {
		assertEquals("latest java version", correct("latest jav version"));
		assertEquals("maven latest release", correct("mavn latest release"));
		assertEquals("Python latest version", correct("Pyhton latest version"));
		assertEquals("latest kubernetes version", correct("latest kubernets version"));
		assertEquals("latest docker version", correct("latest dokcer version"));
	}

	@Test
	void englishWordsNextToProductNamesAreKept() {
		assertEquals("rest api latest version", correct("rest api latest version"));
		assertEquals("latest version of none", correct("latest version of none"));
		assertEquals("latest grade version", correct("latest grade version"));
	}

	@Test
	void onlyVersionQuestionsWithoutALiteralProduct() {
		assertEquals("who is jva", correct("who is jva"));
		assertEquals("latest node version", correct("latest node version"));
		assertEquals("latest jdk version", correct("latest jdk version"), "jdk is a Java alias, not a typo");
	}

	@Test
	void theBirthDateSourceCheckJudgesTheHostNotTheScheme() {
		// D-71: search engines return the Government of India's pages as http:// URLs.
		assertTrue(ResearchAnswerGuard.isTrustedBirthDateSourceUrl("http://presidentofindia.nic.in/dr-apj-abdul-kalam-profile"));
		assertTrue(ResearchAnswerGuard.isTrustedBirthDateSourceUrl("https://www.presidentofindia.gov.in/former-president/dr-apj-abdul-kalam"));
		assertFalse(ResearchAnswerGuard.isTrustedBirthDateSourceUrl("http://rocketreach.co/dr-apj-abdul-kalam"));
		assertFalse(ResearchAnswerGuard.isTrustedBirthDateSourceUrl("ftp://en.wikipedia.org/wiki/A._P._J._Abdul_Kalam"));
	}
}
