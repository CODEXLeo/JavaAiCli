package com.java.ai.cli.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.exception.SearchException;

class SearchManagerDuckDuckGoFallbackTest {

	@Test
	void fallsBackToDuckDuckGoWhenGoogleAndBingFail() {
		List<String> calls = new ArrayList<>();
		SearchEngine google = failingEngine("google", calls, "Google returned an anti-automation page");
		SearchEngine bing = failingEngine("bing", calls, "Bing returned a security challenge");
		SearchEngine duckDuckGo = new FakeSearchEngine("duckduckgo", calls,
				List.of(new SearchResult("Netaji Subhas Chandra Bose Birthday", "https://en.wikipedia.org/wiki/Subhas_Chandra_Bose", "Subhas Chandra Bose was born on 23 January 1897.")));
		SearchEngine searxng = new FakeSearchEngine("searxng", calls, List.of());
		SearchManager manager = new SearchManager(List.of(google, bing, duckDuckGo, searxng), "google", 5);
		SearchResponse response = manager.searchWithFallback("google", new SearchRequest("Netaji birthday", 5));
		assertEquals(List.of("google", "bing", "duckduckgo"), calls);
		assertEquals("duckduckgo", response.engine());
		assertEquals("Netaji birthday", response.query());
		assertFalse(response.isEmpty());
		assertEquals("Netaji Subhas Chandra Bose Birthday", response.results().getFirst().title());
	}

	@Test
	void continuesToDuckDuckGoWhenBingIsNotRegistered() {
		List<String> calls = new ArrayList<>();
		SearchEngine google = failingEngine("google", calls, "Google blocked");
		SearchEngine duckDuckGo = new FakeSearchEngine("duckduckgo", calls,
				List.of(new SearchResult("Netaji birthday", "https://en.wikipedia.org/wiki/Subhas_Chandra_Bose", "Birth date and biography of Netaji.")));
		SearchEngine searxng = new FakeSearchEngine("searxng", calls, List.of());
		SearchManager manager = new SearchManager(List.of(google, duckDuckGo, searxng), "google", 5);
		SearchResponse response = manager.searchWithFallback("google", new SearchRequest("Netaji birthday", 5));
		assertEquals(List.of("google", "duckduckgo"), calls);
		assertEquals("duckduckgo", response.engine());
		assertFalse(response.isEmpty());
	}

	@Test
	void reportsFailureWhenAllRegisteredProvidersFail() {
		List<String> calls = new ArrayList<>();
		SearchManager manager = new SearchManager(List.of(failingEngine("google", calls, "Google blocked"), failingEngine("bing", calls, "Bing blocked"),
				failingEngine("duckduckgo", calls, "DuckDuckGo challenge"), failingEngine("searxng", calls, "SearXNG unavailable")), "google", 5);
		SearchException exception = assertThrows(SearchException.class, () -> manager.searchWithFallback("google", new SearchRequest("Netaji birthday", 5)));
		assertEquals(List.of("google", "bing", "duckduckgo", "searxng"), calls);
		assertTrueContains(exception.getMessage(), "Google");
		assertTrueContains(exception.getMessage(), "Bing");
		assertTrueContains(exception.getMessage(), "DuckDuckGo");
	}

	@Test
	void biographyRanksAheadOfUnrelatedAnnouncementForBirthdayQuery() {
		List<String> calls = new ArrayList<>();
		SearchEngine google = new FakeSearchEngine("google", calls,
				List.of(new SearchResult("James Gosling Community Event Announcement", "https://example.org/events/james-gosling", "Announcement about a Java community event featuring James Gosling."),
						new SearchResult("James Gosling Biography", "https://example.org/people/james-gosling", "Biography of James Gosling, including his birth date and career.")));
		SearchManager manager = new SearchManager(List.of(google), "google", 5);
		SearchResponse response = manager.searchWithFallback("google", new SearchRequest("James Gosling birthday", 5));
		assertFalse(response.isEmpty());
		assertEquals("James Gosling Biography", response.results().getFirst().title());
	}

	@Test
	void androidVersionSpecificPageRanksAheadOfGeneralLandingPage() {
		List<String> calls = new ArrayList<>();
		SearchEngine google = new FakeSearchEngine("google", calls, List.of(new SearchResult("Android", "https://www.android.com/", "Discover Android features, devices, apps, and the Android platform."),
				new SearchResult("Android Versions", "https://developer.android.com/about/versions", "Official Android version information, platform releases, and release details.")));
		SearchManager manager = new SearchManager(List.of(google), "google", 5);
		SearchResponse response = manager.searchWithFallback("google", new SearchRequest("latest Android version", 5));
		assertFalse(response.isEmpty());
		assertEquals("Android Versions", response.results().getFirst().title());
	}

	private static SearchEngine failingEngine(String name, List<String> calls, String message) {
		return new SearchEngine() {

			@Override
			public String name() {
				return name;
			}

			@Override
			public SearchResponse search(SearchRequest request) {
				calls.add(name);
				throw new SearchException(message);
			}
		};
	}

	private static final class FakeSearchEngine implements SearchEngine {

		private final String name;
		private final List<String> calls;
		private final List<SearchResult> results;

		private FakeSearchEngine(String name, List<String> calls, List<SearchResult> results) {
			this.name = name;
			this.calls = calls;
			this.results = results;
		}

		@Override
		public String name() {
			return name;
		}

		@Override
		public SearchResponse search(SearchRequest request) {
			calls.add(name);
			return new SearchResponse(name, request.query(), results);
		}
	}

	private static void assertTrueContains(String actual, String expected) {
		org.junit.jupiter.api.Assertions.assertTrue(actual != null && actual.contains(expected), () -> "Expected message to contain '" + expected + "' but was: " + actual);
	}
}
