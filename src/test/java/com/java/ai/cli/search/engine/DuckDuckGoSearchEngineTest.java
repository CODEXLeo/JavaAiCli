package com.java.ai.cli.search.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.SearchConfig;
import com.java.ai.cli.exception.SearchException;
import com.java.ai.cli.search.SearchRequest;
import com.java.ai.cli.search.SearchResponse;
import com.sun.net.httpserver.HttpServer;

class DuckDuckGoSearchEngineTest {

	@Test
	void parsesHtmlResultsAndResolvesDuckDuckGoRedirects() throws IOException {
		String html = """
				<!doctype html>
				<html><body>
				  <div class="result results_links results_links_deep web-result">
				    <a class="result__a" href="https://en.wikipedia.org/wiki/Subhas_Chandra_Bose">Netaji Subhas Chandra Bose</a>
				    <a class="result__snippet">Subhas Chandra Bose was born on 23 January 1897.</a>
				  </div>
				  <div class="result results_links results_links_deep web-result">
				    <a class="result__a" href="/l/?uddg=https%3A%2F%2Fwww.britannica.com%2Fbiography%2FSubhas-Chandra-Bose&amp;rut=abc">Subhas Chandra Bose | Biography</a>
				    <a class="result__snippet">Biography and details about the Indian independence leader.</a>
				  </div>
				</body></html>
				""";
		SearchResponse response = search(html, "Netaji birthday");
		assertEquals("duckduckgo", response.engine());
		assertEquals("Netaji birthday", response.query());
		assertEquals(2, response.results().size());
		assertEquals("Netaji Subhas Chandra Bose", response.results().get(0).title());
		assertEquals("https://en.wikipedia.org/wiki/Subhas_Chandra_Bose", response.results().get(0).url());
		assertTrue(response.results().get(0).snippet().contains("23 January 1897"));
		assertEquals("https://www.britannica.com/biography/Subhas-Chandra-Bose", response.results().get(1).url());
	}

	@Test
	void throwsSearchExceptionWhenProviderReturnsAnAntiBotChallenge() throws IOException {
		String challenge = """
				<!doctype html><html><head><title>DuckDuckGo</title></head>
				<body><form id="challenge-form"><h1>Unfortunately, bots use DuckDuckGo too.</h1>
				<p>Please complete the security challenge to continue.</p></form></body></html>
				""";
		SearchException exception = assertThrows(SearchException.class, () -> search(challenge, "Netaji birthday"));
		assertTrue(exception.getMessage().toLowerCase().contains("duckduckgo") || exception.getMessage().toLowerCase().contains("challenge") || exception.getMessage().toLowerCase().contains("result"));
	}

	@Test
	void returnsAnEmptyResultListForAnExplicitNoResultsPage() throws IOException {
		String noResults = """
				<!doctype html><html><body>
				  <div class="no-results">No results found for your search.</div>
				</body></html>
				""";
		SearchResponse response = search(noResults, "a query with no results");
		assertEquals("duckduckgo", response.engine());
		assertTrue(response.results().isEmpty());
	}

	private SearchResponse search(String responseBody, String query) throws IOException {
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/search", exchange -> {
			byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
			exchange.sendResponseHeaders(200, body.length);
			try (OutputStream output = exchange.getResponseBody()) {
				output.write(body);
			}
		});
		server.start();
		try {
			String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/search";
			SearchConfig configuration = new SearchConfig("google", "http://127.0.0.1/unused-google", "http://127.0.0.1/unused-bing", "http://127.0.0.1/unused-searxng", "JavaAiCli-test", 5, 5);
			return new DuckDuckGoSearchEngine(configuration, endpoint).search(new SearchRequest(query, 5));
		} finally {
			server.stop(0);
		}
	}
}
