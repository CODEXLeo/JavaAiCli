
package com.java.ai.cli.search.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.SearchConfig;
import com.java.ai.cli.search.SearchRequest;
import com.java.ai.cli.search.SearchResponse;
import com.sun.net.httpserver.HttpServer;

class GoogleSearchEngineTest {

	@Test
	void excludesRegionalGoogleSearchPagesAndResolvesRedirectsToTheActualSource() throws IOException {
		String html = """
				<html><body>
				<a href="https://www.google.co.in/search?q=james+gosling+birthday">James Gosling birthday search</a>
				<a href="/url?sa=t&amp;q=https%3A%2F%2Fen.wikipedia.org%2Fwiki%2FJames_Gosling%23Early_life_and_family&amp;ved=123">James Gosling - Wikipedia</a>
				</body></html>
				""";
		SearchResponse response = search(html, "james gosling birthday");
		assertEquals(1, response.results().size());
		assertEquals("James Gosling - Wikipedia", response.results().getFirst().title());
		assertEquals("https://en.wikipedia.org/wiki/James_Gosling#Early_life_and_family", response.results().getFirst().url());
		assertFalse(response.results().getFirst().url().contains("google."));
	}

	@Test
	void acceptsDirectExternalResultUrls() throws IOException {
		String html = """
				<html><body>
				<a href="https://en.wikipedia.org/wiki/James_Gosling">James Gosling - Wikipedia</a>
				</body></html>
				""";
		SearchResponse response = search(html, "james gosling birthday");
		assertEquals(List.of("https://en.wikipedia.org/wiki/James_Gosling"), response.results().stream().map(result -> result.url()).toList());
	}

	private SearchResponse search(String responseBody, String query) throws IOException {
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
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
			SearchConfig configuration = new SearchConfig("google", endpoint, endpoint, endpoint, "JavaAiCli-test", 5, 5);
			return new GoogleSearchEngine(configuration).search(new SearchRequest(query, 5));
		} finally {
			server.stop(0);
		}
	}
}
