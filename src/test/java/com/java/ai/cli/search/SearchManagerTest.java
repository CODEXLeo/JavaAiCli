package com.java.ai.cli.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.exception.SearchException;

class SearchManagerTest {

	@Test
	void defaultEngineShouldBeUsed() {
		SearchEngine engine = new FakeSearchEngine("google");
		SearchManager manager = new SearchManager(List.of(engine), "google", 5);
		SearchResponse response = manager.search("java");
		assertEquals("google", response.engine());
		assertEquals("java", response.query());
	}

	@Test
	void explicitEngineShouldBeUsed() {
		SearchEngine google = new FakeSearchEngine("google");

		SearchEngine bing = new FakeSearchEngine("bing");
		SearchManager manager = new SearchManager(List.of(google, bing), "google", 5);
		SearchResponse response = manager.search("bing", "java");
		assertEquals("bing", response.engine());
	}

	@Test
	void unknownEngineShouldFail() {
		SearchManager manager = new SearchManager(List.of(new FakeSearchEngine("google")), "google", 5);
		SearchException exception = assertThrows(SearchException.class, () -> manager.search("unknown", "java"));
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

			return new SearchResponse(name, request.query(), List.of(new SearchResult("Test result", "https://example.com", "Test snippet")));
		}
	}
}