package com.java.ai.cli.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.SearchConfig;
import com.java.ai.cli.security.SecretConfig;
import com.java.ai.cli.exception.SearchException;
import com.java.ai.cli.security.SecretManager;

/** Keyed search APIs are tried before the scraped engines; scraped engines remain the fallback. */
class SearchManagerApiOrderTest {

	private static final String QUERY = "FIFA World Cup 2026 final result";
	private static final SearchResult FIFA = new SearchResult("FIFA World Cup 2026 final result and report", "https://www.fifa.com/en/tournaments/mens/worldcup/canadamexicousa2026/final",
			"World Cup 2026 final result");

	@Test
	void apiIsTriedBeforeTheSelectedScrapedEngine() {
		List<String> calls = new ArrayList<>();
		SearchManager manager = new SearchManager(List.of(engine("google", calls, request -> {
			throw new SearchException("Google returned a challenge page");
		}), engine("tavily", calls, request -> List.of(FIFA))), "google", 5);
		SearchResponse response = manager.searchWithProviderFallback("google", new SearchRequest(QUERY, 5));
		assertEquals("tavily", response.engine());
		assertEquals(List.of("tavily"), calls, "google is not called when the API already answered");
	}

	@Test
	void scrapedEnginesStillRunWhenTheApiFails() {
		List<String> calls = new ArrayList<>();
		SearchManager manager = new SearchManager(List.of(engine("google", calls, request -> List.of(FIFA)), engine("tavily", calls, request -> {
			throw new SearchException("Search API rate limit or monthly quota reached (HTTP 429).");
		})), "google", 5);
		SearchResponse response = manager.searchWithProviderFallback("google", new SearchRequest(QUERY, 5));
		assertEquals("google", response.engine());
		assertEquals(List.of("tavily", "google"), calls);
	}

	@Test
	void apiEnginesAreRegisteredOnlyWhenTheirKeyIsSet() {
		SearchConfig config = new SearchConfig("google", "https://www.google.com/search", "https://www.bing.com/search", "http://localhost:8080/search", "JavaAiCli/test", 5, 5);
		SecretConfig secrets = new SecretConfig("environment", Map.of(SearchManager.TAVILY_SECRET, "TAVILY_API_KEY", SearchManager.BRAVE_SECRET, "BRAVE_SEARCH_API_KEY"));
		assertTrue(new SearchManager(config, new SecretManager(secrets, Map.of())).apiEngines().isEmpty());
		SearchManager withTavily = new SearchManager(config, new SecretManager(secrets, Map.of("TAVILY_API_KEY", "tvly-x")));
		assertEquals(List.of("tavily"), withTavily.apiEngines());
		assertTrue(withTavily.supports("tavily"));
		assertFalse(withTavily.supports("brave"));
		SearchManager withBoth = new SearchManager(config, new SecretManager(secrets, Map.of("TAVILY_API_KEY", "tvly-x", "BRAVE_SEARCH_API_KEY", "b-x")));
		assertEquals(List.of("tavily", "brave"), withBoth.apiEngines());
	}

	private static SearchEngine engine(String name, List<String> calls, Function<SearchRequest, List<SearchResult>> results) {
		return new SearchEngine() {
			@Override
			public String name() {
				return name;
			}

			@Override
			public SearchResponse search(SearchRequest request) {
				calls.add(name);
				return new SearchResponse(name, request.query(), results.apply(request));
			}
		};
	}
}
