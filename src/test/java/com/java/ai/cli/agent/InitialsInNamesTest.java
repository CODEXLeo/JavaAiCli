package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.model.Message;
import com.java.ai.cli.source.NameMatching;

/** D-75, the 2026-11-29 held-out run: "APJ Abdul Kalam birthday" was refused by every model. */
class InitialsInNamesTest {

	@Test
	void initialismsMatchInitialsAndWrittenOutNames() {
		assertTrue(NameMatching.containsName("a p j abdul kalam wikipedia", "apj"));
		assertTrue(NameMatching.containsName("dr avul pakir jainulabdeen abdul kalam", "apj"));
		assertTrue(NameMatching.containsName("j r r tolkien", "jrr"));
		assertFalse(NameMatching.containsName("a pakistani journalist", "apj"), "a one-letter word is not a written-out name");
		assertFalse(NameMatching.containsName("abdul kalam technical university", "apj"));
		assertFalse(NameMatching.containsName("kalamazoo", "kalam"));
	}

	/** The Government of India's profile, as the 2026-11-29 search returned it (http, title with "A.P.J."). */
	@Test
	void theGovernmentProfileProvesTheDate() {
		String page = "URL: http://presidentofindia.nic.in/dr-apj-abdul-kalam-profile\nHTTP status: 200\nTitle: DR. A.P.J. Abdul Kalam | President of India\n\n"
				+ "Born on 15th October 1931 at Rameswaram in Tamil Nadu, Dr. Avul Pakir Jainulabdeen Abdul Kalam, specialized in Aeronautical Engineering from Madras Institute of Technology.";
		String guarded = ResearchAnswerGuard.guard("APJ Abdul Kalam birthday", "He was born on 15 October 1931.", List.of(Message.tool(page)));
		assertTrue(guarded.contains("15 October 1931"), guarded);
		assertFalse(guarded.startsWith("I couldn't verify"), guarded);
	}

	/** Wikipedia's infobox, as page text: "Born Avul Pakir Jainulabdeen Abdul Kalam 15 October 1931 Rameswaram". */
	@Test
	void wikipediasInfoboxProvesTheDate() {
		String page = "URL: https://en.wikipedia.org/wiki/A._P._J._Abdul_Kalam\nHTTP status: 200\nTitle: A. P. J. Abdul Kalam - Wikipedia\n\n"
				+ "11th President of India In office 25 July 2002 – 25 July 2007\nBorn Avul Pakir Jainulabdeen Abdul Kalam 15 October 1931 Rameswaram, Madras Presidency, British India";
		String guarded = ResearchAnswerGuard.guard("APJ Abdul Kalam birthday", "He was born on 15 October 1931.", List.of(Message.tool(page)));
		assertTrue(guarded.contains("15 October 1931") && !guarded.startsWith("I couldn't verify"), guarded);
	}
}
