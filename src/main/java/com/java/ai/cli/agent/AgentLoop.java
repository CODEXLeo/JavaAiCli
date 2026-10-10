package com.java.ai.cli.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.exception.AgentException;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.ToolDefinition;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.tool.ToolResult;

public final class AgentLoop {

	public static final int DEFAULT_MAX_ITERATIONS = 8;

	private ChatModel chatModel;
	private ToolRegistry toolRegistry;
	private SystemPromptManager systemPromptManager;
	private final AgentContext context;
	private final PrivacyFilter privacyFilter;
	private final int maxIterations;

	public AgentLoop(ChatModel chatModel, ToolRegistry toolRegistry) {
		this(chatModel, toolRegistry, new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter(), DEFAULT_MAX_ITERATIONS);
	}

	public AgentLoop(ChatModel chatModel, ToolRegistry toolRegistry, int maxIterations) {
		this(chatModel, toolRegistry, new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter(), maxIterations);
	}

	/*
	 * Backward-compatible constructor.
	 */
	public AgentLoop(ChatModel chatModel, ToolRegistry toolRegistry, SystemPromptManager systemPromptManager) {
		this(chatModel, toolRegistry, systemPromptManager, AgentContext.allowAllTools(), new PrivacyFilter(), DEFAULT_MAX_ITERATIONS);
	}

	public AgentLoop(ChatModel chatModel, ToolRegistry toolRegistry, SystemPromptManager systemPromptManager, AgentContext context) {
		this(chatModel, toolRegistry, systemPromptManager, context, new PrivacyFilter(), DEFAULT_MAX_ITERATIONS);
	}

	public AgentLoop(ChatModel chatModel, ToolRegistry toolRegistry, SystemPromptManager systemPromptManager, int maxIterations) {
		this(chatModel, toolRegistry, systemPromptManager, AgentContext.allowAllTools(), new PrivacyFilter(), maxIterations);
	}

	public AgentLoop(ChatModel chatModel, ToolRegistry toolRegistry, SystemPromptManager systemPromptManager, AgentContext context, PrivacyFilter privacyFilter) {
		this(chatModel, toolRegistry, systemPromptManager, context, privacyFilter, DEFAULT_MAX_ITERATIONS);
	}

	public AgentLoop(ChatModel chatModel, ToolRegistry toolRegistry, SystemPromptManager systemPromptManager, AgentContext context, int maxIterations) {
		this(chatModel, toolRegistry, systemPromptManager, context, new PrivacyFilter(), maxIterations);
	}

	public AgentLoop(ChatModel chatModel, ToolRegistry toolRegistry, SystemPromptManager systemPromptManager, AgentContext context, PrivacyFilter privacyFilter, int maxIterations) {
		this.chatModel = Objects.requireNonNull(chatModel, "chatModel must not be null");
		this.toolRegistry = Objects.requireNonNull(toolRegistry, "toolRegistry must not be null");
		this.systemPromptManager = Objects.requireNonNull(systemPromptManager, "systemPromptManager must not be null");
		this.context = Objects.requireNonNull(context, "context must not be null");
		this.privacyFilter = Objects.requireNonNull(privacyFilter, "privacyFilter must not be null");

		if (maxIterations < 1) {
			throw new IllegalArgumentException("maxIterations must be at least 1");
		}

		this.maxIterations = maxIterations;
	}

	/**
	 * Switches the active model and runtime system identity.
	 *
	 * <p>
	 * Conversation history is intentionally not modified here.
	 * </p>
	 */
	public void switchModel(ChatModel chatModel, SystemPromptManager systemPromptManager) {
		this.chatModel = Objects.requireNonNull(chatModel, "chatModel must not be null");
		this.systemPromptManager = Objects.requireNonNull(systemPromptManager, "systemPromptManager must not be null");
	}

	public ChatModel chatModel() {
		return chatModel;
	}

	public SystemPromptManager systemPromptManager() {
		return systemPromptManager;
	}

	public ModelResponse run(List<Message> conversationHistory) {
		return runInternal(conversationHistory, null);
	}

	public ModelResponse runStreaming(List<Message> conversationHistory, ModelStreamHandler handler) {
		Objects.requireNonNull(handler, "handler must not be null");
		return runInternal(conversationHistory, handler);
	}

	private ModelResponse runInternal(List<Message> conversationHistory, ModelStreamHandler handler) {
		Objects.requireNonNull(conversationHistory, "conversationHistory must not be null");
		for (int iteration = 1; iteration <= maxIterations; iteration++) {
			List<Message> messages = buildModelMessages(conversationHistory);
			List<ToolDefinition> tools = toolRegistry.definitions(context);
			ModelResponse response;

			if (handler == null) {
				response = chatModel.chat(messages, tools);
			} else {
				response = chatModel.stream(messages, tools, new PrivacyAwareStreamHandler(handler));
			}

			if (!response.hasToolCalls()) {
				String filteredContent = privacyFilter.filter(response.content());
				ModelResponse filteredResponse = new ModelResponse(filteredContent, response.toolCalls());
				conversationHistory.add(Message.assistant(filteredContent));
				return filteredResponse;
			}

			String filteredAssistantContent = privacyFilter.filter(response.content());
			conversationHistory.add(Message.assistant(filteredAssistantContent, response.toolCalls()));
			executeToolCalls(response.toolCalls(), conversationHistory);
		}
		throw new AgentException("Agent stopped after reaching the " + "maximum tool-call iterations: " + maxIterations);
	}

	public AgentContext context() {
		return context;
	}

	private List<Message> buildModelMessages(List<Message> conversationHistory) {
		List<Message> messages = new ArrayList<>(conversationHistory.size() + 1);
		messages.add(systemPromptManager.systemMessage());
		messages.addAll(conversationHistory);

		return List.copyOf(messages);
	}

	private void executeToolCalls(List<ToolCall> toolCalls, List<Message> conversationHistory) {
		for (ToolCall toolCall : toolCalls) {

			ToolResult result;

			try {
				result = toolRegistry.execute(toolCall, context);
			} catch (RuntimeException exception) {
				result = ToolResult.failure(toolCall.id(), toolCall.name(), "Tool execution failed: " + safeMessage(exception));
			}
			String filteredResult = privacyFilter.filter(formatToolResult(result));
			conversationHistory.add(Message.tool(result, filteredResult));
		}
	}

	private String formatToolResult(ToolResult result) {
		if (result.success()) {
			return result.content();
		}
		return "Tool failed: " + result.content();
	}

	private String safeMessage(RuntimeException exception) {
		String message = exception.getMessage();
		if (message == null || message.isBlank()) {

			return exception.getClass().getSimpleName();
		}

		return message;
	}

	private final class PrivacyAwareStreamHandler
			implements ModelStreamHandler {

		private final ModelStreamHandler delegate;

		private PrivacyAwareStreamHandler(
				ModelStreamHandler delegate) {

			this.delegate = delegate;
		}

		@Override
		public void onText(String text) {

			if (text == null
					|| text.isEmpty()) {
				return;
			}

			String filtered =
					privacyFilter.filter(text);

			if (!filtered.isEmpty()) {
				delegate.onText(filtered);
			}
		}

		@Override
		public void onToolCall(
				ToolCall toolCall) {

			delegate.onToolCall(toolCall);
		}

		@Override
		public void onComplete(
				ModelResponse response) {

			/*
			 * AgentLoop owns final conversation
			 * state, so the delegate does not
			 * receive the provider's raw response.
			 */
		}

		@Override
		public void onError(
				RuntimeException exception) {

			delegate.onError(exception);
		}
	}
}