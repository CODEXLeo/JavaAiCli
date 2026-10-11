package com.java.ai.cli.agent;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.MessageRole;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.ToolDefinition;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.tool.ToolResult;

public final class AgentLoop {

	public static final int DEFAULT_MAX_ITERATIONS = 8;
	private static final System.Logger LOGGER = System.getLogger(AgentLoop.class.getName());
	private static final Pattern RESULT_COUNT_PATTERN = Pattern.compile("(?im)^Results:\\s*(\\d+)\\s*$");
	private static final int MAX_LOG_QUERY_LENGTH = 120;
	private static final int MAX_LOG_PATH_LENGTH = 80;
	private static final int MAX_PARTIAL_RESULTS = 4;
	private static final int MAX_PARTIAL_RESULT_LENGTH = 1200;
	private ChatModel chatModel;
	private final ToolRegistry toolRegistry;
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
		Set<String> executedCallKeys = new HashSet<>();
		String researchQuestion = conversationHistory.stream().filter(message -> message.role() == MessageRole.USER).reduce((first, second) -> second).map(Message::content).orElse("");
		ResearchBudget researchBudget = new ResearchBudget(researchQuestion);
		boolean duplicateToolCallSeen = false;
		logDebug("Starting agent turn; maxIterations=" + maxIterations);
		for (int iteration = 1; iteration <= maxIterations; iteration++) {
			List<Message> messages = buildModelMessages(conversationHistory);
			List<ToolDefinition> tools = toolRegistry.definitions(context);
			logDebug("Iteration " + iteration + "/" + maxIterations + ": requesting model response; availableTools=" + tools.size());
			ModelResponse response = requestModel(messages, tools, handler);
			if (!response.hasToolCalls()) {
				String reason = duplicateToolCallSeen ? "MODEL_FINAL_ANSWER_AFTER_DUPLICATE_TOOL_CALL" : "MODEL_FINAL_ANSWER";
				logDebug("Stopping: reason=" + reason + "; iteration=" + iteration);
				return storeFinalResponse(response, conversationHistory);
			}
			logDebug("Iteration " + iteration + ": model requested " + response.toolCalls().size() + " tool call(s)");
			String filteredAssistantContent = privacyFilter.filter(response.content());
			conversationHistory.add(Message.assistant(filteredAssistantContent, response.toolCalls()));
			duplicateToolCallSeen |= executeToolCalls(
			        response.toolCalls(),
			        conversationHistory,
			        executedCallKeys,
			        iteration,
			        researchBudget);
		}
		String reason = duplicateToolCallSeen ? "ITERATION_LIMIT_AFTER_DUPLICATE_TOOL_CALL" : "ITERATION_LIMIT";
		logDebug("Stopping: reason=" + reason + "; maxIterations=" + maxIterations + "; requesting synthesis with tools disabled");
		return finalizeWithAvailableEvidence(conversationHistory, handler);
	}

	private ModelResponse requestModel(List<Message> messages, List<ToolDefinition> tools, ModelStreamHandler handler) {
		if (handler == null) {
			return chatModel.chat(messages, tools);
		}
		return chatModel.stream(messages, tools, new PrivacyAwareStreamHandler(handler));
	}

	private ModelResponse storeFinalResponse(ModelResponse response, List<Message> conversationHistory) {
		String filteredContent = privacyFilter.filter(response.content());
		conversationHistory.add(Message.assistant(filteredContent));
		return new ModelResponse(filteredContent);
	}

	private ModelResponse finalizeWithAvailableEvidence(List<Message> conversationHistory, ModelStreamHandler handler) {
		List<Message> messages = new ArrayList<>(buildModelMessages(conversationHistory));
		messages.add(Message.user("""
				The tool-call budget for this request has been reached.
				Do not request or perform more tools.
				Answer the original user request using the evidence already
				present in the conversation. Be explicit about what was
				verified and what remains uncertain. Do not invent missing
				facts. If the evidence is insufficient, give a concise partial
				answer and state the limitation.
				Research policy:
- Search and fetch budgets are enforced by the application.
- A blocked tool call will not execute.
- Do not retry a blocked call with cosmetic changes.
- Evaluate page title, HTTP status, publication/update date when available,
  and the actual page text.
- The evidence relevance assessment is a heuristic, not proof of support.
- If official sources disagree, identify the conflicting claims and prefer
  the current authoritative release information.
- If the conflict cannot be resolved with collected evidence, state that
  uncertainty instead of guessing.
				""".trim()));
		String content;
		try {
			// Do not stream final synthesis: forward its final text ourselves.
			ModelResponse response = chatModel.chat(List.copyOf(messages), List.of());
			String filtered = privacyFilter.filter(response.content());
			if (filtered == null || filtered.isBlank()) {
				logDebug("Final synthesis returned no text; " + "using collected tool evidence");
				content = partialAnswer(conversationHistory);
			} else {
				content = filtered;
			}
		} catch (RuntimeException exception) {
			logDebug("Final synthesis failed (" + exception.getClass().getSimpleName() + "); returning collected evidence");
			content = partialAnswer(conversationHistory);
		}
		conversationHistory.add(Message.assistant(content));
		// The CLI prints streamed handler text, not the returned content.
		if (handler != null && !content.isBlank()) {
			handler.onText(content);
		}
		logDebug("Stopping: reason=ITERATION_LIMIT_SYNTHESIS_COMPLETED" + "; answerCharacters=" + content.length());
		return new ModelResponse(content);
	}

	private String partialAnswer(List<Message> conversationHistory) {
		StringBuilder answer = new StringBuilder();
		answer.append("I reached the tool-call limit before completing the request.");
		List<String> evidence = new ArrayList<>();
		for (Message message : conversationHistory) {
			if (message.role() == MessageRole.TOOL && message.content() != null && !message.content().isBlank()) {
				evidence.add(message.content().trim());
			}
		}
		if (evidence.isEmpty()) {
			answer.append("\nNo usable tool results were collected, " + "so I cannot verify the answer.");
			return privacyFilter.filter(answer.toString());
		}
		answer.append("\n\nAvailable tool results:");
		int start = Math.max(0, evidence.size() - MAX_PARTIAL_RESULTS);
		for (int i = start; i < evidence.size(); i++) {
			String result = evidence.get(i);
			if (result.length() > MAX_PARTIAL_RESULT_LENGTH) {
				result = result.substring(0, MAX_PARTIAL_RESULT_LENGTH) + " ... [truncated]";
			}
			answer.append("\n\n- ").append(result);
		}
		answer.append("\n\nThese results have not been fully synthesized. " + "Treat them as evidence, not as a verified final answer.");
		return privacyFilter.filter(answer.toString());
	}

	/**
	 * Executes tool calls and returns true if a duplicate was encountered.
	 */

	private boolean executeToolCalls(List<ToolCall> toolCalls, List<Message> conversationHistory, Set<String> executedCallKeys, int iteration, ResearchBudget researchBudget) {
		boolean duplicateSeen = false;
		for (ToolCall toolCall : toolCalls) {
			String callKey = toolCall.name() + "\n" + toolCall.argumentsJson();
			ToolResult result;
			if (!executedCallKeys.add(callKey)) {
				duplicateSeen = true;
				logDebug("Iteration " + iteration + ": duplicate_tool_call=true" + "; tool=" + toolCall.name() + "; target=" + describeToolTarget(toolCall) + "; action=skipped");
				result = ToolResult.failure(toolCall.id(), toolCall.name(), "Repeated tool call skipped. Use the existing result " + "or choose a meaningfully different target.");
			} else {
				ResearchBudget.Decision decision = researchBudget.reserve(toolCall);
				if (!decision.allowed()) {
					logDebug("Iteration " + iteration + ": research_tool_blocked=true" + "; tool=" + toolCall.name() + "; target=" + describeToolTarget(toolCall) + "; reason=" + decision.reason()
							+ "; searches=" + researchBudget.searchCount() + "/" + ResearchBudget.MAX_SEARCHES + "; fetches=" + researchBudget.fetchCount() + "/" + ResearchBudget.MAX_FETCHES);
					result = ToolResult.failure(toolCall.id(), toolCall.name(), "Research policy blocked this tool call: " + decision.reason() + ". Use evidence already collected. "
							+ "If it is insufficient or conflicting, " + "state that limitation honestly.");
				} else {
					logDebug("Iteration " + iteration + ": executing tool=" + toolCall.name() + "; target=" + describeToolTarget(toolCall) + "; researchReason=" + decision.reason());
					try {
						result = toolRegistry.execute(toolCall, context);
					} catch (RuntimeException exception) {
						result = ToolResult.failure(toolCall.id(), toolCall.name(), "Tool execution failed: " + safeMessage(exception));
					}
					if (toolCall.name().equals("web_search") || toolCall.name().equals("web_fetch")) {
						researchBudget.record(toolCall.name(), result);
					}
				}
			}
			String formattedResult = formatToolResult(result);
			String filteredResult = privacyFilter.filter(formattedResult);
			String count = extractResultCount(formattedResult);
			String outcome = classifyToolOutcome(toolCall.name(), result.success(), count);
			logDebug("Iteration " + iteration + ": tool=" + toolCall.name() + "; success=" + result.success() + "; resultCount=" + count + "; outcome=" + outcome);
			if (toolCall.name().equals("web_search") || toolCall.name().equals("web_fetch")) {
				logDebug("Research state: searches=" + researchBudget.searchCount() + "/" + ResearchBudget.MAX_SEARCHES + "; fetches=" + researchBudget.fetchCount() + "/" + ResearchBudget.MAX_FETCHES
						+ "; conflictingEvidence=" + researchBudget.hasConflictingEvidence());
				if (toolCall.name().equals("web_fetch") && result.success()) {
					logDebug("Evidence assessment: " + researchBudget.evidenceSummary());
				}
			}
			conversationHistory.add(Message.tool(result, filteredResult));
		}
		return duplicateSeen;
	}

	private String classifyToolOutcome(String toolName, boolean success, String resultCount) {
		if (!success) {
			return "tool_failure";
		}
		if (!"web_search".equals(toolName)) {
			return "success";
		}
		if ("unavailable".equals(resultCount)) {
			return "result_count_unavailable";
		}
		if ("0".equals(resultCount)) {
			return "zero_results";
		}
		return "results_returned";
	}

	/**
	 * Returns a shortened, sanitized description of the tool target. For web_fetch,
	 * query parameters, fragments, credentials and URL values are deliberately
	 * excluded from logs.
	 */
	private String describeToolTarget(ToolCall toolCall) {
		try {
			var arguments = JsonParser.parseObject(toolCall.argumentsJson());
			if ("web_search".equals(toolCall.name())) {
				Object value = arguments.get("query");
				if (!(value instanceof String query) || query.isBlank()) {
					return "query=unavailable";
				}
				String safeQuery = privacyFilter.filter(query).replaceAll("\\s+", " ").trim();
				if (safeQuery.length() > MAX_LOG_QUERY_LENGTH) {
					safeQuery = safeQuery.substring(0, MAX_LOG_QUERY_LENGTH) + "...";
				}
				return "query=\"" + safeQuery + "\"";
			}
			if ("web_fetch".equals(toolCall.name())) {
				Object value = arguments.get("url");
				if (!(value instanceof String url) || url.isBlank()) {
					return "url=unavailable";
				}
				return describeUrlForLog(url);
			}
			if ("web_crawler".equals(toolCall.name())) {
				Object value = arguments.get("startUrl");
				if (!(value instanceof String url) || url.isBlank()) {
					value = arguments.get("url");
				}
				if (value instanceof String url && !url.isBlank()) {
					return describeUrlForLog(url);
				}
			}
			return "n/a";
		} catch (RuntimeException exception) {
			return "unavailable";
		}
	}

	private String describeUrlForLog(String value) {
		try {
			URI uri = URI.create(value.trim());
			String host = uri.getHost();
			if (host == null || host.isBlank()) {
				return "host=unavailable; path=unavailable";
			}
			host = host.toLowerCase(Locale.ROOT);
			// Never include user-info, query, fragment, or the full URL.
			String path = uri.getRawPath();
			if (path == null || path.isBlank()) {
				path = "/";
			}
			path = path.replaceAll("[\\r\\n\\t]", "");
			if (path.length() > MAX_LOG_PATH_LENGTH) {
				path = path.substring(0, MAX_LOG_PATH_LENGTH) + "...";
			}
			String safeTarget = privacyFilter.filter(host + path);
			return "hostPath=\"" + safeTarget + "\"";
		} catch (IllegalArgumentException exception) {
			return "hostPath=unavailable";
		}
	}

	/**
	 * Returns the result count, or "unavailable" if this is not a valid formatted
	 * search count. A successful search with Results: 0 is distinguishable from an
	 * unparseable result.
	 */
	private String extractResultCount(String result) {
		Matcher matcher = RESULT_COUNT_PATTERN.matcher(result);
		if (matcher.find()) {
			return matcher.group(1);
		}
		return "unavailable";
	}

	private void logDebug(String message) {
		if (Boolean.getBoolean("java-ai-cli.agent.debug")) {
			LOGGER.log(System.Logger.Level.INFO, "[agent] " + message);
		}
	}

	private String formatToolResult(ToolResult result) {
		if (result.success()) {
			return result.content();
		}
		return "Tool failed: " + result.content();
	}

	private String safeMessage(RuntimeException exception) {
		// Exception messages may contain URLs, query values, or response data.
		return exception.getClass().getSimpleName();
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

	private final class PrivacyAwareStreamHandler implements ModelStreamHandler {

		private final ModelStreamHandler delegate;

		private PrivacyAwareStreamHandler(ModelStreamHandler delegate) {
			this.delegate = delegate;
		}

		@Override
		public void onText(String text) {
			if (text == null || text.isEmpty()) {
				return;
			}
			String filtered = privacyFilter.filter(text);
			if (!filtered.isEmpty()) {
				delegate.onText(filtered);
			}
		}

		@Override
		public void onToolCall(ToolCall toolCall) {
			delegate.onToolCall(toolCall);
		}

		@Override
		public void onComplete(ModelResponse response) {
			// AgentLoop owns final conversation state.
		}

		@Override
		public void onError(RuntimeException exception) {
			delegate.onError(exception);
		}
	}
}
