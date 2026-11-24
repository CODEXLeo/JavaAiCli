package com.java.ai.cli.search.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.SearchConfig;
import com.java.ai.cli.exception.SearchException;
import com.java.ai.cli.search.SearchRequest;
import com.java.ai.cli.search.SearchResponse;
import com.sun.net.httpserver.HttpServer;

/**
 * Tavily and Brave against a local HTTP server: what is sent (method, auth
 * header, body / parameters) and how the documented JSON responses are read.
 */
class SearchApiEnginesTest {

	private static final SearchConfig CONFIG = new SearchConfig("google", "https://www.google.com/search", "https://www.bing.com/search", "http://localhost:8080/search", "JavaAiCli/test", 5, 5);

	@Test
	void siteOperatorBecomesDomainsAndKeepsTheWords() {
		SearchApiQuery query = SearchApiQuery.parse("site:python.org/downloads latest Python release");
		assertEquals(List.of("python.org"), query.domains());
		assertEquals("latest Python release", query.text());
		SearchApiQuery onlySite = SearchApiQuery.parse("site:repo.maven.apache.org/maven2/org/springframework/boot/spring-boot/maven-metadata.xml");
		assertEquals(List.of("repo.maven.apache.org"), onlySite.domains());
		assertTrue(onlySite.text().contains("spring") && onlySite.text().contains("metadata"), onlySite.text());
		assertEquals("FIFA World Cup 2026 final", SearchApiQuery.parse("FIFA World Cup 2026 final").text());
		assertEquals("\"a \\\"b\\\" \\\\ c\\n\"", SearchApiQuery.json("a \"b\" \\ c\n"));
	}

	@Test
	void tavilySendsBearerKeyAndJsonBodyAndReadsResults() throws IOException {
		AtomicReference<String> method = new AtomicReference<>();
		AtomicReference<String> auth = new AtomicReference<>();
		AtomicReference<String> body = new AtomicReference<>();
		String json = """
				{"query":"python","results":[
				 {"title":"Download Python | Python.org","url":"https://www.python.org/downloads/","content":"Download Python 3.15.2","score":0.9,"raw_content":"Full page text of python.org downloads"},
				 {"title":"","url":"https://skipped.example/","content":"no title"}
				],"response_time":0.5}
				""";
		HttpServer server = server(200, json, method, auth, body, "Authorization");
		try {
			TavilySearchEngine engine = new TavilySearchEngine(CONFIG, "tvly-test-key", base(server) + "/search");
			SearchResponse response = engine.search(new SearchRequest("site:python.org/downloads latest Python release", 5));
			assertEquals("POST", method.get());
			assertEquals("Bearer tvly-test-key", auth.get());
			assertTrue(body.get().contains("\"query\":\"latest Python release\""), body.get());
			assertTrue(body.get().contains("\"include_domains\":[\"python.org\"]"), body.get());
			assertTrue(body.get().contains("\"max_results\":5"), body.get());
			assertTrue(body.get().contains("\"include_raw_content\":\"text\""), body.get());
			assertEquals("tavily", response.engine());
			assertEquals(1, response.results().size(), "an item without a title is skipped");
			assertEquals("https://www.python.org/downloads/", response.results().get(0).url());
			assertEquals("Download Python 3.15.2", response.results().get(0).snippet());
			// Tavily's page text is kept for web_fetch, keyed by the result URL.
			assertEquals("Full page text of python.org downloads", com.java.ai.cli.search.ExtractedPageText.find("https://www.python.org/downloads").orElseThrow().text());
			com.java.ai.cli.search.ExtractedPageText.clear();
		} finally {
			server.stop(0);
		}
	}

	@Test
	void braveSendsSubscriptionTokenAndReadsWebResults() throws IOException {
		AtomicReference<String> method = new AtomicReference<>();
		AtomicReference<String> token = new AtomicReference<>();
		AtomicReference<String> query = new AtomicReference<>();
		String json = """
				{"type":"search","web":{"results":[
				 {"title":"Spring Boot","url":"https://spring.io/projects/spring-boot","description":"<strong>Spring Boot</strong> 4.2.0"}
				]}}
				""";
		HttpServer server = server(200, json, method, token, query, "X-Subscription-Token");
		try {
			BraveSearchEngine engine = new BraveSearchEngine(CONFIG, "brave-test-key", base(server) + "/res/v1/web/search");
			SearchResponse response = engine.search(new SearchRequest("site:spring.io Spring Boot", 3));
			assertEquals("GET", method.get());
			assertEquals("brave-test-key", token.get());
			assertTrue(query.get().contains("q=site%3Aspring.io+Spring+Boot"), query.get());
			assertTrue(query.get().contains("count=3"), query.get());
			assertEquals("brave", response.engine());
			assertEquals("Spring Boot 4.2.0", response.results().get(0).snippet(), "<strong> tags removed");
		} finally {
			server.stop(0);
		}
	}

	@Test
	void braveWithoutWebHitsIsAnEmptyResultNotAnError() {
		assertTrue(BraveSearchEngine.parse("{\"type\":\"search\",\"query\":{\"original\":\"zzzz\"}}", 5).isEmpty());
	}

	@Test
	void rejectedKeyAndQuotaAreReportedClearlyWithoutTheKey() throws IOException {
		HttpServer unauthorized = server(401, "{\"detail\":\"Unauthorized\"}", new AtomicReference<>(), new AtomicReference<>(), new AtomicReference<>(), "Authorization");
		try {
			TavilySearchEngine engine = new TavilySearchEngine(CONFIG, "tvly-secret-value", base(unauthorized) + "/search");
			SearchException exception = assertThrows(SearchException.class, () -> engine.search(new SearchRequest("java", 5)));
			assertTrue(exception.getMessage().contains("rejected the API key"), exception.getMessage());
			assertFalse(exception.getMessage().contains("tvly-secret-value"), "the key must never appear in errors or logs");
		} finally {
			unauthorized.stop(0);
		}
		HttpServer quota = server(429, "{}", new AtomicReference<>(), new AtomicReference<>(), new AtomicReference<>(), "X-Subscription-Token");
		try {
			BraveSearchEngine engine = new BraveSearchEngine(CONFIG, "brave-secret-value", base(quota) + "/res/v1/web/search");
			SearchException exception = assertThrows(SearchException.class, () -> engine.search(new SearchRequest("java", 5)));
			assertTrue(exception.getMessage().contains("HTTP 429"), exception.getMessage());
			assertFalse(exception.getMessage().contains("brave-secret-value"));
		} finally {
			quota.stop(0);
		}
	}

	// --------------------------------------------------------------- helpers

	private static HttpServer server(int status, String responseJson, AtomicReference<String> method, AtomicReference<String> header, AtomicReference<String> bodyOrQuery, String headerName)
			throws IOException {
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			method.set(exchange.getRequestMethod());
			header.set(exchange.getRequestHeaders().getFirst(headerName));
			String requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			bodyOrQuery.set("POST".equals(exchange.getRequestMethod()) ? requestBody : exchange.getRequestURI().getRawQuery());
			byte[] bytes = responseJson.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, bytes.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
		});
		server.start();
		return server;
	}

	private static String base(HttpServer server) {
		return "http://127.0.0.1:" + server.getAddress().getPort();
	}
}
