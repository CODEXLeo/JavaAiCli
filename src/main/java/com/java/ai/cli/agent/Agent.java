package com.java.ai.cli.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.DefaultToolRegistry;
import com.java.ai.cli.tool.ToolRegistry;

public final class Agent {

	private final AgentLoop agentLoop;
	private final PrivacyFilter privacyFilter;
	private final List<Message> conversationHistory = new ArrayList<>();

	public Agent(ChatModel chatModel) {
		this(chatModel, DefaultToolRegistry.create());
	}

	public Agent(ChatModel chatModel, ToolRegistry toolRegistry) {
		this(chatModel, toolRegistry, new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")));
	}

	public Agent(ChatModel chatModel, ToolRegistry toolRegistry, SystemPromptManager systemPromptManager) {
		this(chatModel, toolRegistry, systemPromptManager, AgentContext.allowAllTools());
	}

	public Agent(ChatModel chatModel, ToolRegistry toolRegistry, SystemPromptManager systemPromptManager, AgentContext context) {

		this(chatModel, toolRegistry, systemPromptManager, context, new PrivacyFilter());
	}

	public Agent(ChatModel chatModel, ToolRegistry toolRegistry, SystemPromptManager systemPromptManager, AgentContext context, PrivacyFilter privacyFilter) {
		Objects.requireNonNull(chatModel, "chatModel must not be null");
		Objects.requireNonNull(toolRegistry, "toolRegistry must not be null");
		Objects.requireNonNull(systemPromptManager, "systemPromptManager must not be null");
		Objects.requireNonNull(context, "context must not be null");
		this.privacyFilter = Objects.requireNonNull(privacyFilter, "privacyFilter must not be null");
		this.agentLoop = new AgentLoop(chatModel, toolRegistry, systemPromptManager, context, privacyFilter);
	}

	public String chat(String input) {

		Objects.requireNonNull(input, "input must not be null");
		String filteredInput = privacyFilter.filter(input);
		conversationHistory.add(Message.user(filteredInput));
		ModelResponse response = agentLoop.run(conversationHistory);

		return response.content();
	}

	public ModelResponse chatStreaming(String input, ModelStreamHandler handler) {
		Objects.requireNonNull(input, "input must not be null");
		Objects.requireNonNull(handler, "handler must not be null");
		String filteredInput = privacyFilter.filter(input);
		conversationHistory.add(Message.user(filteredInput));
		return agentLoop.runStreaming(conversationHistory, handler);
	}

	/**
	 * Switches the active chat model while preserving the existing conversation
	 * history.
	 */
	public void switchModel(ChatModel chatModel, SystemPromptManager systemPromptManager) {
		agentLoop.switchModel(chatModel, systemPromptManager);
	}

	public ChatModel chatModel() {
		return agentLoop.chatModel();
	}

	public void clearConversation() {
		conversationHistory.clear();
	}

	public List<Message> conversationHistory() {
		return List.copyOf(conversationHistory);
	}

	public AgentContext context() {
		return agentLoop.context();
	}
}