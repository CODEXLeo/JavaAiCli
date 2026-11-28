package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.tool.ToolRegistry;

/**
 * Decision D-62. In the 2026-11-28 14:06 run the only search result was on a site
 * that cannot establish a birth date, so its fetch was blocked; the application
 * then refused the model's second search seven times because "no fetch had
 * happened". A search whose results cannot be used failed, and earns one retry.
 */
class BlockedFetchCountsAsFailedSearchTest {

	private static final String UNTRUSTED = "https://coins.example.com/netaji-coin";
	private static final String TRUSTED = "https://www.britannica.com/biography/Subhas-Chandra-Bose";

	@Test
	void aSearchWhoseOnlyResultCannotBeFetchedAllowsADifferentSearch() {
		List<String> searches = new ArrayList<>();
		AtomicInteger step = new AtomicInteger();
		ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> switch (step.incrementAndGet()) {
		case 1 -> new ModelResponse("", List.of(new ToolCall("s1", "web_search", "{\"query\":\"Netaji birthday\"}")));
		case 2 -> new ModelResponse("", List.of(new ToolCall("f1", "web_fetch", "{\"url\":\"" + UNTRUSTED + "\"}")));
		case 3 -> new ModelResponse("", List.of(new ToolCall("s2", "web_search", "{\"query\":\"Subhas Chandra Bose date of birth biography\"}")));
		case 4 -> new ModelResponse("", List.of(new ToolCall("f2", "web_fetch", "{\"url\":\"" + TRUSTED + "\"}")));
		default -> new ModelResponse("Subhas Chandra Bose was born on 23 January 1897.");
		});
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> {
			searches.add(call.argumentsJson());
			String url = searches.size() == 1 ? UNTRUSTED : TRUSTED;
			return "Search engine: test\nQuery: q\nResults: 1\n\n1. Netaji\nURL: " + url + "\nSnippet: Subhas Chandra Bose";
		});
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> "URL: " + TRUSTED + "\nHTTP status: 200\nContent-Type: text/html\nTitle: Subhas Chandra Bose | Biography | Britannica\n\n"
				+ "Subhas Chandra Bose (born January 23, 1897, Cuttack, Orissa, India) was an Indian revolutionary.");
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("Netaji birthday");
		assertEquals(2, searches.size(), "the second search runs: " + searches);
		assertTrue(answer.contains("1897"), answer);
	}
}
