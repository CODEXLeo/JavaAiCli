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
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.model.ToolDefinition;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.model.ToolResult;

class AgentLoopResearchSynthesisRecoveryTest {

	private static final String URL = "https://docs.ollama.com/capabilities/tool-calling";
	private static final String REQUEST = "Search for the official Ollama tool calling documentation, fetch the official page, and explain the supported capability.";

	@Test
	void retriesRequestForAlreadyAvailableUrlAfterSuccessfulFetchAndReturnsEvidenceIfRetryAlsoRefuses() {
		ChatModel model = new ChatModel() {

			private int calls;

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				calls++;
				if (calls >= 2) {
					return new ModelResponse("Please provide the exact URL from the search results to fetch.");
				}
				return new ModelResponse("I apologize, but I'm unable to assist with that request.");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "research-synthesis-recovery-test", "test://model");
			}
		};
		Tool search = new Tool() {

			@Override
			public String name() {
				return "web_search";
			}

			@Override
			public String description() {
				return "Returns the official documentation URL.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				return ToolResult.success(call.id(), name(), "Search engine: test\nQuery: Ollama tool calling documentation\nResults: 1\n\n" + "1. Tool calling - Ollama\nURL: " + URL);
			}
		};
		Tool fetch = new Tool() {

			@Override
			public String name() {
				return "web_fetch";
			}

			@Override
			public String description() {
				return "Fetches the verified documentation URL.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\"}},\"required\":[\"url\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				Map<String, Object> args = JsonParser.parseObject(call.argumentsJson());
				assertEquals(URL, args.get("url"));
				return ToolResult.success(call.id(), name(), "URL: " + URL + "\nHTTP status: 200\nTitle: Tool calling - Ollama\n\n" + "Ollama supports tool calling, including parallel tool calls.");
			}
		};
		AgentLoop loop = new AgentLoop(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter(), 6);
		List<Message> history = new ArrayList<>(List.of(Message.user(REQUEST)));
		ModelResponse response = loop.run(history);
		assertTrue(response.content().contains("source was fetched successfully"));
		assertTrue(response.content().contains("Tool calling - Ollama"));
		assertTrue(response.content().contains(URL));
		assertFalse(response.content().contains("Ollama supports tool calling"), "A failed synthesis must not expose raw fetched page text as the answer.");
		assertTrue(history.stream().anyMatch(message -> message.role().name().equals("TOOL") && message.content().contains("HTTP status: 200")));
	}
}