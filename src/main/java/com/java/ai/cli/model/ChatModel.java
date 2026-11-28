package com.java.ai.cli.model;

import java.util.List;
import java.util.Objects;

import com.java.ai.cli.model.ToolDefinition;

public interface ChatModel {

	ModelResponse chat(List<Message> messages);

	default ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {

		return chat(messages);
	}

	/**
	 * Streams a model response while still returning the complete structured
	 * response when the stream finishes.
	 *
	 * Implementations should emit text and tool-call events incrementally.
	 *
	 * The default implementation preserves compatibility for models that only
	 * implement the complete-response API.
	 */
	default ModelResponse stream(List<Message> messages, ModelStreamHandler handler) {
		return stream(messages, List.of(), handler);
	}

	default ModelResponse stream(List<Message> messages, List<ToolDefinition> tools, ModelStreamHandler handler) {
		Objects.requireNonNull(messages, "messages must not be null");
		Objects.requireNonNull(tools, "tools must not be null");
		Objects.requireNonNull(handler, "handler must not be null");
		try {
			ModelResponse response = chat(messages, tools);
			if (!response.content().isEmpty()) {
				handler.onText(response.content());
			}
			for (ToolCall toolCall : response.toolCalls()) {
				handler.onToolCall(toolCall);
			}
			handler.onComplete(response);
			return response;
		} catch (RuntimeException exception) {
			handler.onError(exception);
			throw exception;
		}
	}

	ModelInfo info();
}