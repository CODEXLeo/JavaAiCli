package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.junit.jupiter.api.Test;

class AgentContextTest {

	@Test
	void defaultContextShouldAllowAllTools() {
		AgentContext context = AgentContext.allowAllTools();
		assertTrue(context.allowsAllTools());
		assertTrue(context.allowsTool("web_search"));
		assertTrue(context.allowsTool("web_fetch"));
		assertTrue(context.allowsTool("web_crawler"));
	}

	@Test
	void restrictedContextShouldAllowOnlyConfiguredTools() {

		AgentContext context = new AgentContext(Set.of("web_search", "web_fetch"));
		assertFalse(context.allowsAllTools());
		assertTrue(context.allowsTool("web_search"));
		assertTrue(context.allowsTool("web_fetch"));
		assertFalse(context.allowsTool("web_crawler"));
	}

	@Test
	void configuredToolNamesShouldBeTrimmed() {
		AgentContext context = new AgentContext(Set.of(" web_search ", " web_fetch"));
		assertTrue(context.allowsTool("web_search"));
		assertTrue(context.allowsTool("web_fetch"));
		assertEquals(Set.of("web_search", "web_fetch"), context.allowedTools());
	}

	@Test
	void blankToolNameShouldBeRejected() {
		assertThrows(IllegalArgumentException.class, () -> new AgentContext(Set.of(" ")));
	}

	@Test
	void nullToolNameShouldBeRejected() {

		assertThrows(NullPointerException.class, () -> new AgentContext(Set.of((String) null)));
	}
}