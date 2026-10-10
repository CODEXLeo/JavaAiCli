package com.java.ai.cli.config;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

public record AgentConfig(String systemPromptResource, Set<String> enabledTools) {

	/**
	 * Backward-compatible constructor.
	 *
	 * An empty enabled-tools set means all registered tools are allowed.
	 */
	public AgentConfig(String systemPromptResource) {
		this(systemPromptResource, Set.of());
	}

	public AgentConfig {
		Objects.requireNonNull(systemPromptResource, "systemPromptResource must not be null");
		Objects.requireNonNull(enabledTools, "enabledTools must not be null");
		systemPromptResource = systemPromptResource.trim();

		if (systemPromptResource.isBlank()) {
			throw new IllegalArgumentException("systemPromptResource must not be blank");
		}
		LinkedHashSet<String> normalizedTools = new LinkedHashSet<>();
		for (String tool : enabledTools) {
			Objects.requireNonNull(tool, "enabledTools must not contain null");
			String normalizedTool = tool.trim();
			if (normalizedTool.isBlank()) {
				throw new IllegalArgumentException("enabledTools must not contain blank tool names");
			}
			normalizedTools.add(normalizedTool);
		}
		enabledTools = Set.copyOf(normalizedTools);
	}
}