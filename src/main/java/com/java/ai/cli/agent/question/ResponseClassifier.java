package com.java.ai.cli.agent.question;

import com.java.ai.cli.agent.question.QuestionClassifier;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Classifies a model's reply or a request text: a generic refusal, a knowledge gap, a simple conversational
 * request, and whether research has enough evidence to answer.
 */
public final class ResponseClassifier {

	private ResponseClassifier() {
	}

	public static final Pattern SIMPLE_CONVERSATION_REQUEST = Pattern.compile("(?i)^(?:hi|hello|hey|hiya|yo|good morning|good afternoon|good evening|good night|thanks|thank you|thx|"
			+ "who are you|what are you|what is your name|what's your name|what model are you|what model is this|" + "introduce yourself|tell me about yourself|who created you)[.!?\\s]*$");

	public static boolean isEventVerificationRefusal(String answer) {
		return Pattern
				.compile("(?is)\\b(?:couldn['’]?t|could not|cannot|can['’]?t|unable to)\\s+(?:verify|confirm|determine|establish)\\b|\\binconclusive\\b|\\bnot enough evidence\\b|\\bno verified result\\b")
				.matcher(Objects.requireNonNullElse(answer, "")).find();
	}

	public static boolean isGenericResearchRefusal(String response) {
		if (response == null || response.isBlank()) {
			return true;
		}
		String normalized = response.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
		boolean genericRefusal = normalized.equals("i apologize, but i'm unable to assist with that request.") || normalized.equals("i'm sorry, but i cannot help with that request.")
				|| normalized.equals("i cannot assist with that request.") || normalized.equals("i'm unable to help with that request.")
				|| normalized.contains("i need more context to provide an accurate response")
				|| normalized.matches("(?s).*\\b(?:i am|i'm|i\\s+am)\\s+(?:not able|unable)\\s+to\\s+answer\\s+(?:questions?\\s+)?about\\b.*")
				|| normalized.matches("(?s).*\\b(?:i do not|i don't|i\\s+dont)\\s+have\\s+(?:information|knowledge)\\s+(?:about|on)\\b.*")
				|| normalized.matches("(?s).*\\b(?:outside|beyond)\\s+my\\s+(?:scope|purpose|capabilities)\\b.*");
		boolean asksForMissingResearchContext = normalized.contains("original query") && (normalized.contains("tool response") || normalized.contains("tool result") || normalized.contains("tool output"));
		/*
		 * Some small local models ask the user to supply a URL or link that is already
		 * present in the search/fetch tool history. Treat that as a synthesis failure
		 * and retry once with the successfully fetched evidence included in the retry
		 * prompt.
		 */
		boolean asksUserToSupplyExistingSource = normalized
				.matches("(?s).*\\b(?:provide|share|send|paste|give(?: me)?)\\b" + ".{0,120}\\b(?:the )?(?:exact )?(?:official )?" + "(?:source )?(?:url|link|search result|tool response|tool output)\\b.*")
				|| normalized.matches("(?s).*\\b(?:url|link)\\b.{0,100}" + "\\b(?:from the search results|to fetch|to open|to read)\\b.*");
		return genericRefusal || asksForMissingResearchContext || asksUserToSupplyExistingSource;
	}

	public static boolean isKnowledgeGapResponse(String response, String question) {
		String normalized = Objects.requireNonNullElse(response, "").toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
		if (KNOWLEDGE_GAP_RESPONSE.matcher(normalized).find()) {
			return true;
		}
		boolean ordinaryFactualQuestion = Pattern.compile("(?is)^\\s*(?:who|what|when|where|which|how|why)\\b.{2,}").matcher(Objects.requireNonNullElse(question, "").trim()).find();
		boolean factualRefusal = normalized.matches("(?s).*\\b(?:not able|unable|cannot|can't|do not|don't|dont)\\b.{0,100}\\b(?:answer|provide information|discuss)\\b.*")
				|| normalized.matches("(?s).*\\b(?:not have|don't have|do not have)\\b.{0,80}\\b(?:information|knowledge|context)\\b.*");
		return ordinaryFactualQuestion && factualRefusal;
	}

	public static boolean isSimpleConversationalRequest(String question) {
		String normalized = Objects.requireNonNullElse(question, "").trim().replaceAll("\\s+", " ");
		if (normalized.isBlank() || !SIMPLE_CONVERSATION_REQUEST.matcher(normalized).matches()) {
			return false;
		}
		return !QuestionClassifier.EXPLICIT_WEB_RESEARCH_REQUEST.matcher(normalized).find() && !com.java.ai.cli.search.WebSearchDirective.isPresent(normalized) && !QuestionClassifier.CURRENT_VERSION_REQUEST.matcher(normalized).matches()
				&& !QuestionClassifier.isCurrentEventQuestion(normalized) && !QuestionClassifier.TIME_SENSITIVE_FACT_REQUEST.matcher(normalized).matches();
	}

	public static boolean shouldEscalateEmptyResponseToResearch(String question) {
		String normalized = Objects.requireNonNullElse(question, "").trim();
		if (normalized.isBlank()) {
			return false;
		}
		return QuestionClassifier.CURRENT_VERSION_REQUEST.matcher(normalized).matches() || QuestionClassifier.isCurrentEventQuestion(normalized)
				|| QuestionClassifier.TIME_SENSITIVE_FACT_REQUEST.matcher(normalized).matches() || QuestionClassifier.EXPLICIT_WEB_RESEARCH_REQUEST.matcher(normalized).find() || com.java.ai.cli.search.WebSearchDirective.isPresent(normalized)
				|| QuestionClassifier.EXPLICIT_FETCH_REQUEST.matcher(normalized).find();
	}

	public static final Pattern KNOWLEDGE_GAP_RESPONSE = Pattern
			.compile("(?is)(?:\\bi\\s+(?:do\\s+not|don't|dont)\\s+know\\b" + "|\\bi(?:'m|\\s+am)\\s+not\\s+sure\\b" + "|\\bi\\s+cannot\\s+(?:verify|confirm|determine|establish)\\b"
					+ "|\\bi\\s+(?:can't|cannot)\\s+reliably\\s+(?:answer|confirm|verify|determine)\\b" + "|\\bi\\s+don't\\s+have\\s+(?:enough|the\\s+necessary)\\s+(?:information|context|evidence)\\b"
					+ "|\\bthe\\s+available\\s+(?:information|evidence)\\s+is\\s+insufficient\\b" + "|\\bi\\s+(?:lack|do\\s+not\\s+have)\\s+access\\s+to\\s+(?:current|live|up-to-date|real-time)\\b"
					+ "|\\bthis\\s+is\\s+outside\\s+my\\s+(?:knowledge|training)\\b" + "|\\bi\\s+(?:do\\s+not|don't|dont)\\s+have\\s+(?:information|knowledge)\\s+(?:about|on)\\b"
					+ "|\\bi(?:'m|\\s+am)\\s+(?:not\\s+able|unable)\\s+to\\s+answer\\s+(?:questions?\\s+)?about\\b"
					// "I don't have current information about ..." (D-41)
					+ "|\\bi\\s+(?:do\\s+not|don't|dont)\\s+have\\s+(?:any\\s+)?(?:current|up-to-date|real-time|recent|live|the\\s+latest)\\s+(?:information|data|details)\\b)");
}
