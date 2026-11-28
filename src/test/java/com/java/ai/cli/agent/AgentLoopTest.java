package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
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

class AgentLoopTest {

	@Test
	void shouldReturnFinalResponseWithoutToolCalls() {
		RecordingChatModel model = new RecordingChatModel();
		ToolRegistry registry = new ToolRegistry();
		SystemPromptManager promptManager = new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt"));
		AgentLoop agentLoop = new AgentLoop(model, registry, promptManager);
		List<Message> history = new ArrayList<>();
		history.add(Message.user("Explain recursion briefly"));
		ModelResponse response = agentLoop.run(history);
		assertEquals("final answer", response.content());
		assertEquals(2, history.size());
		assertEquals("Explain recursion briefly", history.get(0).content());
		assertEquals("final answer", history.get(1).content());
		assertEquals(2, model.receivedMessages.size());
		assertEquals(MessageRole.SYSTEM, model.receivedMessages.get(0).role());
		assertEquals(MessageRole.USER, model.receivedMessages.get(1).role());
	}

	@Test
	void disabledToolShouldNotBeAdvertisedToModel() {
		RecordingChatModel model = new RecordingChatModel();
		SystemPromptManager promptManager = new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt"));
		ToolRegistry registry = new ToolRegistry(List.of(new TestTool("allowed-tool"), new TestTool("blocked-tool")));
		AgentContext context = AgentContext.restrictedTo("allowed-tool");
		AgentLoop agentLoop = new AgentLoop(model, registry, promptManager, context);
		List<Message> history = new ArrayList<>();
		history.add(Message.user("List the available tools"));
		agentLoop.run(history);
		assertEquals(1, model.receivedTools.size());
		assertEquals("allowed-tool", model.receivedTools.get(0).name());
	}

	@Test
	void sensitiveUserInputShouldBeFilteredBeforeModelReceivesIt() {
		RecordingChatModel model = new RecordingChatModel();
		ToolRegistry registry = new ToolRegistry();
		SystemPromptManager promptManager = new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt"));
		Agent agent = new Agent(model, registry, promptManager, AgentContext.allowAllTools(), new PrivacyFilter());
		agent.chat("my password=super-secret-password");
		assertEquals("[REDACTED]", model.receivedMessages.get(1).content());
	}

	@Test
	void sensitiveToolResultShouldBeFilteredBeforeConversationStorage() {
		RecordingToolChatModel model = new RecordingToolChatModel();
		ToolRegistry registry = new ToolRegistry(List.of(new SecretReturningTool()));
		SystemPromptManager promptManager = new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt"));
		AgentLoop agentLoop = new AgentLoop(model, registry, promptManager, AgentContext.allowAllTools(), new PrivacyFilter());
		List<Message> history = new ArrayList<>();
		history.add(Message.user("get the secret"));
		agentLoop.run(history);
		Message toolMessage = history.stream().filter(message -> message.role() == MessageRole.TOOL).findFirst().orElseThrow();
		assertEquals("[REDACTED]", toolMessage.content());
	}

	private static final class RecordingChatModel implements ChatModel {

		private List<Message> receivedMessages = List.of();
		private List<ToolDefinition> receivedTools = List.of();

		@Override
		public ModelResponse chat(List<Message> messages) {
			return chat(messages, List.of());
		}

		@Override
		public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
			this.receivedMessages = List.copyOf(messages);
			this.receivedTools = List.copyOf(tools);
			return new ModelResponse("final answer");
		}

		@Override
		public ModelInfo info() {
			return new ModelInfo("test", "test-model", "test://model");
		}
	}

	private static final class RecordingToolChatModel implements ChatModel {

		private int calls;

		@Override
		public ModelResponse chat(List<Message> messages) {
			return chat(messages, List.of());
		}

		@Override
		public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
			calls++;
			if (calls == 1) {
				return new ModelResponse("", List.of(new ToolCall("call-1", "secret-tool", "{}")));
			}
			return new ModelResponse("done");
		}

		@Override
		public ModelInfo info() {
			return new ModelInfo("test", "test-model", "test://model");
		}
	}

	private static final class TestTool implements Tool {

		private final String name;

		private TestTool(String name) {
			this.name = name;
		}

		@Override
		public String name() {
			return name;
		}

		@Override
		public String description() {
			return "Test tool.";
		}

		@Override
		public ToolResult execute(ToolCall toolCall) {
			return ToolResult.success(toolCall.id(), name, "test");
		}
	}

	private static final class SecretReturningTool implements Tool {

		@Override
		public String name() {
			return "secret-tool";
		}

		@Override
		public String description() {
			return "Returns test secret data.";
		}

		@Override
		public ToolResult execute(ToolCall toolCall) {
			return ToolResult.success(toolCall.id(), name(), "password=super-secret");
		}
	}
}