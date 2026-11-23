package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.tool.ToolRegistry;

class AgentLoopSourceCitationIntegrityTest {

	@Test
	void removesModelAuthoredBibliographyAndRebuildsSourcesFromToolEvidence() throws Exception {
		ChatModel model = new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return new ModelResponse("unused");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "test-model", "test://model");
			}
		};
		AgentLoop loop = new AgentLoop(model, new ToolRegistry(), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")));
		Method method = AgentLoop.class.getDeclaredMethod("appendFetchedSourceCitation", String.class, List.class);
		method.setAccessible(true);
		String actualUrl = "https://docs.example.test/guide?lang=en";
		List<Message> evidence = List.of(Message.user("Search 10 sources and verify this detail."),
				Message.tool("Search engine: test\nQuery: documentation guide\nResults: 2\n\n"
						+ "1. Documentation guide\nURL: https://docs.example.test/guide?utm_source=search&lang=en\nSnippet: Useful guide\n\n"
						+ "2. Related reference\nURL: https://reference.example.test/topic\nSnippet: Related information"),
				Message.tool("URL: " + actualUrl + "\nHTTP status: 200\nTitle: Official documentation guide\n\n" + "The fetched page says the setting defaults to false."));
		String modelAnswer = "The setting defaults to false. See [Official documentation](" + actualUrl + ")." + "\n\nSources searched:\n" + "- [Fabricated source](https://fake.example.test/made-up)\n"
				+ "- [Repeated fake](https://fake.example.test/made-up)\n" + "- https://also-fake.example.test/never-opened";
		String answer = (String) method.invoke(loop, modelAnswer, evidence);
		assertTrue(answer.contains("The setting defaults to false."));
		assertTrue(answer.contains("Pages fetched and inspected (1)"));
		assertTrue(answer.contains(actualUrl));
		assertTrue(answer.contains("Official documentation — " + actualUrl), "Verified Markdown citations should become a plain title and URL.");
		assertTrue(answer.contains("- Official documentation guide\n  URL: " + actualUrl), "Source-list URLs should be plain text without a Markdown closing parenthesis.");
		assertFalse(answer.contains("]("), "Terminal output should not wrap URLs in Markdown parentheses.");
		assertTrue(answer.contains("Distinct search results returned (2)"));
		assertTrue(answer.contains("requested 10 sources, but only 1 distinct page"));
		assertFalse(answer.contains("fake.example.test"));
		assertFalse(answer.contains("also-fake.example.test"));
		assertFalse(answer.contains("Sources searched:"));
	}

	@Test
	void doesNotTreatFailedFetchAsInspectedSource() throws Exception {
		ChatModel model = new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return new ModelResponse("unused");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "test-model", "test://model");
			}
		};
		AgentLoop loop = new AgentLoop(model, new ToolRegistry(), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")));
		Method method = AgentLoop.class.getDeclaredMethod("appendFetchedSourceCitation", String.class, List.class);
		method.setAccessible(true);
		List<Message> evidence = List.of(Message.user("Check this page."), Message.tool("Search engine: test\nQuery: docs\nResults: 1\n\n1. Documentation\nURL: https://docs.example.test/page"),
				Message.tool("URL: https://docs.example.test/page\nHTTP status: 503\nTitle: Unavailable\n\nTemporary failure"));
		String answer = (String) method.invoke(loop, "Unverified claim.\n\nSources: https://fake.example.test", evidence);
		assertTrue(answer.contains("Pages fetched and inspected: 0"));
		assertFalse(answer.contains("fake.example.test"));
		assertFalse(answer.contains("Sources: https://fake.example.test"));
	}
}
