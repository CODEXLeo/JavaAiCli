package com.java.ai.cli.tool;

import com.java.ai.cli.model.ToolResult;

import com.java.ai.cli.model.ToolCall;

public interface Tool {

	String name();
	String description();

	default String parametersJson() {
		return """
				{
				  "type": "object",
				  "properties": {},
				  "additionalProperties": false
				}
				""";
	}

	ToolResult execute(ToolCall toolCall);
}