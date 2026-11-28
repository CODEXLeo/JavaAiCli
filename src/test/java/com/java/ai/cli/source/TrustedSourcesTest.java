package com.java.ai.cli.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.junit.jupiter.api.Test;

class TrustedSourcesTest {

	@Test
	void everyNamedListLoadsFromTheResource() {
		for (String name : new String[] { TrustedSources.SEARCH, TrustedSources.BIOGRAPHY, TrustedSources.TECH_NEWS, TrustedSources.SPORTS_RESULTS }) {
			assertFalse(TrustedSources.list(name).isEmpty(), name);
		}
	}

	@Test
	void hostMatchesEntriesAndSubdomainsButNotLookAlikes() {
		assertTrue(TrustedSources.hostMatches(TrustedSources.BIOGRAPHY, "www.britannica.com"));
		assertTrue(TrustedSources.hostMatches(TrustedSources.BIOGRAPHY, "britannica.com"));
		assertTrue(TrustedSources.hostMatches(TrustedSources.BIOGRAPHY, "www.loc.gov"));
		assertFalse(TrustedSources.hostMatches(TrustedSources.BIOGRAPHY, "notbritannica.com"));
		assertFalse(TrustedSources.urlMatches(TrustedSources.SPORTS_RESULTS, "not a url"));
		assertTrue(TrustedSources.urlMatches(TrustedSources.SPORTS_RESULTS, "https://www.fifa.com/en/tournaments"));
	}

	@Test
	void parseLowercasesAndIgnoresUnknownLists() {
		var lists = TrustedSources.parse("{\"lists\":{\"x\":[\" Example.COM \"]}}");
		assertEquals(Set.of("example.com"), lists.get("x"));
		assertTrue(TrustedSources.list("no-such-list").isEmpty());
	}
}
