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
import com.java.ai.cli.model.MessageRole;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.ToolRegistry;

class AgentLoopStreamingTest {

	@Test
	void shouldForwardStreamingTextAndReturnCompleteResponse() {
		ChatModel model = new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return new ModelResponse("complete");
			}

			@Override
			public ModelResponse stream(List<Message> messages, List<com.java.ai.cli.model.ToolDefinition> tools, ModelStreamHandler handler) {
				handler.onText("hel");
				handler.onText("lo");
				ModelResponse response = new ModelResponse("hello");
				handler.onComplete(response);
				return response;
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "test", "test://model");
			}
		};
		AgentLoop loop = new AgentLoop(model, new ToolRegistry(), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter());
		List<Message> history = new ArrayList<>(List.of(Message.user("Explain recursion briefly")));
		List<String> chunks = new ArrayList<>();
		ModelResponse response = loop.runStreaming(history, new ModelStreamHandler() {

			@Override
			public void onText(String text) {
				chunks.add(text);
			}
		});
		assertEquals("hello", response.content());
		assertEquals(List.of("hel", "lo"), chunks);
		assertEquals("hello", history.get(1).content());
	}

	@Test
	void shouldStreamFinalAnswerWhenIterationLimitIsReached() {
		ToolCall call = new ToolCall("call-1", "example", "{}");
		ChatModel model = new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return new ModelResponse("done");
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<com.java.ai.cli.model.ToolDefinition> tools) {
				return new ModelResponse("done");
			}

			@Override
			public ModelResponse stream(List<Message> messages, List<com.java.ai.cli.model.ToolDefinition> tools, ModelStreamHandler handler) {
				handler.onToolCall(call);
				return new ModelResponse("", List.of(call));
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "test", "test://model");
			}
		};
		AgentLoop loop = new AgentLoop(model, new ToolRegistry(), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter(), 1);
		List<Message> history = new ArrayList<>(List.of(Message.user("use tool")));
		List<ToolCall> observedCalls = new ArrayList<>();
		List<String> textChunks = new ArrayList<>();
		ModelResponse response = loop.runStreaming(history, new ModelStreamHandler() {

			@Override
			public void onText(String text) {
				textChunks.add(text);
			}

			@Override
			public void onToolCall(ToolCall toolCall) {
				observedCalls.add(toolCall);
			}
		});
		assertEquals("done", response.content());
		assertEquals(List.of(call), observedCalls);
		assertEquals(List.of("done"), textChunks);
		assertTrue(history.get(1).toolCalls().contains(call));
		Message finalMessage = history.get(history.size() - 1);
		assertEquals(MessageRole.ASSISTANT, finalMessage.role());
		assertEquals("done", finalMessage.content());
	}
}
