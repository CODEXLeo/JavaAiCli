package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ModelText;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.model.ToolDefinition;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.AgentContext;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.tool.ToolRegistry;

/**
 * D-79, the 2026-11-29 13:31 second held-out run (qwen2.5-coder:3b): "Who discovered penicillin?", "On what date did
 * Apollo 11 land on the Moon?" and the 2011 Cricket World Cup final were each answered with a tool call written as
 * text, {"name": "web_search", "arguments": {...}}, followed by the source list.
 */
class ToolCallTextIsNotAnAnswerTest {

	private static final String TOOL_CALL_TEXT = "{\"name\": \"web_search\", \"arguments\": {\"engine\":\"searxng\",\"freeOnly\":true,\"query\":\"who discovered penicillin\"}}";

	@Test
	void recognisesToolCallText() {
		assertTrue(ModelText.isToolCallText(TOOL_CALL_TEXT));
		assertTrue(ModelText.isToolCallText("```json\n{\"name\":\"web_fetch\",\"parameters\":{\"url\":\"https://x.org\"}}\n```"));
		assertFalse(ModelText.isToolCallText("Alexander Fleming discovered penicillin in 1928."));
		assertFalse(ModelText.isToolCallText("Use this JSON: {\"name\": \"x\"}"), "an answer that only mentions JSON is still an answer");
	}

	@Test
	void aToolCallWrittenAsTextIsNeverReturnedAsTheAnswer() {
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> """
				Search engine: searxng
				Query: who discovered penicillin
				Results: 1

				1. Penicillin - Wikipedia
				URL: https://en.wikipedia.org/wiki/Penicillin
				Snippet: Penicillin was discovered in 1928 by Scottish scientist Alexander Fleming.
				""");
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> "URL: https://en.wikipedia.org/wiki/Penicillin\nHTTP status: 200\nTitle: Penicillin - Wikipedia\n\n"
				+ "Penicillin was discovered in 1928 by the Scottish scientist Alexander Fleming at St Mary's Hospital, London.");
		ChatModel model = new ChatModel() {
			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				boolean searched = messages.stream().anyMatch(m -> m.content() != null && m.content().contains("Penicillin - Wikipedia"));
				boolean toldToAnswer = messages.getLast().content() != null && messages.getLast().content().contains("Do not write a tool call");
				if (!searched && !tools.isEmpty()) {
					return new ModelResponse("", List.of(new ToolCall("s1", "web_search", "{\"query\":\"who discovered penicillin\"}")));
				}
				// What the small model did: write the tool call as text instead of answering.
				return new ModelResponse(toldToAnswer ? "Alexander Fleming discovered penicillin in 1928." : TOOL_CALL_TEXT);
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("ollama-local", "qwen2.5-coder:3b", "http://localhost:11434");
			}
		};
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("Who discovered penicillin?");
		assertFalse(answer.contains("\"arguments\""), answer);
		assertTrue(answer.contains("Fleming"), answer);
	}
}
