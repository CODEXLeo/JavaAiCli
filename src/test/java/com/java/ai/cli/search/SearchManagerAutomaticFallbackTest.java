package com.java.ai.cli.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.exception.SearchException;

/**
 * Regression tests for automatic provider selection and fallback after provider
 * failure/irrelevance.
 */
class SearchManagerAutomaticFallbackTest {

	@Test
	void automaticallyRoutedBingSearchFallsBackToGoogleWhenBingFails() {
		List<String> calls = new ArrayList<>();
		SearchEngine bing = new SearchEngine() {

			@Override
			public String name() {
				return "bing";
			}

			@Override
			public SearchResponse search(SearchRequest request) {
				calls.add("bing");
				throw new SearchException("Bing challenge page");
			}
		};
		SearchEngine google = engine("google", calls, List.of(new SearchResult("Latest Java news today", "https://openjdk.org/", "Latest Java news and updates today.")));
		SearchManager manager = new SearchManager(List.of(bing, google), "google", 5);
		SearchResponse response = manager.searchWithFallback("latest Java news today");
		assertEquals(List.of("bing", "google"), calls);
		assertEquals("google", response.engine());
		assertFalse(response.isEmpty());
	}

	@Test
	void fallsBackWhenPrimaryProviderReturnsOnlyIrrelevantResults() {
		List<String> calls = new ArrayList<>();
		SearchEngine bing = engine("bing", calls, List.of(new SearchResult("Cooking recipes", "https://example.org/recipes", "Dinner ideas.")));
		SearchEngine google = engine("google", calls, List.of(new SearchResult("PostgreSQL latest stable release", "https://www.postgresql.org/", "PostgreSQL 18.1 is the latest stable release.")));
		SearchManager manager = new SearchManager(List.of(bing, google), "google", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("latest PostgreSQL version", 5));
		assertEquals(List.of("bing", "google"), calls);
		assertEquals("google", response.engine());
		assertFalse(response.isEmpty());
		assertEquals("PostgreSQL latest stable release", response.results().getFirst().title());
	}

	@Test
	void doesNotCallProvidersAfterTheFirstRelevantFallbackResult() {
		List<String> calls = new ArrayList<>();
		SearchEngine bing = engine("bing", calls, List.of());
		SearchEngine google = engine("google", calls, List.of(new SearchResult("PostgreSQL latest stable release", "https://www.postgresql.org/", "PostgreSQL 18.1 is the latest stable release.")));
		AtomicInteger duckDuckGoCalls = new AtomicInteger();
		SearchEngine duckDuckGo = new SearchEngine() {

			@Override
			public String name() {
				return "duckduckgo";
			}

			@Override
			public SearchResponse search(SearchRequest request) {
				duckDuckGoCalls.incrementAndGet();
				return new SearchResponse(name(), request.query(), List.of());
			}
		};
		SearchManager manager = new SearchManager(List.of(bing, google, duckDuckGo), "google", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("latest PostgreSQL version", 5));
		assertEquals(List.of("bing", "google"), calls);
		assertEquals(0, duckDuckGoCalls.get());
		assertFalse(response.isEmpty());
	}

	private static SearchEngine engine(String name, List<String> calls, List<SearchResult> results) {
		return new SearchEngine() {

			@Override
			public String name() {
				return name;
			}

			@Override
			public SearchResponse search(SearchRequest request) {
				calls.add(name);
				return new SearchResponse(name, request.query(), results);
			}
		};
	}
}
