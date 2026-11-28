package com.java.ai.cli.tool;

import com.java.ai.cli.model.ToolResult;

import com.java.ai.cli.model.ToolDefinition;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.java.ai.cli.tool.AgentContext;
import com.java.ai.cli.exception.ToolException;
import com.java.ai.cli.model.ToolCall;

public final class ToolRegistry {

	private final Map<String, Tool> tools = new LinkedHashMap<>();

	public ToolRegistry() {
	}

	public ToolRegistry(Collection<? extends Tool> initialTools) {
		Objects.requireNonNull(initialTools, "initialTools must not be null");
		for (Tool tool : initialTools) {
			register(tool);
		}
	}

	public void register(Tool tool) {
		Objects.requireNonNull(tool, "tool must not be null");
		String name = normalizeName(tool.name());

		if (tools.containsKey(name)) {
			throw new ToolException("Tool is already registered: " + name);
		}

		tools.put(name, tool);
	}

	public boolean contains(String toolName) {
		Objects.requireNonNull(toolName, "toolName must not be null");
		return tools.containsKey(normalizeName(toolName));
	}

	public Tool get(String toolName) {
		Objects.requireNonNull(toolName, "toolName must not be null");
		String normalizedName = normalizeName(toolName);
		Tool tool = tools.get(normalizedName);

		if (tool == null) {
			throw new ToolException("Unknown tool: " + normalizedName);
		}

		return tool;
	}

	/**
	 * Executes a tool with unrestricted permissions.
	 *
	 * Kept for backward compatibility with existing callers.
	 */
	public ToolResult execute(ToolCall toolCall) {
		return execute(toolCall, AgentContext.allowAllTools());
	}

	/**
	 * Executes a tool only when the current AgentContext permits that tool.
	 */
	public ToolResult execute(ToolCall toolCall, AgentContext context) {
		Objects.requireNonNull(toolCall, "toolCall must not be null");
		Objects.requireNonNull(context, "context must not be null");
		String normalizedName = normalizeName(toolCall.name());
		Tool tool = get(normalizedName);
		if (!context.allowsTool(normalizedName)) {
			throw new ToolException("Tool is not permitted by the " + "current agent context: " + normalizedName);
		}
		try {

			return tool.execute(toolCall);

		} catch (ToolException exception) {

			throw exception;

		} catch (RuntimeException exception) {

			throw new ToolException("Tool execution failed: " + tool.name(), exception);
		}
	}

	public List<Tool> tools() {

		return Collections.unmodifiableList(new ArrayList<>(tools.values()));
	}

	/**
	 * Returns every registered tool definition.
	 */
	public List<ToolDefinition> definitions() {

		return definitions(AgentContext.allowAllTools());
	}

	/**
	 * Returns only the definitions permitted by the supplied AgentContext.
	 *
	 * This prevents disabled tools from being advertised to the model in the first
	 * place.
	 */
	public List<ToolDefinition> definitions(AgentContext context) {
		Objects.requireNonNull(context, "context must not be null");
		return tools.values().stream().filter(tool -> context.allowsTool(tool.name())).map(tool -> new ToolDefinition(tool.name(), tool.description(), tool.parametersJson())).toList();
	}

	public List<Tool> tools(AgentContext context) {
		Objects.requireNonNull(context, "context must not be null");
		return tools.values().stream().filter(tool -> context.allowsTool(tool.name())).toList();
	}

	public int size() {
		return tools.size();
	}

	private String normalizeName(String name) {

		if (name == null) {

			throw new ToolException("Tool name must not be null.");
		}

		String normalizedName = name.trim();

		if (normalizedName.isEmpty()) {

			throw new ToolException("Tool name must not be blank.");
		}

		return normalizedName;
	}
}