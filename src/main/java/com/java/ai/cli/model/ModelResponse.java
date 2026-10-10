package com.java.ai.cli.model;

import java.util.List;
import java.util.Objects;

public record ModelResponse(String content, List<ToolCall> toolCalls) {

    public ModelResponse {
		Objects.requireNonNull(content, "content must not be null");
		Objects.requireNonNull(toolCalls, "toolCalls must not be null");
		toolCalls = List.copyOf(toolCalls);
	}

	public ModelResponse(String content) {
		this(content, List.of());
	}

	public boolean hasToolCalls() {
		return !toolCalls.isEmpty();
    }
}