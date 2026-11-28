package com.java.ai.cli.tool;

import com.java.ai.cli.model.ToolResult;

import com.java.ai.cli.model.ToolDefinition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.tool.AgentContext;
import com.java.ai.cli.exception.ToolException;
import com.java.ai.cli.model.ToolCall;

class ToolRegistryTest {

	@Test
	void defaultRegistryShouldContainAllWebTools() {
		ToolRegistry registry = DefaultToolRegistry.create();
		assertEquals(3, registry.size());
		assertTrue(registry.contains("web_search"));
		assertTrue(registry.contains("web_fetch"));
		assertTrue(registry.contains("web_crawler"));
	}

	@Test
	void registryShouldExposeToolDefinitions() {
		ToolRegistry registry = DefaultToolRegistry.create();
		assertEquals(3, registry.definitions().size());
		assertEquals("web_search", registry.definitions().get(0).name());
		assertTrue(registry.definitions().get(0).parametersJson().contains("\"query\""));
	}

	@Test
	void restrictedContextShouldFilterToolDefinitions() {
		ToolRegistry registry = new ToolRegistry(List.of(new TestTool("allowed-tool"), new TestTool("blocked-tool")));
		AgentContext context = AgentContext.restrictedTo("allowed-tool");
		List<ToolDefinition> definitions = registry.definitions(context);
		assertEquals(1, definitions.size());
		assertEquals("allowed-tool", definitions.get(0).name());
	}

	@Test
	void restrictedContextShouldBlockExecution() {
		ToolRegistry registry = new ToolRegistry(List.of(new TestTool("allowed-tool"), new TestTool("blocked-tool")));
		AgentContext context = AgentContext.restrictedTo("allowed-tool");
		ToolException exception = assertThrows(ToolException.class, () -> registry.execute(new ToolCall("call-1", "blocked-tool", "{}"), context));
		assertEquals("Tool is not permitted by the current agent context: blocked-tool", exception.getMessage());
	}

	@Test
	void allowedToolShouldExecute() {
		ToolRegistry registry = new ToolRegistry(List.of(new TestTool("allowed-tool")));
		AgentContext context = AgentContext.restrictedTo("allowed-tool");
		ToolResult result = registry.execute(new ToolCall("call-2", "allowed-tool", "{}"), context);
		assertTrue(result.success());
		assertEquals("test", result.content());
	}

	@Test
	void unknownToolShouldFailClearly() {
		ToolRegistry registry = DefaultToolRegistry.create();
		ToolException exception = assertThrows(ToolException.class, () -> registry.get("unknown-tool"));
		assertEquals("Unknown tool: unknown-tool", exception.getMessage());
	}

	@Test
	void duplicateToolNamesShouldBeRejected() {

		ToolRegistry registry = new ToolRegistry();

		registry.register(new TestTool("test-tool"));

		ToolException exception = assertThrows(ToolException.class, () -> registry.register(new TestTool("test-tool")));

		assertEquals("Tool is already registered: test-tool", exception.getMessage());
	}

	private static final class TestTool implements Tool {

		private final String name;

		private TestTool(String name) {
			this.name = name;
		}

		@Override
		public String name() {
			return name;
		}

		@Override
		public String description() {
			return "Test tool.";
		}

		@Override
		public ToolResult execute(ToolCall toolCall) {

			return ToolResult.success(toolCall.id(), name(), "test");
		}
	}
}