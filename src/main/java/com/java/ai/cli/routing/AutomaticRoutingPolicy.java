package com.java.ai.cli.routing;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Deterministic, dependency-free routing heuristics for model and web-search
 * selection. These rules are intentionally conservative: configured defaults
 * remain the fallback when the request does not clearly indicate a route.
 */
public final class AutomaticRoutingPolicy {

	private AutomaticRoutingPolicy() {
	}

	public static String selectModel(String input, String defaultModel, List<String> supportedModels) {
		Objects.requireNonNull(input, "input must not be null");
		Objects.requireNonNull(defaultModel, "defaultModel must not be null");
		Objects.requireNonNull(supportedModels, "supportedModels must not be null");
		String prompt = normalizeText(input);
		String fallback = ModelPolicy.normalize(defaultModel);
		// Explicit privacy, offline, or local-model requests prefer local.
		if (containsAny(prompt, "offline", "locally", "local model", "keep this local", "do not send this online", "don't send this online", "without internet", "private local")) {
			return supported(supportedModels, ModelPolicy.OLLAMA_LOCAL, fallback);
		}
		// Complex development and reasoning requests prefer OpenAI.
		if (containsAny(prompt, "deep reasoning", "complex reasoning", "step by step", "step-by-step", "architecture", "debug", "stack trace", "refactor", "code review", "implement", "algorithm",
				"analyze", "analyse", "comprehensive comparison", "design a system", "production-ready", "multi-step")) {
			return supported(supportedModels, ModelPolicy.OPENAI, fallback);
		}
		// Only genuinely short or explicitly conversational requests
		// are automatically routed to the local model.
		if (isSimpleRequest(prompt)) {
			return supported(supportedModels, ModelPolicy.OLLAMA_LOCAL, fallback);
		}
		// Unclassified requests retain the configured default.
		return fallback;
	}

	public static String selectSearchEngine(String query, String defaultEngine, List<String> availableEngines) {
		Objects.requireNonNull(query, "query must not be null");
		Objects.requireNonNull(defaultEngine, "defaultEngine must not be null");
		Objects.requireNonNull(availableEngines, "availableEngines must not be null");
		String normalized = normalizeText(query);
		String fallback = SearchPolicy.normalize(defaultEngine);
		// Current events and time-sensitive queries prefer Bing.
		if (containsAny(normalized, "news", "latest", "today", "current", "recent", "breaking", "this week", "release date", "current price", "2026")) {
			return supported(availableEngines, SearchPolicy.BING, fallback);
		}
		// Technical and programming queries prefer Google.
		if (containsAny(normalized, "java", "spring boot", "maven", "api documentation", "programming", "compiler", "javadoc", "github", "stackoverflow", "stack overflow", "error message", "exception")) {
			return supported(availableEngines, SearchPolicy.GOOGLE, fallback);
		}
		// Do not assume a local SearXNG instance is reachable.
		if (containsAny(normalized, "use searxng", "search privately with searxng")) {
			return supported(availableEngines, SearchPolicy.SEARXNG, fallback);
		}
		return fallback;
	}

	private static String supported(List<String> available, String preferred, String fallback) {
		for (String item : available) {
			if (item.equalsIgnoreCase(preferred)) {
				return item.toLowerCase(Locale.ROOT);
			}
		}
		return fallback;
	}

	private static boolean isSimpleRequest(String prompt) {
		if (prompt.isBlank()) {
			return false;
		}
		// Reduced from 48 to 24 characters. A longer, unclassified request
		// should not be assumed to be simple merely because it is short.
		if (prompt.length() <= 24 && !containsAny(prompt, "why", "compare", "explain in detail", "research", "latest", "current", "today", "date", "debug", "implement", "analyze", "analyse")) {
			return true;
		}
		// Preserve explicit conversational and simple-request patterns.
		return containsAny(prompt, "hello", "hi there", "good morning", "good evening", "thank you", "thanks", "summarize briefly", "translate this", "define ", "what does ");
	}

	private static String normalizeText(String value) {
		return value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
	}

	private static boolean containsAny(String value, String... phrases) {
        for (String phrase : phrases) {
            if (value.contains(phrase)) {
                return true;
            }
        }

        return false;
    }
}