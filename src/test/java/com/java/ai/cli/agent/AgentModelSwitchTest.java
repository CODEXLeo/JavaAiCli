package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.ToolRegistry;

class AgentModelSwitchTest {

	@Test
	void switchingModelShouldPreserveConversationHistory() {
		FakeChatModel firstModel = new FakeChatModel("provider-a", "model-a");
		FakeChatModel secondModel = new FakeChatModel("provider-b", "model-b");

		SystemPromptManager firstPrompt = new SystemPromptManager(new com.java.ai.cli.config.AgentConfig("prompts/system-prompt.txt"));
		Agent agent = new Agent(firstModel, new ToolRegistry(), firstPrompt, AgentContext.allowAllTools(), new PrivacyFilter());
		agent.chat("hello");
		List<Message> beforeSwitch = agent.conversationHistory();
		assertEquals(2, beforeSwitch.size());
		SystemPromptManager secondPrompt = new SystemPromptManager(new com.java.ai.cli.config.AgentConfig("prompts/system-prompt.txt"));
		agent.switchModel(secondModel, secondPrompt);
		assertSame(secondModel, agent.chatModel());
		assertEquals(beforeSwitch, agent.conversationHistory());
	}

	private static final class FakeChatModel implements ChatModel {

		private final ModelInfo modelInfo;

		private FakeChatModel(String provider, String model) {
			this.modelInfo = new ModelInfo(provider, model, "http://example.com");
		}

		@Override
		public ModelResponse chat(List<Message> messages) {
			return new ModelResponse("test response", List.of());
		}

		@Override
		public ModelInfo info() {
			return modelInfo;
		}
	}
}