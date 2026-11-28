package com.java.ai.cli.model;

import java.util.List;
import java.util.Objects;

import com.java.ai.cli.model.ToolResult;

public record Message(MessageRole role, String content, List<ToolCall> toolCalls, String toolCallId) {

    public Message {
		Objects.requireNonNull(role, "role must not be null");
		Objects.requireNonNull(content, "content must not be null");
		Objects.requireNonNull(toolCalls, "toolCalls must not be null");
		toolCalls = List.copyOf(toolCalls);
	}

	public Message(MessageRole role, String content) {
		this(role, content, List.of(), null);
	}

	public static Message system(String content) {
		return new Message(MessageRole.SYSTEM, content);
	}

	public static Message user(String content) {
		return new Message(MessageRole.USER, content);
	}

	public static Message assistant(String content) {
		return new Message(MessageRole.ASSISTANT, content);
    }

	public static Message assistant(String content, List<ToolCall> toolCalls) {
		return new Message(MessageRole.ASSISTANT, content, toolCalls, null);
    }

	public static Message tool(String content) {
		return new Message(MessageRole.TOOL, content);
    }

	public static Message tool(ToolResult result) {
		Objects.requireNonNull(result, "result must not be null");
		return tool(result, result.content());
    }

	public static Message tool(ToolResult result, String content) {
		Objects.requireNonNull(result, "result must not be null");
		Objects.requireNonNull(content, "content must not be null");
		return new Message(MessageRole.TOOL, content, List.of(), result.toolCallId());
    }
}