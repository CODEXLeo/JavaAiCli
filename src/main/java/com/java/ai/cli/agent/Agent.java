package com.java.ai.cli.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.MessageRole;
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
		String filteredInput = normalizeUserInput(input);
		conversationHistory.add(Message.user(filteredInput));
		int turnStart = conversationHistory.size();
		ModelResponse response = agentLoop.run(conversationHistory);
		String guarded = ResearchAnswerGuard.guard(filteredInput, response.content(), currentTurnHistory(turnStart));
		replaceFinalAssistantMessage(response.content(), guarded);
		return guarded;
	}

	public ModelResponse chatStreaming(String input, ModelStreamHandler handler) {
		Objects.requireNonNull(input, "input must not be null");
		Objects.requireNonNull(handler, "handler must not be null");
		String filteredInput = normalizeUserInput(input);
		conversationHistory.add(Message.user(filteredInput));
		int turnStart = conversationHistory.size();
		/*
		 * Buffer answers that require final evidence verification. This prevents
		 * unsupported birth dates or current-version claims from appearing in the
		 * terminal before the deterministic guard has inspected the fetched evidence.
		 */
		boolean guardFinalAnswer = ResearchAnswerGuard.isCurrentVersionQuestion(filteredInput) || ResearchAnswerGuard.isBirthDateQuestion(filteredInput);
		ModelResponse response = agentLoop.runStreaming(conversationHistory, guardFinalAnswer ? ModelStreamHandler.noop() : handler);
		String guarded = ResearchAnswerGuard.guard(filteredInput, response.content(), currentTurnHistory(turnStart));
		replaceFinalAssistantMessage(response.content(), guarded);
		if (guardFinalAnswer) {
			handler.onText(guarded);
			return new ModelResponse(guarded);
		}
		return response;
	}

	/**
	 * Applies privacy filtering, then corrects misspelled research-intent keywords
	 * ("latets" -> "latest"). Every research classifier downstream matches exact
	 * words, so an uncorrected typo silently disabled web research and let the
	 * model answer a time-sensitive question from memory.
	 */
	private String normalizeUserInput(String input) {
		return IntentTypoCorrector.correct(privacyFilter.filter(input));
	}

	/**
	 * Switches the active model while preserving conversation history.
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

	/**
	 * Messages produced during the current turn: everything after the real user
	 * message that started it. The previous implementation searched backwards for
	 * the last USER message, but AgentLoop appends synthetic USER messages
	 * (synthesis/grounding retry prompts) during a turn. The guard then saw none of
	 * the fetched pages and rejected answers that the evidence supported.
	 */
	private List<Message> currentTurnHistory(int turnStart) {
		int start = Math.max(0, Math.min(turnStart, conversationHistory.size()));
		return List.copyOf(conversationHistory.subList(start, conversationHistory.size()));
	}

	private void replaceFinalAssistantMessage(String oldContent, String newContent) {
		if (Objects.equals(oldContent, newContent)) {
			return;
		}
		for (int i = conversationHistory.size() - 1; i >= 0; i--) {
			Message message = conversationHistory.get(i);
			if (message.role() == MessageRole.ASSISTANT && message.content().equals(oldContent)) {
				conversationHistory.set(i, Message.assistant(newContent));
				return;
			}
		}
		/*
		 * Defensive fallback: retain the guarded answer in history if the final
		 * assistant message could not be matched exactly.
		 */
		conversationHistory.add(Message.assistant(newContent));
	}
}