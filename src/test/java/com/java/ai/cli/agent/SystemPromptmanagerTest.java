package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.exception.ConfigurationException;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.MessageRole;
import com.java.ai.cli.model.ModelInfo;

class SystemPromptmanagerTest {

	private static final AgentConfig CONFIGURATION = new AgentConfig("prompts/system-prompt.txt");
	private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-10-11T12:00:00Z"), ZoneId.of("Asia/Kolkata"));

	@Test
	void configuredSystemPromptShouldBeLoaded() {
		SystemPromptManager manager = new SystemPromptManager(CONFIGURATION, FIXED_CLOCK);
		assertFalse(manager.prompt().isBlank());
		assertTrue(manager.prompt().contains("Java AI CLI"));
	}

	@Test
	void systemMessageShouldContainPromptAndCurrentDateTime() {
		SystemPromptManager manager = new SystemPromptManager(CONFIGURATION, FIXED_CLOCK);
		Message message = manager.systemMessage();
		assertEquals(MessageRole.SYSTEM, message.role());
		assertTrue(message.content().contains(manager.prompt()));
		assertTrue(message.content().contains("CURRENT DATE AND TIME"));
		assertTrue(message.content().contains("2026-10-11T17:30:00+05:30"));
		assertTrue(message.content().contains("Asia/Kolkata"));
	}

	@Test
	void runtimeIdentityShouldBeIncludedInSystemMessage() {
		ModelInfo modelInfo = new ModelInfo("openai", "gpt-6-luna", "https://api.openai.com/v1");
		SystemPromptManager manager = new SystemPromptManager(CONFIGURATION, "Java AI CLI", modelInfo, FIXED_CLOCK);
		Message message = manager.systemMessage();
		assertEquals(MessageRole.SYSTEM, message.role());
		assertTrue(message.content().contains("RUNTIME IDENTITY"));
		assertTrue(message.content().contains("Application: Java AI CLI"));
		assertTrue(message.content().contains("Provider: openai"));
		assertTrue(message.content().contains("Model: gpt-6-luna"));
		assertTrue(message.content().contains("Model creator: OpenAI"));
		assertTrue(message.content().contains("Endpoint: https://api.openai.com/v1"));
	}

	@Test
	void runtimeIdentityShouldFollowActualProvider() {
		ModelInfo modelInfo = new ModelInfo("ollama-local", "qwen2.5:3b", "http://localhost:11434");
		SystemPromptManager manager = new SystemPromptManager(CONFIGURATION, "Java AI CLI", modelInfo, FIXED_CLOCK);
		String systemPrompt = manager.systemMessage().content();
		assertTrue(systemPrompt.contains("Model: qwen2.5:3b"));
		assertTrue(systemPrompt.contains("Model creator: Not specified by provider metadata; Ollama is the runtime/provider, not necessarily the model creator"));
		assertFalse(systemPrompt.contains("Model creator: OpenAI"));
	}

	@Test
	void currentDateTimeShouldBeRecomputedForEachSystemMessage() {
		Clock fixedClock = Clock.fixed(Instant.parse("2026-10-11T12:00:00Z"), ZoneId.of("Asia/Kolkata"));
		SystemPromptManager manager = new SystemPromptManager(CONFIGURATION, fixedClock);
		String first = manager.systemMessage().content();
		String second = manager.systemMessage().content();
		assertTrue(first.contains("2026-10-11T17:30:00+05:30"));
		assertTrue(second.contains("2026-10-11T17:30:00+05:30"));
	}

	@Test
	void missingPromptResourceShouldFailClearly() {
		ConfigurationException exception = assertThrows(ConfigurationException.class, () -> new SystemPromptManager(new AgentConfig("prompts/missing.txt")));
		assertEquals("System prompt resource not found: prompts/missing.txt", exception.getMessage());
	}

	@Test
	void blankApplicationNameShouldBeRejected() {
		ModelInfo modelInfo = new ModelInfo("openai", "gpt-6-luna", "https://api.openai.com/v1");
		IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> new SystemPromptManager(CONFIGURATION, "   ", modelInfo, FIXED_CLOCK));
		assertEquals("applicationName must not be blank", exception.getMessage());
	}
}