package com.java.ai.cli.agent;

import java.util.List;
import java.util.Set;

import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelStreamHandler;

/**
 * Everything one turn of {@link AgentLoop} works on: the conversation, the question, the research budget and
 * rules, and the counters that decide when to retry or stop.
 */
final class TurnState {

	final List<Message> conversationHistory;
	final ModelStreamHandler handler;
	final Set<String> executedCallKeys;
	final int turnStartIndex;
	final String researchQuestion;
	final ResearchBudget researchBudget;
	final ResearchFailureState researchFailureState;
	final ResearchEnforcementState researchEnforcement;

	boolean duplicateToolCallSeen;
	boolean researchStalled;
	int stalledResearchIterations;
	boolean researchSynthesisRetryUsed;
	boolean groundedSynthesisRetryUsed;
	int consecutivePrematureFinals;

	TurnState(List<Message> conversationHistory, ModelStreamHandler handler, Set<String> executedCallKeys, int turnStartIndex, String researchQuestion,
			ResearchBudget researchBudget, ResearchFailureState researchFailureState, ResearchEnforcementState researchEnforcement) {
		this.conversationHistory = conversationHistory;
		this.handler = handler;
		this.executedCallKeys = executedCallKeys;
		this.turnStartIndex = turnStartIndex;
		this.researchQuestion = researchQuestion;
		this.researchBudget = researchBudget;
		this.researchFailureState = researchFailureState;
		this.researchEnforcement = researchEnforcement;
	}

	/** The messages of this turn only. */
	List<Message> currentTurn() {
		return com.java.ai.cli.agent.evidence.FetchedPages.currentTurnHistory(conversationHistory, turnStartIndex);
	}
}
