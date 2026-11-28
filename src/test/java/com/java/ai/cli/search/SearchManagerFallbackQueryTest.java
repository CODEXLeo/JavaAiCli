package com.java.ai.cli.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.exception.SearchException;

class SearchManagerFallbackQueryTest {

	@Test
	void blockedGoogleAndIrrelevantBingUseDistinctTopicPreservingFallbackQueries() {
		List<String> engines = new ArrayList<>();
		List<String> providerQueries = new ArrayList<>();
		SearchEngine google = engine("google", engines, providerQueries, true, List.of());
		SearchEngine bing = engine("bing", engines, providerQueries, false, List.of(new SearchResult("Cooking recipes", "https://example.org/recipes", "Dinner ideas.")));

		SearchEngine duckDuckGo = engine("duckduckgo", engines, providerQueries, false,
				List.of(new SearchResult("Subhas Chandra Bose biography", "https://en.wikipedia.org/wiki/Subhas_Chandra_Bose", "Subhas Chandra Bose was born on 23 January 1897.")));
		SearchManager manager = new SearchManager(List.of(google, bing, duckDuckGo), "google", 5);
		SearchResponse response = manager.searchWithFallback("google", new SearchRequest("Netaji birthday search web", 5));
		assertEquals(List.of("google", "bing", "duckduckgo"), engines);
		assertEquals("Netaji birthday search web", response.query());
		assertFalse(response.isEmpty());
		assertTrue(providerQueries.get(1).contains("Netaji"), "keeps the name the user gave");
		assertTrue(providerQueries.get(1).contains("biography"));
		assertTrue(providerQueries.get(2).contains("Netaji"));
		assertNotEquals(providerQueries.get(1), providerQueries.get(2));
	}

	private static SearchEngine engine(String name, List<String> calls, List<String> queries, boolean fail, List<SearchResult> results) {
		return new SearchEngine() {

			@Override
			public String name() {
				return name;
			}

			@Override
			public SearchResponse search(SearchRequest request) {
				calls.add(name);
				queries.add(request.query());
				if (fail) {
					throw new SearchException(name + " blocked");
				}
				return new SearchResponse(name, request.query(), results);
			}
		};
	}
}