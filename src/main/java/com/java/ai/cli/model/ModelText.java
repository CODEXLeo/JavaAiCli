package com.java.ai.cli.model;

import java.util.regex.Pattern;

/**
 * Cleans text a model produced before the application reads or prints it.
 *
 * <p>
 * Some OpenAI models emit the citation markers of their own hosted web tool even
 * when they used this application's tools instead: {@code cite turn0search0}
 * wrapped in private-use characters (U+E200 opens, U+E202 separates, U+E201
 * closes). A terminal shows them as "citeturn?". This application generates its
 * own source list from the pages actually fetched, so the markers are removed.
 * (D-63)
 */
public final class ModelText {

	/** A citation marker: "cite" followed by one or more turnNsearchN-style references. */
	private static final Pattern CITATION_MARKER = Pattern
			.compile("[\\uE000-\\uF8FF]*\\bcite(?:[\\uE000-\\uF8FF]+|\\s*)(?:turn\\d*[a-z]*\\d*[\\uE000-\\uF8FF]*)+");
	private static final Pattern PRIVATE_USE = Pattern.compile("[\\uE000-\\uF8FF]+");
	private static final Pattern TRAILING_SPACE = Pattern.compile("[ \\t]+(?=\\R|$)");

	private ModelText() {
	}

	/** Removes citation markers and any other private-use characters. */
	public static String clean(String text) {
		if (text == null || text.isEmpty()) {
			return text;
		}
		String withoutMarkers = CITATION_MARKER.matcher(text).replaceAll("");
		if (withoutMarkers.equals(text) && !PRIVATE_USE.matcher(text).find()) {
			return text;
		}
		String cleaned = PRIVATE_USE.matcher(withoutMarkers).replaceAll("");
		return TRAILING_SPACE.matcher(cleaned).replaceAll("");
	}

	/**
	 * For one streamed chunk: removes private-use characters only, because a marker
	 * can be split across chunks; the complete response is cleaned with
	 * {@link #clean(String)}.
	 */
	public static String cleanChunk(String chunk) {
		if (chunk == null || chunk.isEmpty()) {
			return chunk;
		}
		return PRIVATE_USE.matcher(chunk).replaceAll("");
	}

	/** The response with its text cleaned; tool calls unchanged. */
	public static ModelResponse clean(ModelResponse response) {
		if (response == null) {
			return null;
		}
		String cleaned = clean(response.content());
		return cleaned.equals(response.content()) ? response : new ModelResponse(cleaned, response.toolCalls());
	}

	/*
	 * A reply that is nothing but a tool call written as text: {"name": "web_search", "arguments": {...}}, possibly in a
	 * code fence. qwen2.5-coder:3b wrote one when it was asked for its answer with no tools offered, and the text was
	 * returned as the answer (2026-11-29, Apollo 11, penicillin, the 2011 Cricket World Cup final). (D-79)
	 */
	private static final Pattern TOOL_CALL_TEXT = Pattern
			.compile("(?s)^\\s*(?:```(?:json)?\\s*)?\\{\\s*\"name\"\\s*:\\s*\"[\\w.-]+\"\\s*,\\s*\"(?:arguments|parameters)\"\\s*:.*");

	/** True when the text starts with a tool call written as JSON, which is never an answer. */
	public static boolean isToolCallText(String text) {
		return text != null && TOOL_CALL_TEXT.matcher(text).matches();
	}
}
