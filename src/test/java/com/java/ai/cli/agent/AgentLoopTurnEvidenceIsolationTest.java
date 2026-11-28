package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.MessageRole;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.model.ToolDefinition;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.model.ToolResult;

class AgentLoopTurnEvidenceIsolationTest {

	private static final String STALE_MARKER = "JAVA-STALE-EVIDENCE";
	private static final String C_URL = "https://www.open-std.org/jtc1/sc22/wg14/";

	@Test
	void previousTurnFetchMustNotBeProvidedAsEvidenceForCurrentQuestion() {
		RecordingSearchTool search = new RecordingSearchTool();
		RecordingFetchTool fetch = new RecordingFetchTool();
		RecordingModel model = new RecordingModel();
		ToolRegistry registry = new ToolRegistry(List.of(search, fetch));
		AgentLoop loop = new AgentLoop(model, registry, new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter());
		List<Message> history = new ArrayList<>();
		history.add(Message.user("What is the latest Java version?"));
		history.add(Message.assistant("I will check the official Java release page."));
		history.add(Message.assistant("Calling an earlier fetch.", List.of(new ToolCall("old-fetch-call", "web_fetch", "{\"url\":\"https://example.org/java\"}"))));
		history.add(Message.tool("URL: https://example.org/java\n" + "HTTP status: 200\n" + "Title: Java Downloads\n\n" + STALE_MARKER + " JDK 27 is the latest Java release."));
		history.add(Message.assistant("The earlier answer discussed Java releases."));
		history.add(Message.user("What is the latest C language standard?"));
		ModelResponse response = loop.run(history);
		assertEquals(3, model.calls);
		assertTrue(response.content().contains("C23"));
		assertFalse(response.content().contains(STALE_MARKER));
		assertTrue(model.sawCurrentFetch, "the model should receive this turn's C-standard fetch");
		assertFalse(model.sawStaleEvidence, "the model must never receive the previous turn's fetched Java page");
	}

	private static final class RecordingModel implements ChatModel {

		private int calls;
		private boolean sawStaleEvidence;
		private boolean sawCurrentFetch;

		@Override
		public ModelResponse chat(List<Message> messages) {
			return chat(messages, List.of());
		}

		@Override
		public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
			calls++;
			sawStaleEvidence |= messages.stream().anyMatch(message -> message.content().contains(STALE_MARKER));
			if (calls == 1) {
				assertFalse(messages.stream().anyMatch(message -> message.role() == MessageRole.TOOL && message.content().contains("Java Downloads")));
				return new ModelResponse("", List.of(new ToolCall("c-search", "web_search", "{\"query\":\"latest C language standard official\"}")));
			}
			if (calls == 2) {
				assertTrue(messages.stream().anyMatch(message -> message.role() == MessageRole.TOOL && message.content().contains(C_URL)));
				return new ModelResponse("", List.of(new ToolCall("c-fetch", "web_fetch", "{\"url\":\"" + C_URL + "\"}")));
			}
			sawCurrentFetch = messages.stream().anyMatch(message -> message.role() == MessageRole.TOOL && message.content().contains("C23 is the latest published C language standard revision"));
			assertTrue(sawCurrentFetch, "current-turn fetch content must be available for synthesis");
			return new ModelResponse("C23 is the latest published C language standard revision.");
		}

		@Override
		public ModelInfo info() {
			return new ModelInfo("test", "turn-evidence-isolation", "test://model");
		}
	}

	private static final class RecordingSearchTool implements Tool {

		@Override
		public String name() {
			return "web_search";
		}

		@Override
		public String description() {
			return "Returns a deterministic C language standard search result.";
		}

		@Override
		public String parametersJson() {
			return "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}}," + "\"required\":[\"query\"],\"additionalProperties\":false}";
		}

		@Override
		public ToolResult execute(ToolCall call) {
			Map<String, Object> args = JsonParser.parseObject(call.argumentsJson());
			assertTrue(String.valueOf(args.get("query")).toLowerCase().contains("c"));
			return ToolResult.success(call.id(), name(), "Search engine: test\n" + "Query: latest C language standard official\n" + "Results: 1\n\n" + "1. C23 language standard revision\n" + "URL: "
					+ C_URL + "\n" + "Snippet: C23 is the latest published C language standard revision.");
		}
	}

	private static final class RecordingFetchTool implements Tool {

		@Override
		public String name() {
			return "web_fetch";
		}

		@Override
		public String description() {
			return "Fetches a URL returned by the deterministic search tool.";
		}

		@Override
		public String parametersJson() {
			return "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\"}}," + "\"required\":[\"url\"],\"additionalProperties\":false}";
		}

		@Override
		public ToolResult execute(ToolCall call) {
			Map<String, Object> args = JsonParser.parseObject(call.argumentsJson());
			assertEquals(C_URL, args.get("url"));
			return ToolResult.success(call.id(), name(),
					"URL: " + C_URL + "\n" + "HTTP status: 200\n" + "Content-Type: text/html; charset=utf-8\n" + "Title: C23 language standard revision\n\n"
							+ "C23 is the latest published C language standard revision. " + "The C23 standard is published as ISO/IEC 9899:2024 and describes "
							+ "the current revision of the C programming language.");
		}
	}
}
