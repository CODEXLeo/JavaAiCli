package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import com.java.ai.cli.agent.log.AgentLog;

import com.java.ai.cli.agent.evidence.FetchedPages;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.model.ToolResult;
import java.util.List;
import java.util.Set;

/**
 * Runs the tool calls of one model response under the research rules: provenance (no guessed URLs), the
 * search and fetch budget, duplicate protection and crawler limits. Every result is recorded, captured and
 * privacy-filtered before it enters the conversation.
 */
final class ToolExecutor {

	/** Rewrites a model's web_search call before it runs (typo stripping, off-topic replacement, free-only engines). */
	@FunctionalInterface
	interface SearchCallRewriter {
		ToolCall rewrite(ToolCall call, ResearchEnforcementState researchEnforcement, ResearchBudget researchBudget, int iteration);
	}

	private final AgentContext context;
	private final ToolRegistry toolRegistry;
	private final PrivacyFilter privacyFilter;
	private final ToolCallLog toolCallLog;
	private final SearchCallRewriter searchCallRewriter;

	ToolExecutor(AgentContext context, ToolRegistry toolRegistry, PrivacyFilter privacyFilter, ToolCallLog toolCallLog, SearchCallRewriter searchCallRewriter) {
		this.context = context;
		this.toolRegistry = toolRegistry;
		this.privacyFilter = privacyFilter;
		this.toolCallLog = toolCallLog;
		this.searchCallRewriter = searchCallRewriter;
	}

	/**
	 * Executes tool calls and returns true if a duplicate was encountered.
	 */
	/**
	 * Executes tool calls and returns true if a duplicate was encountered.
	 */
	boolean executeToolCalls(List<ToolCall> toolCalls, List<Message> conversationHistory, Set<String> executedCallKeys, int iteration, ResearchBudget researchBudget,
			ResearchFailureState researchFailureState, ResearchEnforcementState researchEnforcement) {
		boolean duplicateSeen = false;
		for (ToolCall requestedToolCall : toolCalls) {
			ToolCall toolCall = searchCallRewriter.rewrite(requestedToolCall, researchEnforcement, researchBudget, iteration);
			String callKey = toolCall.name() + "\n" + toolCall.argumentsJson();
			ToolResult result;
			boolean toolExecutionAttempted = false;
			boolean exactDuplicate = executedCallKeys.contains(callKey);
			boolean searchCall = "web_search".equals(toolCall.name());
			String fetchBlockReason = researchEnforcement.fetchBlockReason(toolCall);
			boolean rejectedUnverifiedFetch = fetchBlockReason != null;
			if (FetchedPages.isWebResearchTool(toolCall.name()) && !researchEnforcement.webResearchAllowed()) {
				executedCallKeys.add(callKey);
				AgentLog.debug("Iteration " + iteration + ": research safeguard blocked web tool without research authorization; tool=" + toolCall.name());
				result = ToolResult.failure(toolCall.id(), toolCall.name(),
						"The application withheld web research because this request does not require it or the user explicitly prohibited it. Answer from existing knowledge, or state uncertainty. Do not retry web tools for this turn.");
			} else if ("web_crawler".equals(toolCall.name()) && researchEnforcement.shouldBlockCrawler()) {
				/*
				 * Focused source verification should use search -> fetch. Avoid unnecessary
				 * crawling unless the user explicitly requested a crawl.
				 */
				executedCallKeys.add(callKey);
				AgentLog.debug("Iteration " + iteration + ": research safeguard blocked unnecessary " + "web_crawler call");
				result = ToolResult.failure(toolCall.id(), toolCall.name(), "This request requires focused source verification, not a " + "site crawl. Use web_search to find a source URL, "
						+ "then web_fetch that exact URL. The crawler was " + "blocked to preserve the original question and " + "source evidence in context.");
			} else if (rejectedUnverifiedFetch) {
				researchEnforcement.requireContinuationAfterBlockedFetch();
				if (researchEnforcement.lastFetchBlockedForSourceQuality) {
					/*
					 * The search returned only sites this question cannot use, so it failed as
					 * evidence: allow one different search instead of refusing it (D-62).
					 */
					researchBudget.markLastSearchAsInsufficient();
				}
				AgentLog.debug("Iteration " + iteration + ": research safeguard blocked unverified fetch; " + "reason=" + fetchBlockReason);
				result = ToolResult.failure(toolCall.id(), toolCall.name(), fetchBlockReason);
			} else if (exactDuplicate && !searchCall) {
				/*
				 * Non-search tools retain exact-call duplicate protection. Search retries are
				 * controlled by ResearchBudget.
				 */
				duplicateSeen = true;
				AgentLog.debug("Iteration " + iteration + ": duplicate_tool_call=true" + "; tool=" + toolCall.name() + "; target=" + toolCallLog.describeToolTarget(toolCall) + "; action=skipped");
				result = ToolResult.failure(toolCall.id(), toolCall.name(), "Repeated tool call skipped. Use the existing result " + "or choose a meaningfully different target.");
			} else {
				executedCallKeys.add(callKey);
				ResearchBudget.Decision decision = researchBudget.reserve(toolCall);
				if (!decision.allowed() && decision.reason().equals("fetch budget exhausted") && earnsReleasePageFetch(toolCall, conversationHistory, researchEnforcement)
						&& researchBudget.grantExtraFetch()) {
					AgentLog.debug("Iteration " + iteration + ": granted one more fetch for an official release page; the pages fetched so far did not establish the version");
					decision = researchBudget.reserve(toolCall);
				}
				if (!decision.allowed()) {
					if (searchCall && decision.reason().contains("duplicate")) {
						duplicateSeen = true;
						researchFailureState.markDuplicateRetryBlocked();
					}
					AgentLog.debug("Iteration " + iteration + ": research_tool_blocked=true" + "; tool=" + toolCall.name() + "; target=" + toolCallLog.describeToolTarget(toolCall) + "; reason=" + decision.reason()
							+ "; searches=" + researchBudget.searchCount() + "/" + researchBudget.maxSearches() + "; fetches=" + researchBudget.fetchCount() + "/" + researchBudget.maxFetches());
					result = ToolResult.failure(toolCall.id(), toolCall.name(), "Research policy blocked this tool call: " + decision.reason() + ". Use evidence already collected. "
							+ "If it is insufficient or conflicting, " + "state that limitation honestly.");
				} else {
					if (searchCall && decision.reason().contains("retry after previous failed search")) {
						researchFailureState.markRetryExecuted();
					}
					AgentLog.debug("Iteration " + iteration + ": executing tool=" + toolCall.name() + "; target=" + toolCallLog.describeToolTarget(toolCall) + "; researchReason=" + decision.reason());
					try {
						toolExecutionAttempted = true;
						result = toolRegistry.execute(toolCall, context);
					} catch (RuntimeException exception) {
						result = ToolResult.failure(toolCall.id(), toolCall.name(), "Tool execution failed: " + exception.getClass().getSimpleName());
					}
					if (!rejectedUnverifiedFetch && ("web_search".equals(toolCall.name()) || "web_fetch".equals(toolCall.name()))) {
						researchBudget.record(toolCall, result);
					}
				}
			}
			if (toolExecutionAttempted && !rejectedUnverifiedFetch && ("web_search".equals(toolCall.name()) || "web_fetch".equals(toolCall.name()))) {
				PageCapture.capture(researchEnforcement.question, toolCall.name(), toolCallLog.toolTargetForCapture(toolCall), result.content());
			}
			String formattedResult = formatToolResult(result);
			String filteredResult = privacyFilter.filter(formattedResult);
			String count = FetchedPages.extractResultCount(formattedResult);
			if (toolExecutionAttempted && !rejectedUnverifiedFetch && ("web_search".equals(toolCall.name()) || "web_fetch".equals(toolCall.name()))) {
				researchEnforcement.record(toolCall, result, count);
				if ("web_search".equals(toolCall.name()) && researchEnforcement.requiresOfficialDomain() && !researchEnforcement.hasOfficialSearchUrl()) {
					researchBudget.markLastSearchAsInsufficient();
				}
			}
			String outcome = toolCallLog.classifyToolOutcome(toolCall.name(), result.success(), count);
			if ("web_search".equals(toolCall.name()) && toolExecutionAttempted) {
				researchFailureState.record(result, count);
				if (!result.success()) {
					AgentLog.debug("Search failure detail: " + researchFailureState.logFailureDetail(result.content()));
				}
			}
			AgentLog.debug("Iteration " + iteration + ": tool=" + toolCall.name() + "; success=" + result.success() + "; resultCount=" + count + "; outcome=" + outcome
					+ (result.success() || toolCall.name().equals("web_search") ? "" : "; error=" + FetchedPages.firstLine(result.content())));
			if ("web_search".equals(toolCall.name()) || "web_fetch".equals(toolCall.name())) {
				AgentLog.debug("Research state: searches=" + researchBudget.searchCount() + "/" + researchBudget.maxSearches() + "; fetches=" + researchBudget.fetchCount() + "/" + researchBudget.maxFetches()
						+ "; conflictingEvidence=" + researchBudget.hasConflictingEvidence());
				if ("web_fetch".equals(toolCall.name()) && result.success()) {
					AgentLog.debug("Evidence assessment: " + researchBudget.evidenceSummary());
				}
			}
			String modelVisibleResult = researchEnforcement.annotateSearchResult(toolCall, filteredResult);
			conversationHistory.add(Message.tool(result, privacyFilter.filter(modelVisibleResult)));
		}
		return duplicateSeen;
	}

