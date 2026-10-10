package com.java.ai.cli.agent;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

import com.java.ai.cli.config.AgentConfig;

public final class AgentContext {

	private final Set<String> allowedTools;

	/**
	 * Creates a context that allows every registered tool.
	 *
	 * This is primarily useful for backward compatibility and tests.
	 */
	public AgentContext() {
		this(Set.of());
	}

	public AgentContext(Set<String> allowedTools) {
		Objects.requireNonNull(allowedTools, "allowedTools must not be null");
		LinkedHashSet<String> normalizedTools = new LinkedHashSet<>();
		for (String tool : allowedTools) {
			Objects.requireNonNull(tool, "allowedTools must not contain null");
			String normalizedTool = tool.trim();
			if (normalizedTool.isBlank()) {
				throw new IllegalArgumentException("allowedTools must not contain blank tool names");
			}
			normalizedTools.add(normalizedTool);
		}
		this.allowedTools = Set.copyOf(normalizedTools);
	}

	public static AgentContext from(AgentConfig configuration) {
		Objects.requireNonNull(configuration, "configuration must not be null");
		return new AgentContext(configuration.enabledTools());
	}

	public static AgentContext allowAllTools() {
		return new AgentContext();
	}

	public static AgentContext restrictedTo(String... toolNames) {
		Objects.requireNonNull(toolNames, "toolNames must not be null");
		return new AgentContext(Set.of(toolNames));
	}

	/**
	 * An empty set means that no explicit allow-list is configured, therefore every
	 * registered tool is allowed.
	 */
	public boolean allowsAllTools() {
		return allowedTools.isEmpty();
	}

	public boolean allowsTool(String toolName) {
		Objects.requireNonNull(toolName, "toolName must not be null");
		String normalizedTool = toolName.trim();
		if (normalizedTool.isBlank()) {
			return false;
		}
		return allowsAllTools() || allowedTools.contains(normalizedTool);
	}

	public Set<String> allowedTools() {
		return allowedTools;
	}
}