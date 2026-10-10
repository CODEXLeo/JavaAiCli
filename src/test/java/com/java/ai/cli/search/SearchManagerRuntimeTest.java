package com.java.ai.cli.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.exception.SearchException;

class SearchManagerRuntimeTest {

	@Test
	void shouldSwitchDefaultSearchEngine() {
		SearchManager manager = new SearchManager(List.of(new FakeSearchEngine("google"), new FakeSearchEngine("bing"), new FakeSearchEngine("searxng")), "google", 5);
		assertEquals("google", manager.defaultEngine());
		manager.setDefaultEngine("bing");
		assertEquals("bing", manager.defaultEngine());
	}

	@Test
	void switchingSearchEngineShouldBeCaseInsensitive() {
		SearchManager manager = new SearchManager(List.of(new FakeSearchEngine("google"), new FakeSearchEngine("bing")), "google", 5);
		manager.setDefaultEngine("BING");
		assertEquals("bing", manager.defaultEngine());
	}

	@Test
	void automaticRoutingShouldSelectEngineByQuery() {
		SearchManager manager = new SearchManager(List.of(new FakeSearchEngine("google"), new FakeSearchEngine("bing"), new FakeSearchEngine("searxng")), "searxng", 5);
		assertEquals("bing", manager.engineForQuery("latest Java news today"));
		assertEquals("google", manager.engineForQuery("Spring Boot API documentation"));
	}

	@Test
	void disablingAutomaticRoutingShouldUseConfiguredDefault() {
		SearchManager manager = new SearchManager(List.of(new FakeSearchEngine("google"), new FakeSearchEngine("bing")), "google", 5);
		manager.setAutomaticRoutingEnabled(false);
		assertEquals("google", manager.engineForQuery("latest news today"));
	}

	@Test
	void switchingToUnknownEngineShouldFail() {

		SearchManager manager = new SearchManager(List.of(new FakeSearchEngine("google")), "google", 5);

		SearchException exception = assertThrows(SearchException.class, () -> manager.setDefaultEngine("unknown"));

		assertEquals("Unknown search engine: unknown", exception.getMessage());
	}

	private static final class FakeSearchEngine implements SearchEngine {

		private final String name;

		private FakeSearchEngine(String name) {
			this.name = name;
		}

		@Override
		public String name() {
			return name;
		}

		@Override
		public SearchResponse search(SearchRequest request) {
			return new SearchResponse(name, request.query(), List.of());
		}
	}
}