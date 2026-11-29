package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.AgentContext;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.tool.ToolRegistry;

/**
 * D-76, the 2026-11-29 12:52 runs of "When was Ada Lovelace born?" (glm-5.3-flash and gpt-6-luna): Tavily returned
 * fandom.com, kiddle.co, adacore.com and medium.com, none a trusted reference. The fetch of the first was blocked and the
 * turn ended "no reputable source was successfully fetched" with one search still unused.
 */
class Run1129AdaReplayTest {

	private static final String WIKIPEDIA = "https://en.wikipedia.org/wiki/Ada_Lovelace";

	@Test
	void aSearchWithNoTrustedReferenceIsFollowedByTheReferenceSiteSearch() {
		AtomicInteger searches = new AtomicInteger();
		List<String> fetched = new ArrayList<>();
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> searches.incrementAndGet() == 1 ? """
				Search engine: tavily
				Query: Ada Lovelace born
				Results: 4

				1. Ada Lovelace | Historical Figures and Celebrity Wiki | Fandom
				URL: https://historical-figures-and-celebrity.fandom.com/wiki/Ada_Lovelace
				Snippet: Ada Lovelace. Born 1815. Died 1852.

				2. Ada Lovelace Facts for Kids
				URL: https://kids.kiddle.co/Ada_Lovelace
				Snippet: Born The Hon. Augusta Ada Byron (1815-12-10) 10 December 1815 London, England

				3. Celebrating Ada Lovelace: The Pioneer of Programming | AdaCore
				URL: https://www.adacore.com/press/celebrating-ada-lovelace-the-pioneer-of-programming
				Snippet: Ada Lovelace, the pioneer of programming.

				4. Medium
				URL: https://charlesobutee.medium.com/heard-of-ada-lovelace-nicknamed-the-enchantress-of-number-by-her-peers-8a2c7a6217bf
				Snippet: Heard of Ada Lovelace?
				""" : """
				Search engine: tavily
				Query: Ada Lovelace born wikipedia
				Results: 1

				1. Ada Lovelace - Wikipedia
				URL: https://en.wikipedia.org/wiki/Ada_Lovelace
				Snippet: Augusta Ada King, Countess of Lovelace (née Byron; 10 December 1815 – 27 November 1852) was an English mathematician.
				""");
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> {
			String url = String.valueOf(JsonParser.parseObject(call.argumentsJson()).get("url"));
			fetched.add(url);
			if (!url.equals(WIKIPEDIA)) {
				throw new IllegalStateException("only the reference page may be fetched: " + url);
			}
			return "URL: " + WIKIPEDIA + "\nHTTP status: 200\nTitle: Ada Lovelace - Wikipedia\n\n"
					+ "Ada Lovelace\nBorn The Hon. Augusta Ada Byron 10 December 1815 London, England\nDied 27 November 1852 (aged 36) Marylebone, London, England";
		});
		// As in the recording: the model answers from memory and never asks for a page.
		ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> new ModelResponse("Ada Lovelace was born on **December 10, 1815**."));
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("When was Ada Lovelace born?");
		assertEquals(2, searches.get(), "the reference-site search runs: " + answer);
		assertEquals(List.of(WIKIPEDIA), fetched, answer);
		assertTrue(answer.contains("1815") && !answer.contains("couldn't verify"), answer);
	}
}
