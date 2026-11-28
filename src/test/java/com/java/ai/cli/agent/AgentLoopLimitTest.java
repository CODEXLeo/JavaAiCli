
package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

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

class AgentLoopLimitTest {

	@Test
	void repeatedToolCallsShouldReturnPartialEvidenceAtLimit() {
		ToolCall repeatedCall = new ToolCall("call-1", "web_search", "{\"query\":\"official Java release\"}");
		String searchEvidence = """
				Search engine: google
				Query: official Java release
				Results: 1

				1. Official Java Release Page
				URL: https://example.org/java-release
				Snippet: Official release information.
				""".trim();
		RecordingSearchTool searchTool = new RecordingSearchTool(searchEvidence);
		ChatModel model = new ChatModel() {

			private int calls;

			@Override
			public ModelResponse chat(List<Message> messages) {
				return new ModelResponse("");
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				calls++;
				/*
				 * Keep requesting the same tool during normal iterations. During final
				 * synthesis tools are disabled; simulate a provider that still returns no
				 * useful text.
				 */
				return new ModelResponse("", List.of(repeatedCall));
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "test-model", "test://model");
			}
		};
		ToolRegistry registry = new ToolRegistry(List.of(searchTool));
		AgentLoop loop = new AgentLoop(model, registry, new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter(), 2);
		List<Message> history = new ArrayList<>(List.of(Message.user("Find the official Java release.")));
		ModelResponse response = loop.run(history);
		assertTrue(response.content().contains("tool-call limit"));
		assertTrue(response.content().contains("Official Java Release Page"));
		assertTrue(response.content().contains("https://example.org/java-release"));
		/*
		 * The identical tool name and arguments must execute only once.
		 */
		assertEquals(1, searchTool.executionCount);
		/*
		 * The partial answer must be persisted to conversation history.
		 */
		assertEquals(response.content(), history.get(history.size() - 1).content());
	}

	private static final class RecordingSearchTool implements Tool {

		private final String evidence;
		private int executionCount;

		private RecordingSearchTool(String evidence) {
			this.evidence = evidence;
		}

		@Override
		public String name() {
			return "web_search";
		}

		@Override
		public String description() {
			return "Test search tool.";
		}

		@Override
		public String parametersJson() {
			return """
					{
					  "type": "object",
					  "properties": {
					    "query": {"type": "string"}
					  },
					  "required": ["query"],
					  "additionalProperties": false
					}
					""";
		}

		@Override
		public ToolResult execute(ToolCall toolCall) {
			executionCount++;
			return ToolResult.success(toolCall.id(), name(), evidence);
		}
	}
}