	String formatToolResult(ToolResult result) {
		if (result.success()) {
			return result.content();
		}
		return "Tool failed: " + result.content();
	}

	/**
	 * The fetches went to pages that did not establish the version (a milestone post,
	 * an old release's docs) and a later search returned the product's own release page.
	 * One more fetch, once per question, for that page. (D-68)
	 */
	private static boolean earnsReleasePageFetch(ToolCall toolCall, List<Message> conversationHistory, ResearchEnforcementState researchEnforcement) {
		if (!toolCall.name().equals("web_fetch")) {
			return false;
		}
		String question = java.util.Objects.requireNonNullElse(researchEnforcement.question, "");
		com.java.ai.cli.version.VersionSubject subject = com.java.ai.cli.version.VersionProfiles.detect(question);
		if (!subject.isKnown() || !com.java.ai.cli.agent.question.QuestionClassifier.CURRENT_VERSION_REQUEST.matcher(question).matches()) {
			return false;
		}
		String url;
		try {
			url = (String) com.java.ai.cli.json.JsonParser.parseObject(toolCall.argumentsJson()).get("url");
		} catch (RuntimeException exception) {
			return false;
		}
		if (url == null || !researchEnforcement.searchedUrls.contains(researchEnforcement.normalizeUrl(url)) || !subject.profile().isReleasePage(url) || subject.profile().isVersionScoped(url)) {
			return false;
		}
		return com.java.ai.cli.version.StructuredVersionEvidence.best(subject, com.java.ai.cli.agent.evidence.FetchedPages.successfulFetchedPages(conversationHistory)).isEmpty();
	}
}
