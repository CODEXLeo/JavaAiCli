package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.model.ToolDefinition;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.model.ToolResult;

class AgentLoopSearchFailureTest {

	@Test
	void failedSearchRetriesOnceAndReturnsHonestDeterministicFinalResponse() {
		AtomicInteger executions = new AtomicInteger();
		Tool failingSearch = new Tool() {

			@Override
			public String name() {
				return "web_search";
			}

			@Override
			public String description() {
				return "Search the web.";
			}

			@Override
			public String parametersJson() {
				return """
						{"type":"object","properties":{"query":{"type":"string"},"engine":{"type":"string"}},"required":["query"]}
						""";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				executions.incrementAndGet();
				return ToolResult.failure(call.id(), call.name(), "Google search failed: anti-automation page. " + "Bing fallback also failed: challenge response.");
			}
		};
		ChatModel model = new ScriptedSearchFailureModel();
		AgentLoop loop = new AgentLoop(model, new ToolRegistry(List.of(failingSearch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")));
		List<Message> history = new ArrayList<>();
		history.add(Message.user("Search the web for official Ollama tool calling documentation."));
		ModelResponse response = loop.run(history);
		assertEquals(2, executions.get(), "The same normalized query should execute once more after the first failure.");
		assertTrue(response.content().contains("Research status: The web search could not be completed successfully"));
		assertTrue(response.content().contains("Google search failed: anti-automation page"));
		assertTrue(response.content().contains("Bing fallback also failed: challenge response"));
		assertTrue(response.content().contains("One retry of the same normalized search target " + "was executed after the initial search failed or returned no usable results."));
		assertTrue(response.content().contains("Result count: unavailable"));
		assertTrue(response.content().contains("Source URLs are unavailable"));
		assertFalse(response.content().contains("already adequately answered"));
		assertEquals(response.content(), history.get(history.size() - 1).content());
	}

	private static final class ScriptedSearchFailureModel implements ChatModel {

		private int calls;

		@Override
		public ModelResponse chat(List<Message> messages) {
			return new ModelResponse("final answer");
		}

		@Override
		public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
			calls++;
			if (calls == 1) {
				return new ModelResponse("", List.of(new ToolCall("search-1", "web_search", """
						{"query":"official Ollama documentation about tool calling","engine":"google"}
						""")));
			}
			if (calls == 2) {
				return new ModelResponse("", List.of(new ToolCall("search-2", "web_search", """
						{"query":"official Ollama documentation about tool calling","engine":"bing"}
						""")));
			}

			return new ModelResponse("The question was already adequately answered with the existing evidence.");
		}

		@Override
		public ModelInfo info() {
			return new ModelInfo("test", "scripted-model", "test://scripted");
		}
	}
}