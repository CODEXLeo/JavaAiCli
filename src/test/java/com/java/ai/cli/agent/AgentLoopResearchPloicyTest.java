package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.model.ToolDefinition;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.model.ToolResult;

class AgentLoopResearchPolicyTest {

	private static final String CUTOFF_PROPERTY = "java-ai-cli.model.knowledge-cutoff-year";
	private final String originalCutoff = System.getProperty(CUTOFF_PROPERTY);

	@AfterEach
	void restoreCutoff() {
		if (originalCutoff == null) {
			System.clearProperty(CUTOFF_PROPERTY);
		} else {
			System.setProperty(CUTOFF_PROPERTY, originalCutoff);
		}
	}

	@Test
	void ordinaryQuestionDoesNotAdvertiseWebTools() {
		RecordingModel model = new RecordingModel(false);
		AgentLoop loop = loop(model, new AtomicInteger());
		loop.run(new ArrayList<>(List.of(Message.user("Explain recursion briefly."))));
		assertFalse(model.firstTools.stream().anyMatch(tool -> isWebTool(tool.name())));
	}

	@Test
	void explicitNoSearchInstructionBlocksLatestQuestionAndModelRequestedSearch() {
		AtomicInteger executedSearches = new AtomicInteger();
		RecordingModel model = new RecordingModel(true);
		AgentLoop loop = loop(model, executedSearches);
		ModelResponse response = loop.run(new ArrayList<>(List.of(Message.user("What is the latest Java version? Do not search the web; answer from memory."))));
		assertTrue(model.firstTools.stream().noneMatch(tool -> isWebTool(tool.name())));
		assertEquals(0, executedSearches.get(), "A model-requested search must be blocked by the user instruction.");
		assertTrue(response.content().contains("I cannot verify") || response.content().contains("answer from knowledge"));
	}

	@Test
	void birthdayQuestionRequiresAReputableFetchedSourceWhenToolsAreAvailable() {
		AtomicInteger executedSearches = new AtomicInteger();
		RecordingModel model = new RecordingModel(false);
		AgentLoop loop = loop(model, executedSearches);
		loop.run(new ArrayList<>(List.of(Message.user("Netaji birthday"))));
		assertTrue(model.firstTools.stream().anyMatch(tool -> "web_search".equals(tool.name())), "A birth-date question should expose search so the application can verify the exact date.");
		assertTrue(executedSearches.get() > 0, "A model's immediate answer must not bypass the required birth-date research step.");
	}

	@Test
	void yearAfterConfiguredKnowledgeCutoffAuthorizesResearch() {
		System.setProperty(CUTOFF_PROPERTY, "2024");
		RecordingModel model = new RecordingModel(false);
		AgentLoop loop = loop(model, new AtomicInteger());
		loop.run(new ArrayList<>(List.of(Message.user("Who won the 2025 World Cup?"))));
		assertTrue(model.firstTools.stream().anyMatch(tool -> "web_search".equals(tool.name())));
	}

	@Test
	void yearAtOrBeforeConfiguredKnowledgeCutoffDoesNotAuthorizeResearchByItself() {
		System.setProperty(CUTOFF_PROPERTY, "2025");
		RecordingModel model = new RecordingModel(false);
		AgentLoop loop = loop(model, new AtomicInteger());
		loop.run(new ArrayList<>(List.of(Message.user("Who won the 2024 World Cup?"))));
		assertFalse(model.firstTools.stream().anyMatch(tool -> isWebTool(tool.name())));
	}

	private static AgentLoop loop(RecordingModel model, AtomicInteger executedSearches) {
		Tool search = new Tool() {

			@Override
			public String name() {
				return "web_search";
			}

			@Override
			public String description() {
				return "Searches the web.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				executedSearches.incrementAndGet();
				return ToolResult.success(call.id(), name(), "Search engine: test\nQuery: test\nResults: 0");
			}
		};
		Tool fetch = new Tool() {

			@Override
			public String name() {
				return "web_fetch";
			}

			@Override
			public String description() {
				return "Fetches a web page.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\"}},\"required\":[\"url\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				return ToolResult.success(call.id(), name(), "URL: https://example.com\nHTTP status: 200\nTitle: Example\n\nExample page content.");
			}
		};
		return new AgentLoop(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter(), 4);
	}

	private static boolean isWebTool(String name) {
		return "web_search".equals(name) || "web_fetch".equals(name) || "web_crawler".equals(name);
	}

	private static final class RecordingModel implements ChatModel {

		private final boolean attemptUnauthorizedSearch;
		private int calls;
		private List<ToolDefinition> firstTools = List.of();

		private RecordingModel(boolean attemptUnauthorizedSearch) {
			this.attemptUnauthorizedSearch = attemptUnauthorizedSearch;
		}

		@Override
		public ModelResponse chat(List<Message> messages) {
			return chat(messages, List.of());
		}

		@Override
		public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
			calls++;
			if (calls == 1) {
				firstTools = List.copyOf(tools);
				if (attemptUnauthorizedSearch) {
					return new ModelResponse("", List.of(new ToolCall("unauthorized-search", "web_search", "{\"query\":\"latest Java version\"}")));
				}
				return new ModelResponse("A concise answer from existing knowledge.");
			}
			return new ModelResponse("I cannot verify that from the available information.");
		}

		@Override
		public ModelInfo info() {
			return new ModelInfo("test", "research-policy-test", "test://model");
		}
	}
}