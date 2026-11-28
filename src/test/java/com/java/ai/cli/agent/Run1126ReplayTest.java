package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import com.java.ai.cli.agent.query.ResearchQueries;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.search.WebSearchDirective;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.tool.ToolRegistry;

/** Replays of the 2026-11-26 10:30 run (target/fetched-pages/20261126-103110). */
class Run1126ReplayTest {

	private static String page(String name) {
		try (InputStream in = Run1126ReplayTest.class.getResourceAsStream("/research-pages/" + name)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	private static Agent agent(ChatModel model, Tool search, Tool fetch) {
		return new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
	}

	private static String voyager(String modelAnswer) {
		AtomicInteger calls = new AtomicInteger();
		ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> switch (calls.getAndIncrement()) {
		case 0 -> new ModelResponse("", List.of(new ToolCall("s1", "web_search", "{\"query\":\"How far away is Voyager 1 from Earth on November 18 2026\"}")));
		case 1 -> new ModelResponse("", List.of(new ToolCall("f1", "web_fetch",
				"{\"url\":\"https://earthsky.org/space/voyager-1-1-light-day-from-earth-november-17-18-2026/\"}")));
		case 2 -> new ModelResponse("", List.of(new ToolCall("f2", "web_fetch",
				"{\"url\":\"https://www.nasa.gov/news-release/nasas-voyager-1-makes-history-reaching-one-light-day-from-earth\"}")));
		default -> new ModelResponse(modelAnswer);
		});
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> page("voyager-search-1126.txt"));
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> page(call.argumentsJson().contains("nasa.gov") ? "voyager-nasa-1126.txt" : "voyager-earthsky-1126.txt"));
		return agent(model, search, fetch).chat("How far away is Voyager 1 from Earth on November 18, 2026. search web");
	}

	/* The page says 16.1 billion miles; "1.61" passed because 1 and 61 were checked separately. */
	@Test
	void aDecimalIsComparedWhole() {
		String answer = voyager("Voyager 1 is about 1.61 billion miles (2.59 billion km) from Earth.");
		assertFalse(answer.contains("1.61"), answer);
	}

	@Test
	void theDistanceOnThePageIsKept() {
		String answer = voyager("Voyager 1 is about one light-day away: 16.1 billion miles (25.9 billion kilometers).");
		assertTrue(answer.contains("16.1 billion miles"), answer);
	}

	@Test
	void serchWebIsADirective() {
		assertTrue(WebSearchDirective.isPresent("How far away is Voyager 1 from Earth on November 18, 2026. serch web"));
		assertEquals("How far away is Voyager 1 from Earth on November 18, 2026",
				WebSearchDirective.strip("How far away is Voyager 1 from Earth on November 18, 2026. serch web").trim());
	}

	@Test
	void birthDateRecoveryQuerySearchesWikipedia() {
		assertEquals("site:en.wikipedia.org Netaji born", ResearchQueries.birthDateRecoveryQuery("Netaji birthday. search web"));
	}

	/*
	 * The real run: the only trusted result, "Netaji Jayanti", says "23 January" with no
	 * year; the other two results are untrusted. One search was left and never used.
	 */
	@Test
	void aSecondSearchFindsTheFullBirthDate() {
		List<String> queries = new ArrayList<>();
		List<String> fetched = new ArrayList<>();
		AtomicInteger calls = new AtomicInteger();
		ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> switch (calls.getAndIncrement()) {
		case 0 -> new ModelResponse("", List.of(new ToolCall("s1", "web_search", "{\"query\":\"Netaji birthday\"}")));
		case 1 -> new ModelResponse("", List.of(new ToolCall("f1", "web_fetch", "{\"url\":\"https://en.wikipedia.org/wiki/Netaji_Jayanti\"}")));
		default -> new ModelResponse("Netaji Subhas Chandra Bose was born on January 23, 1897.");
		});
		// The second result list is built for the test; the page it leads to is a real capture.
		String referenceResults = """
				Search engine: searxng
				Query: site:en.wikipedia.org Netaji born
				Results: 1

				1. Subhas Chandra Bose | Biography, Death, & Legacy | Britannica
				URL: https://www.britannica.com/biography/Subhas-Chandra-Bose
				Snippet: Subhas Chandra Bose (born January 23, 1897, Cuttack) was an Indian revolutionary.
				""";
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> {
			queries.add(call.argumentsJson());
			return queries.size() == 1 ? page("netaji-search-tavily-1126.txt") : referenceResults;
		});
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> {
			fetched.add(call.argumentsJson());
			return call.argumentsJson().contains("britannica") ? page("netaji-britannica.txt") : page("netaji-jayanti-wikipedia.txt");
		});
		String answer = agent(model, search, fetch).chat("Netaji birthday. search web");
		assertTrue(queries.stream().anyMatch(q -> q.contains("site:en.wikipedia.org")), queries.toString());
		assertTrue(fetched.stream().noneMatch(f -> f.contains("vajiramandravi") || f.contains("indiagovtmint")), fetched.toString());
		assertTrue(answer.contains("1897"), answer);
	}
}
