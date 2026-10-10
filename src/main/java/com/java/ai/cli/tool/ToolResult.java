package com.java.ai.cli.tool;

import java.util.Objects;

public record ToolResult(String toolCallId, String toolName, boolean success, String content) {

	public ToolResult {
		Objects.requireNonNull(toolCallId, "toolCallId must not be null");
		Objects.requireNonNull(toolName, "toolName must not be null");
		Objects.requireNonNull(content, "content must not be null");
	}

	public static ToolResult success(String toolCallId, String toolName, String content) {

		return new ToolResult(toolCallId, toolName, true, content);
	}

	public static ToolResult failure(String toolCallId, String toolName, String content) {

		return new ToolResult(toolCallId, toolName, false, content);
	}
}