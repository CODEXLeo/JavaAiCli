package com.java.ai.cli.model;

import java.util.Objects;

@FunctionalInterface
public interface ModelStreamHandler {

	void onText(String text);

	default void onToolCall(ToolCall toolCall) {
		Objects.requireNonNull(toolCall, "toolCall must not be null");
	}

	default void onComplete(ModelResponse response) {
		Objects.requireNonNull(response, "response must not be null");
	}

	default void onError(RuntimeException exception) {
		Objects.requireNonNull(exception, "exception must not be null");
	}

	static ModelStreamHandler noop() {
		return new ModelStreamHandler() {

			@Override
			public void onText(String text) {
			}
		};
	}
}