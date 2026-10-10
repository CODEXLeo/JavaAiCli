package com.java.ai.cli.model;

import java.util.Objects;

import com.java.ai.cli.exception.ModelException;
import com.java.ai.cli.json.JsonParser;

public final class StreamingToolCallAccumulator {

	private final String initialId;

	private String id;
	private String name;

	private final StringBuilder arguments = new StringBuilder();

	public StreamingToolCallAccumulator(String id) {

		this.initialId = Objects.requireNonNull(id, "id must not be null");
		this.id = id;
	}

	public void setId(String id) {
		Objects.requireNonNull(id, "id must not be null");
		if (id.isBlank()) {
			throw new ModelException("Tool call id must not be blank.");
		}

		this.id = id;
	}

	public void setName(String name) {
		Objects.requireNonNull(name, "name must not be null");
		if (name.isBlank()) {
			throw new ModelException("Tool call name must not be blank.");
		}

		this.name = name;
	}

	/**
	 * Appends a textual fragment of streaming JSON arguments.
	 *
	 * <p>
	 * The fragment is validated together with all previously received fragments.
	 * Incomplete JSON is allowed because providers can split a JSON object across
	 * multiple streaming events.
	 * </p>
	 */
	public void appendArguments(String fragment) {
		Objects.requireNonNull(fragment, "fragment must not be null");
		if (fragment.isEmpty()) {
			return;
		}

		String candidate = arguments.toString() + fragment;
		validateStreamingJson(candidate);

		arguments.append(fragment);
	}

	/**
	 * Accepts a complete structured JSON argument object.
	 *
	 * <p>
	 * Ollama can provide tool arguments as an already parsed JSON object instead of
	 * a textual streaming fragment. This method intentionally delegates to
	 * replaceArguments so both forms use exactly the same validation rules.
	 * </p>
	 */
	public void setStructuredArguments(String completeArguments) {
		replaceArguments(completeArguments);
	}

	/**
	 * Replaces all previously accumulated arguments with a complete JSON object.
	 *
	 * <p>
	 * This is useful for providers that send a complete arguments payload after
	 * previously sending streaming fragments.
	 * </p>
	 */
	public void replaceArguments(String completeArguments) {

		Objects.requireNonNull(completeArguments, "completeArguments must not be null");

		validateCompleteJson(completeArguments);

		arguments.setLength(0);
		arguments.append(completeArguments);
	}

	public ToolCall toToolCall() {

		String resolvedId = id == null || id.isBlank() ? initialId : id;
		if (resolvedId.isBlank()) {
			throw new ModelException("Tool call id must not be blank.");
		}

		if (name == null || name.isBlank()) {
			throw new ModelException("Tool call name is missing.");
		}
		String argumentText = arguments.toString();
		validateCompleteJson(argumentText);
		return new ToolCall(resolvedId, name, argumentText);
	}

	private void validateCompleteJson(String value) {
		if (value == null || value.isBlank()) {
			throw new ModelException("Tool call arguments must be a JSON object.");
		}

		try {

			JsonParser.parseObject(value);

		} catch (RuntimeException exception) {
			throw new ModelException("Tool call arguments are not a valid JSON object.", exception);
		}
	}

	private void validateStreamingJson(String value) {
		if (value.isBlank()) {
			return;
		}

		JsonStructureState state = inspectStructure(value);

		if (state.invalid()) {

			throw new ModelException("Tool call arguments contain malformed JSON structure.");
		}

		/*
		 * Once the root JSON value has closed, the complete payload must actually be a
		 * valid JSON object.
		 *
		 * This prevents malformed payloads from being accepted merely because their
		 * braces happen to balance.
		 */
		if (state.rootClosed()) {

			validateCompleteJson(value);
		}
	}

	private JsonStructureState inspectStructure(String value) {
		int objectDepth = 0;
		int arrayDepth = 0;

		boolean inString = false;
		boolean escaped = false;

		boolean rootStarted = false;
		boolean rootClosed = false;

		char previousSignificant = 0;
		for (int index = 0; index < value.length(); index++) {
			char current = value.charAt(index);
			/*
			 * Everything inside a JSON string is treated as string content. Braces, commas,
			 * brackets, and colons inside strings therefore do not affect structural
			 * validation.
			 */
			if (inString) {

				if (escaped) {

					escaped = false;

					continue;
				}

				if (current == '\\') {

					escaped = true;

					continue;
				}

				if (current == '"') {

					inString = false;
				}

				continue;
			}

			if (Character.isWhitespace(current)) {
				continue;
			}

			if (current == '"') {

				inString = true;

				if (!rootStarted) {
					rootStarted = true;
				}

				previousSignificant = current;

				continue;
			}

			if (rootClosed) {

				return JsonStructureState.invalidState();
			}

			switch (current) {

			case '{' -> {

				if (!rootStarted) {
					rootStarted = true;
				}

				objectDepth++;

				previousSignificant = current;
			}

			case '}' -> {

				if (objectDepth <= 0) {

					return JsonStructureState.invalidState();
				}

				objectDepth--;
				if (objectDepth == 0 && arrayDepth == 0) {
					rootClosed = true;
				}

				previousSignificant = current;
			}

			case '[' -> {

				if (!rootStarted) {
					rootStarted = true;
				}

				arrayDepth++;

				previousSignificant = current;
			}

			case ']' -> {

				if (arrayDepth <= 0) {

					return JsonStructureState.invalidState();
				}

				arrayDepth--;
				if (objectDepth == 0 && arrayDepth == 0) {
					rootClosed = true;
				}

				previousSignificant = current;
			}

			case ':' -> {
				if (previousSignificant == 0 || previousSignificant == '{' || previousSignificant == '[' || previousSignificant == ':' || previousSignificant == ',') {
					return JsonStructureState.invalidState();
				}

				previousSignificant = current;
			}

			case ',' -> {
				if (previousSignificant == 0 || previousSignificant == '{' || previousSignificant == '[' || previousSignificant == ':' || previousSignificant == ',') {
					return JsonStructureState.invalidState();
				}

				previousSignificant = current;
			}

			default -> {

				if (!rootStarted) {
					rootStarted = true;
				}

				/*
				 * A primitive root is not valid tool arguments. Tool arguments must be
				 * represented by a JSON object.
				 */
				if (objectDepth == 0 && arrayDepth == 0) {
					return JsonStructureState.invalidState();
				}

				previousSignificant = current;
			}
			}
		}
		/*
		 * A string ending in an escape character can still be completed by the next
		 * streaming fragment, so this is intentionally not considered an error here.
		 */
		if (escaped) {
			// Incomplete streaming string; wait for next fragment.
		}
		/*
		 * Arrays are never valid as the root tool-arguments object.
		 */
		if (rootStarted && value.trim().startsWith("[") && objectDepth == 0 && arrayDepth == 0) {
			return JsonStructureState.invalidState();
		}
		return new JsonStructureState(false, rootClosed);
	}

	private record JsonStructureState(boolean invalid, boolean rootClosed) {

		static JsonStructureState invalidState() {
			return new JsonStructureState(true, false);
		}
	}
}