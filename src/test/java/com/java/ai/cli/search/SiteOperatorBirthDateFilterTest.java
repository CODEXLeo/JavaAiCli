package com.java.ai.cli.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * D-77, the 2026-11-29 12:59 run of "When was Ada Lovelace born?" (gpt-6-luna): the reference-site search
 * "site:en.wikipedia.org Ada Lovelace born" found 5 results, and the birth-date filter in the search tool dropped all of
 * them, because it read "site", "en" and "org" as words of the person's name.
 */
class SiteOperatorBirthDateFilterTest {

	private static final SearchResult WIKIPEDIA = new SearchResult("Ada Lovelace - Wikipedia", "https://en.wikipedia.org/wiki/Ada_Lovelace",
			"Augusta Ada King, Countess of Lovelace (née Byron; 10 December 1815 – 27 November 1852) was an English mathematician and writer.");

	@Test
	void aSiteOperatorIsNotPartOfTheName() {
		assertEquals(List.of(WIKIPEDIA), SearchQueryNormalizer.filterForIntent("site:en.wikipedia.org Ada Lovelace born", List.of(WIKIPEDIA)));
		assertEquals(List.of(WIKIPEDIA), SearchQueryNormalizer.filterForIntent("Ada Lovelace born site:britannica.com", List.of(WIKIPEDIA)));
	}

	@Test
	void theNameStillHasToMatch() {
		assertTrue(SearchQueryNormalizer.filterForIntent("site:en.wikipedia.org Alan Turing born", List.of(WIKIPEDIA)).isEmpty());
	}

	@Test
	void operatorsAndDomainsAreRemoved() {
		assertEquals("Ada Lovelace born", SearchQueryNormalizer.withoutOperators("site:en.wikipedia.org Ada Lovelace born"));
		assertEquals("Kalam birthday", SearchQueryNormalizer.withoutOperators("Kalam birthday -site:pinterest.com https://x.org/a presidentofindia.nic.in"));
	}
}
