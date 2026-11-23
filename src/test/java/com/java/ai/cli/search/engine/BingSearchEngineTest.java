package com.java.ai.cli.search.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.SearchConfig;
import com.java.ai.cli.exception.SearchException;
import com.java.ai.cli.search.SearchRequest;
import com.java.ai.cli.search.SearchResponse;
import com.sun.net.httpserver.HttpServer;

class BingSearchEngineTest {

	@Test
	void challengePageShouldBeReportedAsFailure() throws IOException {
		SearchException exception = assertThrows(SearchException.class, () -> search("<html><body>Verify you are human. " + "Security challenge.</body></html>"));
		assertTrue(exception.getMessage().contains("anti-automation or security-challenge"));
	}

	@Test
	void unrecognizedMarkupShouldNotBeReportedAsZeroResults() throws IOException {
		SearchException exception = assertThrows(SearchException.class, () -> search("<html><body><h1>Welcome</h1>" + "<p>Unexpected markup.</p></body></html>"));
		assertTrue(exception.getMessage().contains("no recognizable search results"));
		assertTrue(exception.getMessage().contains("responseLength="));
		assertTrue(exception.getMessage().contains("preview=Welcome Unexpected markup."));
	}

	@Test
	void explicitNoResultsPageShouldReturnEmptyResponse() throws IOException {
		SearchResponse response = search("<html><body>There are no results for this query." + "</body></html>");
		assertEquals("bing", response.engine());
		assertTrue(response.results().isEmpty());
	}

	@Test
	void recognizableResultsShouldStillBeParsed() throws IOException {
		String html = """
				<html><body><ol>
				<li class="b_algo"><h2><a href="https://ollama.com/blog/tool-calling">Ollama tool calling</a></h2>
				<p>Official documentation and examples for tool calling.</p></li>
				</ol></body></html>
				""";
		SearchResponse response = search(html);
		assertEquals(1, response.results().size());
		assertEquals("Ollama tool calling", response.results().get(0).title());
		assertEquals("https://ollama.com/blog/tool-calling", response.results().get(0).url());
	}

	@Test
	void htmlEncodedBingRedirectShouldResolveToDirectDestinationUrl() throws IOException {
		String destination = "https://docs.ollama.com/index";
		String encodedDestination = "a1" + Base64.getUrlEncoder().withoutPadding().encodeToString(destination.getBytes(StandardCharsets.UTF_8));
		String redirect = "https://www.bing.com/ck/a?!&amp;&amp;p=abc&amp;u=" + encodedDestination + "&amp;ntb=1";
		String html = """
				<html><body><ol>
				<li class="b_algo"><h2><a href="%s">Ollama documentation - Ollama</a></h2>
				<p>Local models and documentation.</p></li>
				</ol></body></html>
				""".formatted(redirect);
		SearchResponse response = search(html);
		assertEquals(1, response.results().size());
		assertEquals(destination, response.results().getFirst().url());
	}

	@Test
	void explicitSiteRestrictedNoResultsPageShouldRemainDistinctFromParserFailure() throws IOException {

		SearchResponse response = search("<html><body>There are no results for " + "site:docs.ollama.com/capabilities/tool-calling." + "</body></html>");
		assertTrue(response.results().isEmpty());
		assertEquals("bing", response.engine());
	}

	private SearchResponse search(String responseBody) throws IOException {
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
			SearchConfig config = new SearchConfig("bing", endpoint, endpoint, endpoint, "JavaAiCli-test", 3, 5);
			return new BingSearchEngine(config).search(new SearchRequest("official Ollama tool calling documentation", 5));
		} finally {
			server.stop(0);
		}
	}
}