package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import com.java.ai.cli.agent.log.AgentLog;

import com.java.ai.cli.agent.question.ResponseClassifier;
import com.java.ai.cli.agent.answer.EvidenceAnswers;
import com.java.ai.cli.agent.evidence.ClaimVerifier;
import com.java.ai.cli.agent.answer.SourceCitations;
import com.java.ai.cli.agent.evidence.FetchedPages;
import com.java.ai.cli.agent.question.QuestionClassifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.MessageRole;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ModelText;
import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.model.ToolDefinition;
import com.java.ai.cli.tool.ToolRegistry;

public final class AgentLoop {

	public static final int DEFAULT_MAX_ITERATIONS = 8;

	private ChatModel chatModel;
	private final ToolRegistry toolRegistry;
	private SystemPromptManager systemPromptManager;
	private final AgentContext context;
	private final PrivacyFilter privacyFilter;
	private final ResearchPrompts researchPrompts;
	private final ToolCallLog toolCallLog;
	private final ToolExecutor toolExecutor;
	private final ResearchRecovery researchRecovery;
	private final EvidenceAnswers evidenceAnswers;
	private final com.java.ai.cli.agent.evidence.ClaimVerifier claimVerifier = new com.java.ai.cli.agent.evidence.ClaimVerifier();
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
		this.evidenceAnswers = new EvidenceAnswers(this.privacyFilter);
		this.researchPrompts = new ResearchPrompts(this.privacyFilter);
		this.toolCallLog = new ToolCallLog(this.privacyFilter);
		this.researchRecovery = new ResearchRecovery(this.context, this.toolRegistry, this.evidenceAnswers);
		this.toolExecutor = new ToolExecutor(this.context, this.toolRegistry, this.privacyFilter, this.toolCallLog, this.researchRecovery::normalizeSearchToolCall);
		this.researchRecovery.useExecutor(this.toolExecutor);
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

	/*
	 * Plain factual questions on the local model. Its memory gets dates and names wrong, so
	 * these are researched with the free search engine, and a verified answer is cached: asking
	 * again costs nothing. (D-02)
	 */
	private final java.util.Optional<FactCache> factCache = FactCache.fromSystemProperty();

	private static final Pattern REFUSAL = Pattern.compile("(?is)^\\s*(?:i\\s+couldn['’]?t|i\\s+could\\s+not|i\\s+can['’]?t|i\\s+cannot|i\\s+found\\s+conflicting|i['’]?m\\s+sorry|not\\s+verified|i\\s+won['’]?t)");

	private boolean isPlainFactResearch(String question) {
		return isLocalModel() && QuestionClassifier.isPlainFactQuestion(question) && !ResearchAnswerGuard.isBirthDateQuestion(question)
				&& !QuestionClassifier.CURRENT_VERSION_REQUEST.matcher(Objects.requireNonNullElse(question, "")).matches() && !QuestionClassifier.isCurrentEventQuestion(question)
				&& !ResponseClassifier.isSimpleConversationalRequest(question);
	}

