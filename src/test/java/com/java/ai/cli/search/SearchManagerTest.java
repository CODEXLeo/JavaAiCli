package com.java.ai.cli.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.exception.SearchException;

class SearchManagerTest {

	@Test
	void defaultEngineShouldBeUsed() {
		SearchEngine engine = new FakeSearchEngine("google", request -> List.of(new SearchResult("Java documentation", "https://docs.oracle.com/", "Official Java documentation")));
		SearchManager manager = new SearchManager(List.of(engine), "google", 5);
		SearchResponse response = manager.search("java");
		assertEquals("google", response.engine());
		assertEquals("java", response.query());
	}

	@Test
	void explicitEngineShouldBeUsed() {
		SearchEngine google = new FakeSearchEngine("google", request -> List.of());
		SearchEngine bing = new FakeSearchEngine("bing", request -> List.of(new SearchResult("Java documentation", "https://docs.oracle.com/", "Official Java documentation")));
		SearchManager manager = new SearchManager(List.of(google, bing), "google", 5);
		SearchResponse response = manager.search("bing", "java");
		assertEquals("bing", response.engine());
	}

	@Test
	void unknownEngineShouldFail() {
		SearchManager manager = new SearchManager(List.of(new FakeSearchEngine("google", request -> List.of())), "google", 5);
		SearchException exception = assertThrows(SearchException.class, () -> manager.search("unknown", "java"));
		assertEquals("Unknown search engine: unknown", exception.getMessage());
	}

	@Test
	void googleFailureShouldFallBackToBing() {
		AtomicInteger googleCalls = new AtomicInteger();
		AtomicInteger bingCalls = new AtomicInteger();
		SearchEngine google = new SearchEngine() {

			@Override
			public String name() {
				return "google";
			}

			@Override
			public SearchResponse search(SearchRequest request) {
				googleCalls.incrementAndGet();
				throw new SearchException("Google is blocked");
			}
		};
		SearchEngine bing = new FakeSearchEngine("bing", request -> {
			bingCalls.incrementAndGet();
			return List.of(new SearchResult("Java SE 25 Release Notes", "https://docs.oracle.com/en/java/javase/25/" + "release-notes/", "Release notes for Java SE 25"));
		});
		SearchManager manager = new SearchManager(List.of(google, bing), "google", 5);
		SearchResponse response = manager.searchWithFallback("google", new SearchRequest("Java 25 release notes", 5));
		assertEquals(1, googleCalls.get());
		assertEquals(1, bingCalls.get());
		assertEquals("bing", response.engine());
		assertFalse(response.isEmpty());
		assertEquals("Java SE 25 Release Notes", response.results().getFirst().title());
	}

	@Test
	void irrelevantGoogleResultsShouldTriggerBingFallback() {
		AtomicInteger bingCalls = new AtomicInteger();
		SearchEngine google = new FakeSearchEngine("google", request -> List.of(new SearchResult("Java Tutorial", "https://www.w3schools.com/java/", "General Java programming tutorial"),
				new SearchResult("Download Java", "https://www.java.com/download/", "Download Java software")));
		SearchEngine bing = new FakeSearchEngine("bing", request -> {
			bingCalls.incrementAndGet();
			return List.of(new SearchResult("Java SE 25 Release Notes", "https://docs.oracle.com/en/java/javase/25/" + "release-notes/", "Java SE 25 release notes and changes"));
		});
		SearchManager manager = new SearchManager(List.of(google, bing), "google", 5);
		SearchResponse response = manager.searchWithFallback("google", new SearchRequest("Java 25 release notes", 5));
		assertEquals(1, bingCalls.get());
		assertEquals("bing", response.engine());
		assertFalse(response.isEmpty());
		assertTrue(response.results().getFirst().title().contains("Release Notes"));
	}

	@Test
	void unrelatedResultsShouldBeFilteredOut() {
		SearchEngine bing = new FakeSearchEngine("bing", request -> List.of(new SearchResult("Cooking recipes", "https://example.com/recipes", "Ideas for dinner")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("Java 25 release notes", 5));
		assertEquals("bing", response.engine());
		assertTrue(response.isEmpty());
	}

	@Test
	void fallbackShouldNotChangeDefaultEngine() {
		SearchEngine google = new FakeSearchEngine("google", request -> List.of());
		SearchEngine bing = new FakeSearchEngine("bing",
				request -> List.of(new SearchResult("Java 25 Release Notes", "https://docs.oracle.com/en/java/javase/25/" + "release-notes/", "Java 25 release notes")));
		SearchManager manager = new SearchManager(List.of(google, bing), "google", 5);

		manager.searchWithFallback("google", new SearchRequest("Java 25 release notes", 5));

		assertEquals("google", manager.defaultEngine());
	}

	@Test
	void unknownDefaultEngineShouldFail() {
		assertThrows(SearchException.class, () -> new SearchManager(List.of(new FakeSearchEngine("google", request -> List.of())), "unknown", 5));
	}

	private interface ResultSupplier {

		List<SearchResult> get(SearchRequest request);
	}

	private static final class FakeSearchEngine implements SearchEngine {

		private final String name;
		private final ResultSupplier supplier;

		private FakeSearchEngine(String name, ResultSupplier supplier) {
			this.name = name;
			this.supplier = supplier;
		}

		@Override
		public String name() {
			return name;
		}

		@Override
		public SearchResponse search(SearchRequest request) {
			return new SearchResponse(name, request.query(), supplier.get(request));
		}
	}
}