package com.java.ai.cli.model;

import java.util.Objects;

public record ToolDefinition(String name, String description, String parametersJson) {

	public ToolDefinition {
		Objects.requireNonNull(name, "name must not be null");
		Objects.requireNonNull(description, "description must not be null");
		Objects.requireNonNull(parametersJson, "parametersJson must not be null");

		if (name.isBlank()) {
			throw new IllegalArgumentException("name must not be blank");
		}

		if (description.isBlank()) {
			throw new IllegalArgumentException("description must not be blank");
		}

		if (parametersJson.isBlank()) {
			throw new IllegalArgumentException("parametersJson must not be blank");
		}
	}

	public ToolDefinition(String name, String description) {
		this(name, description, """
				{
				  "type": "object",
				  "properties": {},
				  "additionalProperties": false
				}
				""");
	}
}