	private ModelResponse runInternal(List<Message> conversationHistory, ModelStreamHandler handler) {
		Objects.requireNonNull(conversationHistory, "conversationHistory must not be null");
		String question = conversationHistory.stream().filter(message -> message.role() == MessageRole.USER).reduce((first, second) -> second).map(Message::content).orElse("");
		boolean plainFact = factCache.isPresent() && isPlainFactResearch(question);
		if (plainFact && !com.java.ai.cli.search.WebSearchDirective.isPresent(question)) {
			java.util.Optional<String> cached = factCache.get().get(question);
			if (cached.isPresent()) {
				String answer = cached.get() + "\n\n(Saved answer, verified against a fetched page when it was first asked. Add \"search web\" to check again.)";
				conversationHistory.add(Message.assistant(answer));
				if (handler != null) {
					handler.onText(answer);
				}
				AgentLog.debug("Fact cache: answering a plain factual question from a saved, verified answer");
				return new ModelResponse(answer);
			}
		}
		int turnStartIndex = Math.max(0, conversationHistory.size() - 1);
		ModelResponse response = runTurn(conversationHistory, handler);
		if (plainFact && response != null && response.content() != null && !REFUSAL.matcher(response.content()).find()
				&& FetchedPages.hasSuccessfulHttpFetch(FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex))) {
			factCache.get().put(question, response.content());
			AgentLog.debug("Fact cache: saved the verified answer");
		}
		return response;
	}

	private ModelResponse runTurn(List<Message> conversationHistory, ModelStreamHandler handler) {
		Objects.requireNonNull(conversationHistory, "conversationHistory must not be null");
		Set<String> executedCallKeys = new HashSet<>();
		/*
		 * The final message supplied by Agent.chat()/chatStreaming() is the user
		 * message that begins this turn. Keep that boundary explicit: previous turns
		 * remain conversational context, but their tool results are not evidence for
		 * the current request.
		 */
		int turnStartIndex = Math.max(0, conversationHistory.size() - 1);
		String researchQuestion = conversationHistory.stream().filter(message -> message.role() == MessageRole.USER).reduce((first, second) -> second).map(Message::content).orElse("");
		ResearchBudget researchBudget = new ResearchBudget(researchQuestion);
		ResearchFailureState researchFailureState = new ResearchFailureState(privacyFilter);
		ResearchEnforcementState researchEnforcement = new ResearchEnforcementState(researchQuestion, context.allowsTool("web_fetch") && toolRegistry.contains("web_fetch"),
				isPlainFactResearch(researchQuestion));
		TurnState turn = new TurnState(conversationHistory, handler, executedCallKeys, turnStartIndex, researchQuestion, researchBudget, researchFailureState, researchEnforcement);
		String identityResponse = deterministicConversationResponse(researchQuestion);
		if (identityResponse != null) {
			conversationHistory.add(Message.assistant(identityResponse));
			if (handler != null) {
				handler.onText(identityResponse);
			}
			AgentLog.debug("Returning a deterministic greeting or trusted runtime identity without a model/tool call");
			return new ModelResponse(identityResponse);
		}
		AgentLog.debug("Starting agent turn; maxIterations=" + maxIterations);
		for (int iteration = 1; iteration <= maxIterations; iteration++) {
			List<Message> messages = messagesForIteration(turn);
			List<ToolDefinition> tools = toolsForIteration(turn);
			AgentLog.debug("Iteration " + iteration + "/" + maxIterations + ": requesting model response; availableTools=" + tools.size());
			ModelResponse response = requestModel(messages, tools, researchEnforcement.requiresSuccessfulFetch() ? null : handler);
			ModelResponse outcome = response.hasToolCalls() ? handleToolCalls(turn, iteration, response) : handleFinalAnswer(turn, iteration, response);
			if (outcome == STOP_RESEARCH) {
				break;
			}
			if (outcome != null && outcome != CONTINUE) {
				return outcome;
			}
		}
		return finishTurn(turn);
	}

	/** The messages for the next model request: the conversation, or a compact retry prompt for the local model, plus research reminders. */
	private List<Message> messagesForIteration(TurnState turn) {
		List<Message> conversationHistory = turn.conversationHistory;
		int turnStartIndex = turn.turnStartIndex;
		ResearchBudget researchBudget = turn.researchBudget;
		ResearchEnforcementState researchEnforcement = turn.researchEnforcement;
		List<Message> messages;
		if (compactSynthesisNext && isLocalModel() && conversationHistory.size() > turnStartIndex) {
			/*
			 * Send the earlier conversation and the retry prompt alone; it carries the evidence itself.
			 * (D-03)
			 */
			messages = new ArrayList<>(buildModelMessages(List.copyOf(conversationHistory.subList(0, turnStartIndex)), turnStartIndex));
			messages.add(conversationHistory.get(conversationHistory.size() - 1));
			AgentLog.debug("Synthesis retry: sending the retry prompt without the turn's tool history (local model)");
		} else {
			messages = new ArrayList<>(buildModelMessages(conversationHistory, turnStartIndex));
		}
		compactSynthesisNext = false;
		if (researchBudget.hasConflictingEvidence()) {
			messages.add(Message.user("Research integrity warning: fetched pages contain conflicting current-release claims (" + researchBudget.conflictingClaimsSummary()
					+ "). Do not present either claim as verified. " + "If the remaining research budget permits, seek another authoritative source to resolve the conflict. "
					+ "If it cannot be resolved with the available evidence, explicitly describe the conflicting claims and uncertainty."));
		}
		if (researchEnforcement.shouldPromptForFetch()) {
			messages.add(Message.user(researchEnforcement.continuationInstruction()));
		}
		return messages;
	}

	/** The tools offered to the model this iteration: none for a greeting, no web tools until research is authorised. */
	private List<ToolDefinition> toolsForIteration(TurnState turn) {
		String researchQuestion = turn.researchQuestion;
		ResearchEnforcementState researchEnforcement = turn.researchEnforcement;
		boolean simpleConversation = ResponseClassifier.isSimpleConversationalRequest(researchQuestion);
		List<ToolDefinition> tools;
		if (simpleConversation) {
			tools = List.of();
			AgentLog.debug("Tool-call safeguard: suppressing tools for a greeting or identity prompt");
		} else {
			List<ToolDefinition> permittedTools = toolRegistry.definitions(context);
			tools = researchEnforcement.webResearchAllowed() ? permittedTools : permittedTools.stream().filter(definition -> !FetchedPages.isWebResearchTool(definition.name())).toList();
			if (!researchEnforcement.webResearchAllowed()) {
				AgentLog.debug("Research policy: web tools withheld until research is authorized");
			}
		}
		return tools;
	}

	/** A sentinel: the tool-call handling ends the research loop and goes on to the closing synthesis. */
	private static final ModelResponse STOP_RESEARCH = new ModelResponse("");

	/**
	 * The model asked for tools. Run them, stop the loop when research is stalled, and try the answers the
	 * application can build from the pages fetched so far. Returns the turn's response, {@link #STOP_RESEARCH},
	 * or null for another iteration.
	 */
	private ModelResponse handleToolCalls(TurnState turn, int iteration, ModelResponse response) {
		List<Message> conversationHistory = turn.conversationHistory;
		ModelStreamHandler handler = turn.handler;
		Set<String> executedCallKeys = turn.executedCallKeys;
		int turnStartIndex = turn.turnStartIndex;
		String researchQuestion = turn.researchQuestion;
		ResearchBudget researchBudget = turn.researchBudget;
		ResearchFailureState researchFailureState = turn.researchFailureState;
		ResearchEnforcementState researchEnforcement = turn.researchEnforcement;
		turn.consecutivePrematureFinals = 0;
		AgentLog.debug("Iteration " + iteration + ": model requested " + response.toolCalls().size() + " tool call(s)");
		String filteredAssistantContent = privacyFilter.filter(response.content());
		List<ToolCall> effectiveToolCalls = new ArrayList<>(response.toolCalls().size());
		for (ToolCall requestedToolCall : response.toolCalls()) {
			effectiveToolCalls.add(researchRecovery.normalizeSearchToolCall(requestedToolCall, researchEnforcement, researchBudget, iteration));
		}
		conversationHistory.add(Message.assistant(filteredAssistantContent, effectiveToolCalls));
		int searchesBeforeCalls = researchBudget.searchCount();
		int fetchAttemptsBeforeCalls = researchBudget.fetchAttempts();
		boolean duplicateThisIteration = toolExecutor.executeToolCalls(effectiveToolCalls, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement);
		turn.duplicateToolCallSeen |= duplicateThisIteration;
		/*
		 * Repeating a blocked call never makes progress; go straight to the end of the turn, where
		 * independent reports are tried. (D-04)
		 */
		/*
		 * A search that cannot run is just as wasted as a repeated one. (D-05)
		 */
		boolean blockedSearchesOnly = !effectiveToolCalls.isEmpty() && effectiveToolCalls.stream().allMatch(call -> "web_search".equals(call.name()))
				&& researchBudget.searchCount() == searchesBeforeCalls;
		if ((duplicateThisIteration || blockedSearchesOnly) && researchEnforcement.isCurrentVersionQuestion() && researchBudget.searchCount() >= researchBudget.maxSearches()
				&& !researchEnforcement.successfulFetch()) {
			AgentLog.debug("Research safeguard: model repeated a blocked research call with the search budget spent; ending the research loop");
			return STOP_RESEARCH;
		}
		/*
		 * A call that cannot run makes no progress; write the answer from the fetched pages the
		 * first time this happens with the fetch budget spent, or the second time otherwise. Version
		 * questions keep their own stages above. (D-06)
		 */
		boolean researchCallsOnly = !effectiveToolCalls.isEmpty() && effectiveToolCalls.stream().allMatch(call -> "web_search".equals(call.name()) || "web_fetch".equals(call.name()));
		boolean noResearchProgress = researchCallsOnly && researchBudget.searchCount() == searchesBeforeCalls && researchBudget.fetchAttempts() == fetchAttemptsBeforeCalls;
		if (noResearchProgress && researchEnforcement.successfulFetch() && !researchEnforcement.isCurrentVersionQuestion()) {
			turn.stalledResearchIterations++;
			if (researchBudget.fetchCount() >= researchBudget.maxFetches() || turn.stalledResearchIterations >= 2) {
				AgentLog.debug("Research safeguard: model repeated a blocked or duplicate research call after a successful fetch; answering from the fetched pages");
				turn.researchStalled = true;
				return STOP_RESEARCH;
			}
		} else {
			turn.stalledResearchIterations = 0;
		}
		/*
		 * A successful HTTP response is not necessarily a useful biography. For
		 * birth-date questions, if the fetched page does not explicitly establish the
		 * subject's birth date, try other URLs from this turn's actual search results
		 * before giving up. The evidence guard remains the authority.
		 */
		if (ResearchAnswerGuard.isBirthDateQuestion(researchQuestion) && researchEnforcement.successfulFetch()
				&& !ResearchAnswerGuard.hasSupportedBirthDate(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex))) {
			researchRecovery.recoverBirthDateEvidence(researchQuestion, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement, turnStartIndex);
		}
		/*
		 * Current-version answers have a deterministic evidence path for supported
		 * official release pages. Run it immediately after a qualifying fetch instead
		 * of asking the model to synthesize first and only attempting recovery after
		 * the model has already produced an unsupported version. This also prevents a
		 * stale patch number (for example, JDK 17.0.20.1) from obscuring an explicit
		 * current feature-release statement (for example, JDK 26).
		 */
		if (researchEnforcement.isCurrentVersionQuestion() && researchBudget.fetchCount() > 0) {
			List<Message> currentEvidence = FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex);
			ModelResponse deterministic = evidenceAnswers.deterministicCurrentVersionResponse(researchQuestion, currentEvidence, handler);
			if (deterministic != null) {
				return deterministic;
			}
			/*
			 * A relevant page can still fail to establish the latest stable release. Use
			 * the remaining research budget for one targeted official-source search rather
			 * than depending on the model to phrase its uncertainty in a particular way.
			 */
			if (researchBudget.searchCount() < researchBudget.maxSearches() && researchBudget.fetchCount() < researchBudget.maxFetches()) {
				/*
				 * Use the generic research recovery path for every product. It searches the
				 * user's topic and relies on URL provenance checks before fetching.
				 */
				researchBudget.markLastSearchAsInsufficient();
				boolean recovered = researchRecovery.recoverRequiredResearch(researchQuestion, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement);
				if (recovered) {
					currentEvidence = FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex);
					deterministic = evidenceAnswers.deterministicCurrentVersionResponse(researchQuestion, currentEvidence, handler);
					if (deterministic != null) {
						return deterministic;
					}
				}
			}
		}
		return null;
	}

	/** The loop ended without an answer: try independent reports, then write the answer from the fetched pages or refuse. */
	private ModelResponse finishTurn(TurnState turn) {
		List<Message> conversationHistory = turn.conversationHistory;
		ModelStreamHandler handler = turn.handler;
		Set<String> executedCallKeys = turn.executedCallKeys;
		int turnStartIndex = turn.turnStartIndex;
		String researchQuestion = turn.researchQuestion;
		ResearchBudget researchBudget = turn.researchBudget;
		ResearchFailureState researchFailureState = turn.researchFailureState;
		ResearchEnforcementState researchEnforcement = turn.researchEnforcement;
		String reason = turn.researchStalled ? "RESEARCH_STALLED" : turn.duplicateToolCallSeen ? "ITERATION_LIMIT_AFTER_DUPLICATE_TOOL_CALL" : "ITERATION_LIMIT";
		AgentLog.debug("Stopping: reason=" + reason + "; maxIterations=" + maxIterations + "; requesting synthesis with tools disabled");
		/*
		 * Preserve search-failure diagnostics when research could not obtain usable
		 * results. Otherwise, retain the existing source-fetch limitation response.
		 */
		if (researchEnforcement.requiresSuccessfulFetch() && !researchEnforcement.successfulFetch()) {
			/*
			 * Searches returned pages, but none was fetched successfully (no official page
			 * among them). One extra search lets the independent-reports stage look for
			 * news reports. Not when every search failed: the provider is down.
			 */
			if (researchEnforcement.isCurrentVersionQuestion() && !researchEnforcement.searchedUrls.isEmpty()) {
				researchBudget.grantExtraSearch();
				ModelResponse reported = researchRecovery.independentReportsStage(researchQuestion, conversationHistory, executedCallKeys, maxIterations, researchBudget, researchFailureState, researchEnforcement,
						handler, turnStartIndex);
				if (reported != null) {
					return reported;
				}
			}
			return researchLimitationResponse(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), researchFailureState, researchEnforcement, handler);
		}
		return finalizeWithAvailableEvidence(researchQuestion, conversationHistory, researchFailureState, researchEnforcement, handler, turnStartIndex);
	}


	/** A sentinel: the final-answer handling asks for another iteration of the loop. */
	private static final ModelResponse CONTINUE = new ModelResponse("");

	/**
	 * The model replied without tool calls. Decide whether that reply can stand: answer from evidence the
	 * application can build itself, retry synthesis once, push research forward, or refuse. Returns the
	 * turn's response, or {@link #CONTINUE} for another iteration.
	 */
	private ModelResponse handleFinalAnswer(TurnState turn, int iteration, ModelResponse response) {
		ModelResponse outcome;
		if ((outcome = recoverResearchBeforeAnswer(turn, iteration, response)) != null) {
			return outcome;
		}
		if ((outcome = answerVersionFromFetchedPages(turn, iteration, response)) != null) {
			return outcome;
		}
		String candidateFinal = Objects.requireNonNullElse(response.content(), "").trim();
		if ((outcome = answerEventFromFetchedPages(turn, iteration, response, candidateFinal)) != null) {
			return outcome;
		}
		if ((outcome = recoverFromEmptyAnswer(turn, iteration, response, candidateFinal)) != null) {
			return outcome;
		}
		if ((outcome = escalateKnowledgeGap(turn, iteration, response, candidateFinal)) != null) {
			return outcome;
		}
		if ((outcome = rejectFabricatedSources(turn, iteration, response, candidateFinal)) != null) {
			return outcome;
		}
		if ((outcome = retryGenericRefusal(turn, iteration, response, candidateFinal)) != null) {
			return outcome;
		}
		if ((outcome = enforceGroundedClaims(turn, iteration, response, candidateFinal)) != null) {
			return outcome;
		}
		if ((outcome = rejectPrematureAnswer(turn, iteration, response, candidateFinal)) != null) {
			return outcome;
		}
		if ((outcome = rejectUnsupportedOfficialClaims(turn, iteration, response, candidateFinal)) != null) {
			return outcome;
		}
		return acceptFinalAnswer(turn, iteration, response);
	}

	/** Research is required but no qualifying page was fetched yet: search and fetch before letting the model answer. Returns null to go on to the next check. */
	private ModelResponse recoverResearchBeforeAnswer(TurnState turn, int iteration, ModelResponse response) {
		List<Message> conversationHistory = turn.conversationHistory;
		ModelStreamHandler handler = turn.handler;
		Set<String> executedCallKeys = turn.executedCallKeys;
		int turnStartIndex = turn.turnStartIndex;
		String researchQuestion = turn.researchQuestion;
		ResearchBudget researchBudget = turn.researchBudget;
		ResearchFailureState researchFailureState = turn.researchFailureState;
		ResearchEnforcementState researchEnforcement = turn.researchEnforcement;
			/*
			 * Recover before interpreting any model final text (including empty or
			 * malformed finals). A required-research request must get a real search and a
			 * qualifying fetch before the model is allowed to synthesize.
			 */
			if (researchEnforcement.requiresSuccessfulFetch() && !researchEnforcement.successfulFetch()
					&& researchRecovery.recoverRequiredResearch(researchQuestion, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement)) {
				turn.consecutivePrematureFinals = 0;
				if (researchEnforcement.successfulFetch()) {
					/*
					 * The generic recovery path stops after the first successful HTTP fetch. For
					 * birth-date questions, HTTP success is not enough: immediately inspect that
					 * page for an explicit, subject-matched birth-date claim and use the remaining
					 * fetch budget on another URL from the same search if the first page is
					 * irrelevant.
					 */
					if (ResearchAnswerGuard.isBirthDateQuestion(researchQuestion)
							&& !ResearchAnswerGuard.hasSupportedBirthDate(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex))) {
						researchRecovery.recoverBirthDateEvidence(researchQuestion, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement, turnStartIndex);
					}
					/*
					 * The evidence-built answer must get its turn first, as it does after a fetch the
					 * model asked for. (D-07)
					 */
					if (researchEnforcement.isCurrentVersionQuestion()) {
						ModelResponse deterministic = evidenceAnswers.deterministicCurrentVersionResponse(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), handler);
						if (deterministic != null) {
							return deterministic;
						}
						/*
						 * The pages fetched so far do not establish the version (Android: Google's
						 * pages still say "Beta"). Fetch independent reports instead; two must agree.
						 * One extra fetch is granted for this, once.
						 */
						deterministic = researchRecovery.independentReportsStage(researchQuestion, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement, handler,
								turnStartIndex);
						if (deterministic != null) {
							return deterministic;
						}
					}
					if (QuestionClassifier.isFifaWorldCupWinnerQuestion(researchQuestion)) {
						ModelResponse eventAnswer = evidenceAnswers.deterministicFifaWorldCupWinnerResponse(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), handler);
						if (eventAnswer != null) {
							return eventAnswer;
						}
						/*
						 * One news site is not enough on its own: fetch one more independent
						 * report while the fetch budget allows, then check agreement again.
						 */
						if (researchBudget.fetchCount() < researchBudget.maxFetches()) {
							researchBudget.markLastSearchAsInsufficient();
							if (researchRecovery.recoverRequiredResearch(researchQuestion, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement)) {
								eventAnswer = evidenceAnswers.deterministicFifaWorldCupWinnerResponse(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), handler);
								if (eventAnswer != null) {
									return eventAnswer;
								}
							}
						}
					}
					AgentLog.debug("Research recovery: required source fetched; returning to selected model for synthesis");
					return CONTINUE;
				}
				if (researchEnforcement.isCurrentVersionQuestion()) {
					// The official pages could not be fetched or established nothing: try independent reports.
					ModelResponse reported = researchRecovery.independentReportsStage(researchQuestion, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement,
							handler, turnStartIndex);
					if (reported != null) {
						return reported;
					}
				}
				if (ResearchAnswerGuard.isBirthDateQuestion(researchQuestion)) {
					/*
					 * No result of the first search was a trusted reference (fandom.com, kiddle.co, adacore.com and medium.com
					 * for "When was Ada Lovelace born?"), so nothing could be fetched. The reference-site search (D-23) used to
					 * run only after a successful fetch; it is the step this case needs. (D-76)
					 */
					researchRecovery.recoverBirthDateEvidence(researchQuestion, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement, turnStartIndex);
					if (researchEnforcement.successfulFetch()) {
						AgentLog.debug("Birth-date recovery: a reference page was fetched after the first search had none; returning to the model for synthesis");
						return CONTINUE;
					}
				}
				AgentLog.debug("Research recovery exhausted its permitted steps without a qualifying fetch");
				return researchLimitationResponse(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), researchFailureState, researchEnforcement, handler);
			}
		return null;
	}

	/** A current-version question with fetched pages: an answer built from the pages wins over the model text. Returns null to go on to the next check. */
	private ModelResponse answerVersionFromFetchedPages(TurnState turn, int iteration, ModelResponse response) {
		List<Message> conversationHistory = turn.conversationHistory;
		ModelStreamHandler handler = turn.handler;
		Set<String> executedCallKeys = turn.executedCallKeys;
		int turnStartIndex = turn.turnStartIndex;
		String researchQuestion = turn.researchQuestion;
		ResearchBudget researchBudget = turn.researchBudget;
		ResearchFailureState researchFailureState = turn.researchFailureState;
		ResearchEnforcementState researchEnforcement = turn.researchEnforcement;
			/*
			 * The model wants to answer a current-version question after pages were
			 * fetched: an answer built from those pages wins over the model's own text.
			 * It returns null when the pages don't establish the version, and then the
			 * model's answer is handled (and later guarded) exactly as before.
			 */
			// Any attempted fetch: a page with no version on it (source.android.com/docs) is not a
			// "successful" fetch, and that is exactly when independent reports are needed.
			if (researchEnforcement.isCurrentVersionQuestion() && (researchEnforcement.successfulFetch() || !researchEnforcement.fetchAttemptedUrls.isEmpty())) {
				ModelResponse deterministic = evidenceAnswers.deterministicCurrentVersionResponse(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), handler);
				if (deterministic != null) {
					return deterministic;
				}
				/*
				 * Run the independent-reports stage whether the app or the model drove the research. (D-08)
				 */
				deterministic = researchRecovery.independentReportsStage(researchQuestion, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement,
						handler, turnStartIndex);
				if (deterministic != null) {
					return deterministic;
				}
			}
		return null;
	}

	/** A tournament-result question: answer from an explicit result on a fetched page. Returns null to go on to the next check. */
	private ModelResponse answerEventFromFetchedPages(TurnState turn, int iteration, ModelResponse response, String candidateFinal) {
		List<Message> conversationHistory = turn.conversationHistory;
		ModelStreamHandler handler = turn.handler;
		Set<String> executedCallKeys = turn.executedCallKeys;
		int turnStartIndex = turn.turnStartIndex;
		String researchQuestion = turn.researchQuestion;
		ResearchBudget researchBudget = turn.researchBudget;
		ResearchFailureState researchFailureState = turn.researchFailureState;
		ResearchEnforcementState researchEnforcement = turn.researchEnforcement;
			/*
			 * If fetched text contains an explicit, year-matched FIFA World Cup outcome,
			 * answer from that evidence rather than trusting a hallucination or refusing
			 * despite having a directly supported result.
			 */
			if (researchEnforcement.requiresSuccessfulFetch() && QuestionClassifier.isFifaWorldCupWinnerQuestion(researchQuestion)) {
				List<Message> eventEvidence = FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex);
				ModelResponse evidenceAnswer = evidenceAnswers.deterministicFifaWorldCupWinnerResponse(researchQuestion, eventEvidence, handler);
				if (evidenceAnswer != null) {
					return evidenceAnswer;
				}
				if (ResponseClassifier.isEventVerificationRefusal(candidateFinal) && researchBudget.fetchCount() < researchBudget.maxFetches()) {
					researchBudget.markLastSearchAsInsufficient();
					if (researchRecovery.recoverRequiredResearch(researchQuestion, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement)) {
						return CONTINUE;
					}
				}
			}
		return null;
	}

	/** The model returned nothing usable (empty text or an empty JSON value). Returns null to go on to the next check. */
	private ModelResponse recoverFromEmptyAnswer(TurnState turn, int iteration, ModelResponse response, String candidateFinal) {
		List<Message> conversationHistory = turn.conversationHistory;
		ModelStreamHandler handler = turn.handler;
		Set<String> executedCallKeys = turn.executedCallKeys;
		int turnStartIndex = turn.turnStartIndex;
		String researchQuestion = turn.researchQuestion;
		ResearchBudget researchBudget = turn.researchBudget;
		ResearchFailureState researchFailureState = turn.researchFailureState;
		ResearchEnforcementState researchEnforcement = turn.researchEnforcement;
			if (candidateFinal.isBlank() || ResearchEnforcementState.EMPTY_FINAL_RESPONSE.matcher(candidateFinal).matches()) {
				/*
				 * Small local models sometimes emit an empty JSON object instead of either a
				 * natural-language answer or a valid tool call. If research tools are
				 * available, recover through the normal guarded research pipeline rather than
				 * repeatedly asking the same model for another empty response.
				 */
				if (!researchEnforcement.requiresSuccessfulFetch() && ResponseClassifier.shouldEscalateEmptyResponseToResearch(researchQuestion) && !ResponseClassifier.isSimpleConversationalRequest(researchQuestion)
						&& context.allowsTool("web_search") && context.allowsTool("web_fetch") && toolRegistry.contains("web_search") && toolRegistry.contains("web_fetch")
						&& researchEnforcement.escalateToResearch()) {
					AgentLog.debug("Empty-response safeguard: escalating to web research instead of retrying an empty final");
					if (iteration < maxIterations
							&& researchRecovery.recoverRequiredResearch(researchQuestion, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement)) {
						return CONTINUE;
					}
					return researchLimitationResponse(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), researchFailureState, researchEnforcement, handler);
				}
				turn.consecutivePrematureFinals++;
				AgentLog.debug("Response safeguard: rejected empty/malformed final response; iteration=" + iteration);
				if (iteration < maxIterations && turn.consecutivePrematureFinals < 2) {
					conversationHistory.add(Message.assistant(candidateFinal));
					conversationHistory.add(Message.user(
							"Your previous response was empty or contained only an empty JSON value. Produce a useful natural-language answer. If this request requires research, continue using the required tools before answering."));
					if (researchEnforcement.requiresSuccessfulFetch()) {
						researchEnforcement.requireContinuation();
					}
					return CONTINUE;
				}
				if (researchEnforcement.requiresSuccessfulFetch() && !researchEnforcement.successfulFetch()) {
					return researchLimitationResponse(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), researchFailureState, researchEnforcement, handler);
				}
				String fallback = simpleConversationFallback(researchQuestion);
				if (fallback == null || fallback.isBlank()) {
					fallback = "I couldn't produce a usable answer because the model returned an empty response. Please retry the request.";
				}
				conversationHistory.add(Message.assistant(fallback));
				if (handler != null) {
					handler.onText(fallback);
				}
				return new ModelResponse(fallback);
			}
		return null;
	}

	/** The model said it does not know: turn that into guarded research. Returns null to go on to the next check. */
	private ModelResponse escalateKnowledgeGap(TurnState turn, int iteration, ModelResponse response, String candidateFinal) {
		List<Message> conversationHistory = turn.conversationHistory;
		ModelStreamHandler handler = turn.handler;
		Set<String> executedCallKeys = turn.executedCallKeys;
		int turnStartIndex = turn.turnStartIndex;
		String researchQuestion = turn.researchQuestion;
		ResearchBudget researchBudget = turn.researchBudget;
		ResearchFailureState researchFailureState = turn.researchFailureState;
		ResearchEnforcementState researchEnforcement = turn.researchEnforcement;
			/*
			 * A model can finish with an explicit knowledge-gap statement even when the
			 * user did not ask for web research. Escalate that case into the same guarded
			 * search -> fetch -> synthesis workflow used for explicit research requests.
			 * This is deliberately generic: it does not encode product/version-specific
			 * answers. It cannot detect every confident hallucination, so the system prompt
			 * also tells the model to use tools for unfamiliar or unverifiable facts.
			 */
			if (!ResponseClassifier.isSimpleConversationalRequest(researchQuestion) && !researchEnforcement.searchForbidden() && !researchEnforcement.requiresSuccessfulFetch()
					&& ResponseClassifier.isKnowledgeGapResponse(candidateFinal, researchQuestion) && context.allowsTool("web_search") && context.allowsTool("web_fetch") && toolRegistry.contains("web_search")
					&& toolRegistry.contains("web_fetch") && researchEnforcement.escalateToResearch()) {
				AgentLog.debug("Knowledge-gap safeguard: model expressed uncertainty; escalating to web research");
				if (iteration < maxIterations
						&& researchRecovery.recoverRequiredResearch(researchQuestion, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement)) {
					return CONTINUE;
				}
				return researchLimitationResponse(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), researchFailureState, researchEnforcement, handler);
			}
		return null;
	}

	/** The model claims sources although no web tool ran this turn. Returns null to go on to the next check. */
	private ModelResponse rejectFabricatedSources(TurnState turn, int iteration, ModelResponse response, String candidateFinal) {
		List<Message> conversationHistory = turn.conversationHistory;
		ModelStreamHandler handler = turn.handler;
		Set<String> executedCallKeys = turn.executedCallKeys;
		int turnStartIndex = turn.turnStartIndex;
		String researchQuestion = turn.researchQuestion;
		ResearchBudget researchBudget = turn.researchBudget;
		ResearchFailureState researchFailureState = turn.researchFailureState;
		ResearchEnforcementState researchEnforcement = turn.researchEnforcement;
			/*
			 * A model that claims "pages fetched" or prints the application's bibliography
			 * header although no web tool ran in this turn has fabricated its sources.
			 * Observed with qwen2.5-coder:3b, which copied the footer of the previous
			 * answer. Escalate to real research when tools are available; otherwise
			 * strip the fabricated block before it reaches the user.
			 */
			boolean webResearchThisTurn = FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex).stream()
					.anyMatch(message -> message.role() == MessageRole.TOOL || message.toolCalls().stream().anyMatch(call -> FetchedPages.isWebResearchTool(call.name())));
			if (!webResearchThisTurn && SourceCitations.hasFabricatedProvenance(candidateFinal)) {
				if (!ResponseClassifier.isSimpleConversationalRequest(researchQuestion) && !researchEnforcement.searchForbidden() && context.allowsTool("web_search") && context.allowsTool("web_fetch")
						&& toolRegistry.contains("web_search") && toolRegistry.contains("web_fetch") && researchEnforcement.escalateToResearch()) {
					AgentLog.debug("Provenance safeguard: model fabricated a source list without any tool call; escalating to web research");
					if (iteration < maxIterations
							&& researchRecovery.recoverRequiredResearch(researchQuestion, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement)) {
						return CONTINUE;
					}
					return researchLimitationResponse(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), researchFailureState, researchEnforcement, handler);
				}
				// Invented "Source: https://..." lines go too: no page was fetched.
				String stripped = SourceCitations.stripApplicationFooter(candidateFinal).replaceAll("(?im)^\\s*Sources?:[^\\n]*https?://[^\\n]*$\\R?", "").trim();
				String cleaned = (stripped.isBlank() ? "I couldn't produce a verified answer." : stripped)
						+ "\n\nNote: no web research was performed for this answer; it comes from the model's built-in knowledge and may be outdated.";
				ModelResponse cleanedResponse = storeFinalResponse(new ModelResponse(cleaned), conversationHistory, researchFailureState, null);
				if (handler != null) {
					handler.onText(cleanedResponse.content());
				}
				return cleanedResponse;
			}
		return null;
	}

	/** The model refused although a page was fetched: retry synthesis once with the evidence. Returns null to go on to the next check. */
	private ModelResponse retryGenericRefusal(TurnState turn, int iteration, ModelResponse response, String candidateFinal) {
		List<Message> conversationHistory = turn.conversationHistory;
		ModelStreamHandler handler = turn.handler;
		int turnStartIndex = turn.turnStartIndex;
		String researchQuestion = turn.researchQuestion;
		ResearchEnforcementState researchEnforcement = turn.researchEnforcement;
			/*
			 * Some small local models return a generic refusal even after the application
			 * has successfully searched for and fetched a source. Give the selected model
			 * one explicit synthesis retry using the existing tool evidence. Do not perform
			 * another search/fetch here; the normal research budget and provenance checks
			 * remain authoritative.
			 */
			if (researchEnforcement.requiresSuccessfulFetch() && researchEnforcement.successfulFetch() && ResponseClassifier.isGenericResearchRefusal(candidateFinal)) {
				if (!turn.researchSynthesisRetryUsed && iteration < maxIterations) {
					turn.researchSynthesisRetryUsed = true;
					conversationHistory.add(Message.assistant(candidateFinal));
					conversationHistory.add(Message.user(researchPrompts.buildResearchSynthesisRetryPrompt(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex))));
					compactSynthesisNext = true;
					AgentLog.debug("Research synthesis recovery: retrying once after generic refusal");
					return CONTINUE;
				}
				return evidenceAnswers.fetchedEvidenceFallbackResponse(FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), handler);
			}
		return null;
	}

	/** A time-sensitive answer must be supported by the fetched pages: retry once, then fail closed. Returns null to go on to the next check. */
	private ModelResponse enforceGroundedClaims(TurnState turn, int iteration, ModelResponse response, String candidateFinal) {
		List<Message> conversationHistory = turn.conversationHistory;
		ModelStreamHandler handler = turn.handler;
		Set<String> executedCallKeys = turn.executedCallKeys;
		int turnStartIndex = turn.turnStartIndex;
		String researchQuestion = turn.researchQuestion;
		ResearchBudget researchBudget = turn.researchBudget;
		ResearchFailureState researchFailureState = turn.researchFailureState;
		ResearchEnforcementState researchEnforcement = turn.researchEnforcement;
			/*
			 * For time-sensitive outcomes, a successful fetch alone is not enough: the
			 * model must not invent a winner, score, date, or result that the fetched page
			 * does not support. Retry synthesis once with an explicit grounding
			 * instruction, then fail closed rather than returning an unsupported claim.
			 */
			if (((researchEnforcement.requiresSuccessfulFetch() && researchEnforcement.isTimeSensitiveFactQuestion())
					|| (researchEnforcement.successfulFetch() && QuestionClassifier.isPlainFactQuestion(researchQuestion)))
					&& claimVerifier.hasUnsupportedTimeSensitiveClaims(researchQuestion, candidateFinal, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex))) {
				/*
				 * Log the rejected answer and the failed claim, so a rejection can be diagnosed from the log. (D-09)
				 */
				AgentLog.debug("Research grounding safeguard: " + claimVerifier.lastReason() + "; rejected answer=\"" + AgentLog.abbreviateForLog(candidateFinal) + "\"");
				if (!turn.groundedSynthesisRetryUsed && iteration < maxIterations) {
					turn.groundedSynthesisRetryUsed = true;
					conversationHistory.add(Message.assistant(candidateFinal));
					/*
					 * A 2xx fetch is not sufficient if its content does not support the requested
					 * claim. Spend the remaining bounded budget on another distinct
					 * candidate/source before retrying synthesis.
					 */
					researchBudget.markLastSearchAsInsufficient();
					if (researchBudget.followUpSearchAllowed() && researchBudget.fetchCount() < researchBudget.maxFetches()) {
						int fetchAttemptsBefore = researchBudget.fetchAttempts();
						boolean supplementalAttempted = researchRecovery.recoverRequiredResearch(researchQuestion, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState,
								researchEnforcement);
						/*
						 * The recovery can stop after its search: the new results count as evidence, so it never
						 * fetches one. Fetch from them now. (D-10)
						 */
						if (supplementalAttempted && researchBudget.fetchAttempts() == fetchAttemptsBefore && researchBudget.fetchCount() < researchBudget.maxFetches()) {
							researchBudget.markLastSearchAsInsufficient();
							researchRecovery.recoverRequiredResearch(researchQuestion, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement);
						}
						if (supplementalAttempted) {
							AgentLog.debug("Research evidence recovery: inspected another " + "candidate/source after the first fetched " + "page failed claim validation");
							if (QuestionClassifier.isFifaWorldCupWinnerQuestion(researchQuestion)) {
								ModelResponse eventAnswer = evidenceAnswers.deterministicFifaWorldCupWinnerResponse(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), handler);
								if (eventAnswer != null) {
									return eventAnswer;
								}
							}
						}
					}
					conversationHistory.add(Message.user(researchPrompts.buildGroundedSynthesisRetryPrompt(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex))));
					compactSynthesisNext = true;
					AgentLog.debug("Research grounding safeguard: rejected unsupported " + "current-fact claims; retrying synthesis once");
					return CONTINUE;
				}
				/*
				 * The evidence validator and research-policy classifier intentionally have
				 * separate request patterns. If the validator identified a current-version
				 * claim as unsupported, always give the official-source deterministic extractor
				 * its chance before returning the generic fail-closed response. The extractor
				 * itself restricts products and source domains.
				 */
				List<Message> currentEvidence = FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex);
				ModelResponse deterministic = evidenceAnswers.deterministicCurrentVersionResponse(researchQuestion, currentEvidence, handler);
				if (deterministic != null) {
					return deterministic;
				}
				/*
				 * Spring release-blog pages are useful context but may not state the latest
				 * artifact version explicitly. If they are insufficient, perform one budgeted,
				 * provenance-checked search for the canonical Maven metadata URL before failing
				 * closed. Do not infer "latest" from a single old release announcement.
				 */
				/*
				 * Generic recovery: search the user's topic again when the fetched evidence
				 * cannot support the requested current fact. The recovery path may fetch only
				 * URLs returned by an executed web_search call.
				 */
				if (researchBudget.searchCount() < researchBudget.maxSearches() && researchBudget.fetchCount() < researchBudget.maxFetches()) {
					researchBudget.markLastSearchAsInsufficient();
					if (researchRecovery.recoverRequiredResearch(researchQuestion, conversationHistory, executedCallKeys, iteration, researchBudget, researchFailureState, researchEnforcement)) {
						return CONTINUE;
					}
				}
				return evidenceAnswers.unsupportedCurrentFactResponse(currentEvidence, handler);
			}
		return null;
	}

	/** The user required a fetched source and none succeeded yet. Returns null to go on to the next check. */
	private ModelResponse rejectPrematureAnswer(TurnState turn, int iteration, ModelResponse response, String candidateFinal) {
		List<Message> conversationHistory = turn.conversationHistory;
		ModelStreamHandler handler = turn.handler;
		int turnStartIndex = turn.turnStartIndex;
		String researchQuestion = turn.researchQuestion;
		ResearchFailureState researchFailureState = turn.researchFailureState;
		ResearchEnforcementState researchEnforcement = turn.researchEnforcement;
			/*
			 * Do not accept a final answer when the user explicitly required a qualifying
			 * source page to be fetched.
			 */
			if (researchEnforcement.requiresSuccessfulFetch() && !researchEnforcement.successfulFetch()) {
				turn.consecutivePrematureFinals++;
				if (turn.consecutivePrematureFinals >= 2) {
					AgentLog.debug("Research safeguard: stopping after repeated " + "final answers without required tool progress; " + "iteration=" + iteration);
					return researchLimitationResponse(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), researchFailureState, researchEnforcement, handler);
				}
				if (iteration < maxIterations) {
					researchEnforcement.requireContinuation();
					AgentLog.debug("Research safeguard: rejected premature final " + "answer; required page fetch has not succeeded; " + "iteration=" + iteration);
					return CONTINUE;
				}
				AgentLog.debug("Research safeguard: iteration limit reached " + "without a successful page fetch");
				return researchLimitationResponse(researchQuestion, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), researchFailureState, researchEnforcement, handler);
			}
		return null;
	}

	/** The answer claims official verification or cites URLs that were not fetched. Returns null to go on to the next check. */
	private ModelResponse rejectUnsupportedOfficialClaims(TurnState turn, int iteration, ModelResponse response, String candidateFinal) {
		List<Message> conversationHistory = turn.conversationHistory;
		ModelStreamHandler handler = turn.handler;
		int turnStartIndex = turn.turnStartIndex;
		ResearchEnforcementState researchEnforcement = turn.researchEnforcement;
			/*
			 * An answer must not claim official verification, cite unsearched URLs, or
			 * claim that a page was fetched when the application did not record a
			 * successful fetch.
			 */
			if (researchEnforcement.hasUnsupportedOfficialClaims(response.content())) {
				int rejectedClaims = researchEnforcement.registerRejectedOfficialClaim();
				if (rejectedClaims >= 2) {
					AgentLog.debug("Research safeguard: stopping after repeated " + "unsupported official-source claims; iteration=" + iteration);
					return researchEnforcement.officialClaimLimitationResponse(FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), handler);
				}
				researchEnforcement.requireOfficialClaimCorrection();
				AgentLog.debug("Research safeguard: rejected unsupported " + "official-source claims; requesting correction; " + "iteration=" + iteration);
				return CONTINUE;
			}
		return null;
	}

	/** Every check passed: attach the generated source list and store the answer. */
	private ModelResponse acceptFinalAnswer(TurnState turn, int iteration, ModelResponse response) {
		List<Message> conversationHistory = turn.conversationHistory;
		ModelStreamHandler handler = turn.handler;
		int turnStartIndex = turn.turnStartIndex;
		ResearchFailureState researchFailureState = turn.researchFailureState;
		ResearchEnforcementState researchEnforcement = turn.researchEnforcement;
			String reason = turn.duplicateToolCallSeen ? "MODEL_FINAL_ANSWER_AFTER_DUPLICATE_TOOL_CALL" : "MODEL_FINAL_ANSWER";
			AgentLog.debug("Stopping: reason=" + reason + "; iteration=" + iteration);
			List<Message> turnEvidence = FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex);
			boolean usedWebResearch = turnEvidence.stream().anyMatch(
					message -> (message.role() == MessageRole.TOOL && FetchedPages.isWebResearchToolOutput(message.content())) || message.toolCalls().stream().anyMatch(call -> FetchedPages.isWebResearchTool(call.name())));
			String finalText = usedWebResearch ? SourceCitations.appendFetchedSourceCitation(response.content(), turnEvidence) : response.content();
			ModelResponse responseToStore = new ModelResponse(finalText);
			ModelResponse finalResponse = storeFinalResponse(responseToStore, conversationHistory, researchFailureState, researchEnforcement.requiresSuccessfulFetch() ? null : handler);
			if (handler != null && researchEnforcement.requiresSuccessfulFetch()) {
				handler.onText(finalResponse.content());
			}
			return finalResponse;
	}



	/** The last history message is a self-contained synthesis prompt (it carries the evidence). */
	private boolean compactSynthesisNext;

	private ModelResponse researchLimitationResponse(String researchQuestion, List<Message> conversationHistory, ResearchFailureState researchFailureState, ResearchEnforcementState researchEnforcement,
			ModelStreamHandler handler) {
		if (researchEnforcement.freeSearchOnly && !FetchedPages.hasSuccessfulHttpFetch(conversationHistory)) {
			return labelledMemoryAnswer(researchQuestion, conversationHistory, handler);
		}
		if (QuestionClassifier.isFifaWorldCupWinnerQuestion(researchQuestion) && FetchedPages.hasSuccessfulHttpFetch(conversationHistory)) {
			ModelResponse eventAnswer = evidenceAnswers.deterministicFifaWorldCupWinnerResponse(researchQuestion, conversationHistory, handler);
			if (eventAnswer != null) {
				return eventAnswer;
			}
		}
		if (researchEnforcement.isTimeSensitiveFactQuestion() && FetchedPages.hasSuccessfulHttpFetch(conversationHistory)) {
			/*
			 * Some current-version questions are classified as time-sensitive facts by the
			 * policy layer but do not match its narrower current-version classifier. Before
			 * failing closed, try the evidence-only extractor used by the normal
			 * successful-fetch path. Keep this scoped to the original user question.
			 */
			ModelResponse deterministic = evidenceAnswers.deterministicCurrentVersionResponse(researchQuestion, conversationHistory, handler);
			if (deterministic != null) {
				return deterministic;
			}
			return evidenceAnswers.unsupportedCurrentFactResponse(conversationHistory, handler);
		}
		String disclosure = researchFailureState.disclosure();
		if (!disclosure.isBlank() && !researchEnforcement.hasOfficialSearchUrl()) {
			conversationHistory.add(Message.assistant(disclosure));
			if (handler != null) {
				handler.onText(disclosure);
			}
			return new ModelResponse(disclosure);
		}
		return researchEnforcement.limitationResponse(conversationHistory, handler);
	}

	/**
	 * The free search found nothing usable for a plain factual question. Answer from
	 * the model's memory, but say so: its dates and names are often wrong. Asked
	 * alone, without the earlier conversation, so a previous answer's date cannot
	 * leak in ("25 January 1897" for India's independence).
	 */
	private ModelResponse labelledMemoryAnswer(String question, List<Message> conversationHistory, ModelStreamHandler handler) {
		AgentLog.debug("Plain fact: the free search found nothing usable; answering from model memory, labelled unverified");
		String label = "Not verified: the free web search (SearXNG) found no usable page, so this answer comes from the model's memory, which often gets dates and names wrong. "
				+ "Add \"search web\" to check it with the search API.\n\n";
		String content;
		try {
			ModelResponse response = chatModel.chat(List.of(systemPromptManager.systemMessage(),
					Message.user(com.java.ai.cli.search.WebSearchDirective.strip(question) + "\n\nAnswer briefly from your own knowledge.")), List.of());
			content = response == null || response.content() == null || response.content().isBlank() ? "I don't know." : response.content().strip();
		} catch (RuntimeException exception) {
			content = "I don't know.";
		}
		String answer = privacyFilter.filter(label + content);
		conversationHistory.add(Message.assistant(answer));
		if (handler != null) {
			handler.onText(answer);
		}
		return new ModelResponse(answer);
	}

	private ModelResponse requestModel(List<Message> messages, List<ToolDefinition> tools, ModelStreamHandler handler) {
		// Model-specific markup is removed before any check reads the text (D-63).
		if (handler == null) {
			return withoutToolCallText(messages, tools, ModelText.clean(chatModel.chat(messages, tools)));
		}
		return ModelText.clean(chatModel.stream(messages, tools, new PrivacyAwareStreamHandler(handler)));
	}

	/*
	 * Asked for an answer with no tools offered, a small model may still write a tool call as text; the provider only
	 * parses that form when tools were offered, so it came back as the answer. Ask once more for plain text; if the reply
	 * is a tool call again, return no text, which every caller already treats as "no answer". (D-79)
	 */
	private static final String PLAIN_TEXT_REQUEST = "Tools are not available now. Answer the question in plain text, using only the pages already fetched in this conversation. Do not write a tool call.";

	private ModelResponse withoutToolCallText(List<Message> messages, List<ToolDefinition> tools, ModelResponse response) {
		if (response == null || response.hasToolCalls() || !ModelText.isToolCallText(response.content())) {
			return response;
		}
		AgentLog.debug("The model wrote a tool call as text where an answer was expected; asking once for plain text");
		List<Message> retry = new java.util.ArrayList<>(messages);
		retry.add(Message.user(PLAIN_TEXT_REQUEST));
		ModelResponse second = ModelText.clean(chatModel.chat(retry, tools));
		if (second != null && !second.hasToolCalls() && ModelText.isToolCallText(second.content())) {
			AgentLog.debug("The model wrote a tool call as text again; treating the reply as no answer");
			return new ModelResponse("");
		}
		return second;
	}

	private ModelResponse storeFinalResponse(ModelResponse response, List<Message> conversationHistory, ResearchFailureState researchFailureState, ModelStreamHandler handler) {
		String filteredContent = privacyFilter.filter(response.content());
		String disclosure = researchFailureState.disclosure();
		if (!disclosure.isBlank()) {
			filteredContent = disclosure;
			if (handler != null) {
				handler.onText("\n\n" + disclosure);
			}
		}
		conversationHistory.add(Message.assistant(filteredContent));
		return new ModelResponse(filteredContent);
	}

	private ModelResponse finalizeWithAvailableEvidence(String researchQuestion, List<Message> conversationHistory, ResearchFailureState researchFailureState,
			ResearchEnforcementState researchEnforcement, ModelStreamHandler handler, int turnStartIndex) {
		List<Message> currentTurn = FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex);
		if (researchEnforcement.successfulFetch() && QuestionClassifier.isFifaWorldCupWinnerQuestion(researchQuestion)) {
			ModelResponse eventAnswer = evidenceAnswers.deterministicFifaWorldCupWinnerResponse(researchQuestion, currentTurn, handler);
			if (eventAnswer != null) {
				return eventAnswer;
			}
		}
		List<Message> messages;
		if (researchEnforcement.successfulFetch()) {
			/*
			 * Send the earlier conversation plus one prompt holding the passages of each fetched page
			 * that bear on the question. (D-11)
			 */
			messages = new ArrayList<>(buildModelMessages(List.copyOf(conversationHistory.subList(0, turnStartIndex)), turnStartIndex));
			messages.add(Message.user(researchPrompts.buildResearchSynthesisRetryPrompt(researchQuestion, currentTurn)));
		} else {
			messages = new ArrayList<>(buildModelMessages(conversationHistory, turnStartIndex));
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
		}
		String content;
		try {
			ModelResponse response = withoutToolCallText(List.copyOf(messages), List.of(), chatModel.chat(List.copyOf(messages), List.of()));
			String filtered = privacyFilter.filter(response.content());
			if (filtered == null || filtered.isBlank()) {
				AgentLog.debug("Final synthesis returned no text; using collected tool evidence");
				content = evidenceAnswers.partialAnswer(FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex));
			} else {
				content = filtered;
			}
		} catch (RuntimeException exception) {
			AgentLog.debug("Final synthesis failed (" + exception.getClass().getSimpleName() + "); returning collected evidence");
			content = evidenceAnswers.partialAnswer(FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex));
		}
		/*
		 * This answer used to skip the claim check the normal path applies: a number
		 * the model remembered could reach the user unverified. Fail closed instead.
		 */
		if (((researchEnforcement.requiresSuccessfulFetch() && researchEnforcement.isTimeSensitiveFactQuestion())
				|| (researchEnforcement.successfulFetch() && QuestionClassifier.isPlainFactQuestion(researchQuestion)))
				&& claimVerifier.hasUnsupportedTimeSensitiveClaims(researchQuestion, content, FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex))) {
			AgentLog.debug("Research grounding safeguard: final synthesis rejected: " + claimVerifier.lastReason() + "; rejected answer=\"" + AgentLog.abbreviateForLog(content) + "\"");
			return evidenceAnswers.unsupportedCurrentFactResponse(FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex), handler);
		}
		List<Message> turnEvidence = FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex);
		boolean usedWebResearch = turnEvidence.stream()
				.anyMatch(message -> (message.role() == MessageRole.TOOL && FetchedPages.isWebResearchToolOutput(message.content())) || message.toolCalls().stream().anyMatch(call -> FetchedPages.isWebResearchTool(call.name())));
		if (usedWebResearch) {
			content = SourceCitations.appendFetchedSourceCitation(content, turnEvidence);
		}
		String disclosure = researchFailureState.disclosure();
		if (!disclosure.isBlank()) {
			content = disclosure;
		}
		conversationHistory.add(Message.assistant(content));
		if (handler != null && !content.isBlank()) {
			handler.onText(content);
		}
		AgentLog.debug("Stopping: reason=ITERATION_LIMIT_SYNTHESIS_COMPLETED" + "; answerCharacters=" + content.length());
		return new ModelResponse(content);
	}

	private String deterministicConversationResponse(String question) {
		String normalized = Objects.requireNonNullElse(question, "").toLowerCase(Locale.ROOT).replaceAll("[.!?]+$", "").replaceAll("\\s+", " ").trim();
		Set<String> greetings = Set.of("hi", "hello", "hey", "hiya", "yo", "good morning", "good afternoon", "good evening", "good night");
		if (greetings.contains(normalized)) {
			return "Hello! I'm the Java AI CLI assistant. How can I help you today?";
		}
		if (Set.of("thanks", "thank you", "thx").contains(normalized)) {
			return "You're welcome! What would you like help with next?";
		}
		Set<String> identityQuestions = Set.of("who are you", "what are you", "what is your name", "what's your name", "what model are you", "what model is this", "introduce yourself",
				"tell me about yourself", "who created you");
		if (!identityQuestions.contains(normalized)) {
			return null;
		}
		com.java.ai.cli.model.ModelInfo info = chatModel.info();
		String creator = switch (info.provider().toLowerCase(Locale.ROOT)) {
		case "openai" -> "OpenAI";
		default -> "Not specified by provider metadata";
		};
		Matcher creatorMatcher = Pattern.compile("(?im)^\\s*-?\\s*Model creator:\\s*(.+)$").matcher(systemPromptManager.runtimeIdentity());
		if (creatorMatcher.find()) {
			creator = creatorMatcher.group(1).trim();
		}
		if (normalized.equals("who created you")) {
			if (creator.toLowerCase(Locale.ROOT).startsWith("not specified")) {
				return "The active model is " + info.model() + ", served through " + info.provider()
						+ ". The configured runtime metadata does not identify who created this specific model; the provider/runtime is not necessarily the model creator. The Java AI CLI application is a separate component.";
			}
			return "The active model is " + info.model() + ", provided through " + info.provider() + "; the configured model creator is " + creator
					+ ". The Java AI CLI application is a separate component from the model.";
		}
		if (normalized.equals("what model are you") || normalized.equals("what model is this")) {
			return "This session is running " + info.model() + " through " + info.provider() + ". The application is Java AI CLI; the model and the application are separate components.";
		}
		return "I'm the Java AI CLI assistant, currently running " + info.model() + " through " + info.provider()
				+ ". I can help with programming, explanations, debugging, and web research when needed. The CLI application is separate from the underlying AI model.";
	}

	private String simpleConversationFallback(String question) {
		if (!ResponseClassifier.isSimpleConversationalRequest(question)) {
			return null;
		}
		String normalized = Objects.requireNonNullElse(question, "").toLowerCase(Locale.ROOT).replaceAll("[.!?]+$", "").trim();
		if (Set.of("hi", "hello", "hey", "hiya", "yo", "good morning", "good afternoon", "good evening", "good night").contains(normalized)) {
			return "Hello! I'm the Java AI CLI assistant. How can I help you today?";
		}
		if (normalized.equals("thanks") || normalized.equals("thank you") || normalized.equals("thx")) {
			return "You're welcome! What would you like help with next?";
		}
		com.java.ai.cli.model.ModelInfo info = chatModel.info();
		if (normalized.equals("who created you")) {
			return "I'm the Java AI CLI assistant. The active model is " + info.model() + " from " + info.provider() + "; the CLI application and the model are separate components.";
		}
		return "I'm the Java AI CLI assistant, currently running " + info.model() + " through " + info.provider() + ". I can help with programming, explanations, debugging, and web research when needed.";
	}

	private String safeMessage(RuntimeException exception) {
		// Exception messages may contain URLs, query values, or response data.
		return exception.getClass().getSimpleName();
	}

	public AgentContext context() {
		return context;
	}

	/*
	 * What the local model is shown of one fetched page. Its context is small: the
	 * system prompt alone is ~3,200 tokens, and Ollama silently drops the start of a
	 * conversation that does not fit. The full page stays in the history, where the
	 * evidence checks read it.
	 */
	private static final int LOCAL_MODEL_PAGE_CHARACTERS = 6000;

	private List<Message> buildModelMessages(List<Message> conversationHistory, int turnStartIndex) {
		List<Message> messages = new ArrayList<>(conversationHistory.size() + 1);
		messages.add(systemPromptManager.systemMessage());
		boolean localModel = isLocalModel();
		String turnQuestion = turnStartIndex < conversationHistory.size() ? conversationHistory.get(turnStartIndex).content() : "";
		for (int i = 0; i < conversationHistory.size(); i++) {
			Message message = conversationHistory.get(i);
			if (localModel && i >= turnStartIndex && message.role() == MessageRole.TOOL && message.content() != null && message.content().length() > LOCAL_MODEL_PAGE_CHARACTERS
					&& FetchedPages.HTTP_STATUS_PATTERN.matcher(message.content()).find()) {
				message = new Message(MessageRole.TOOL, EvidenceExcerpt.of(turnQuestion, message.content(), LOCAL_MODEL_PAGE_CHARACTERS), message.toolCalls(), message.toolCallId());
			}
			if (i < turnStartIndex) {
				/*
				 * Keep prior user/assistant conversation for continuity, but omit prior tool
				 * output and the assistant tool-call envelopes that refer to those outputs.
				 * This prevents stale research from entering the model's evidence context and
				 * avoids orphaned tool-call protocols.
				 */
				if (message.role() == MessageRole.TOOL || (message.role() == MessageRole.ASSISTANT && !message.toolCalls().isEmpty())) {
					continue;
				}
				if (message.role() == MessageRole.ASSISTANT) {
					String withoutFooter = SourceCitations.stripApplicationFooter(message.content());
					if (!withoutFooter.equals(message.content())) {
						message = Message.assistant(withoutFooter.isBlank() ? "(answer omitted)" : withoutFooter);
					}
				}
			}
			messages.add(message);
		}
		return List.copyOf(messages);
	}

	private boolean isLocalModel() {
		try {
			return "ollama-local".equals(chatModel.info().provider());
		} catch (RuntimeException exception) {
			return false;
		}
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
			String filtered = privacyFilter.filter(ModelText.cleanChunk(text));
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

	private boolean hasAdequateResearchEvidence(String question, List<Message> history) {
		if (ResearchAnswerGuard.isBirthDateQuestion(question)) {
			return ResearchAnswerGuard.hasSupportedBirthDate(question, history);
		}
		/*
		 * The current-version guard validates a version claim in a proposed answer. Do
		 * not treat the mere existence of a fetched page as proof of a current-version
		 * claim.
		 */
		if (ResearchAnswerGuard.isCurrentVersionQuestion(question)) {
			ModelResponse deterministic = evidenceAnswers.deterministicCurrentVersionResponse(question, history, null);
			return deterministic != null;
		}
		/*
		 * For other research questions, retain the existing successful-fetch
		 * requirement. More specific fact extractors can be added without changing the
		 * generic research contract.
		 */
		return FetchedPages.hasSuccessfulFetchedPage(history);
	}
}