package com.java.ai.cli.agent;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.exception.ConfigurationException;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelInfo;

public final class SystemPromptManager {

	private static final ZoneId APPLICATION_ZONE = ZoneId.of("Asia/Kolkata");
	private static final DateTimeFormatter DATE_TIME_FORMAT = DateTimeFormatter.ISO_OFFSET_DATE_TIME;
	private final String prompt;
	private final String identity;
	private final Clock clock;

	public SystemPromptManager(AgentConfig configuration) {
		this(configuration, Clock.system(APPLICATION_ZONE));
	}

	public SystemPromptManager(AgentConfig configuration, Clock clock) {
		Objects.requireNonNull(configuration, "configuration must not be null");
		this.clock = Objects.requireNonNull(clock, "clock must not be null");
		this.prompt = loadPrompt(configuration.systemPromptResource());
		this.identity = "";
	}

	public SystemPromptManager(AgentConfig configuration, String applicationName, ModelInfo modelInfo) {
		this(configuration, applicationName, modelInfo, Clock.system(APPLICATION_ZONE));
	}

	public SystemPromptManager(AgentConfig configuration, String applicationName, ModelInfo modelInfo, Clock clock) {
		Objects.requireNonNull(configuration, "configuration must not be null");
		Objects.requireNonNull(applicationName, "applicationName must not be null");
		Objects.requireNonNull(modelInfo, "modelInfo must not be null");
		this.clock = Objects.requireNonNull(clock, "clock must not be null");
		String normalizedApplicationName = applicationName.trim();
		if (normalizedApplicationName.isBlank()) {
			throw new IllegalArgumentException("applicationName must not be blank");
		}
		this.prompt = loadPrompt(configuration.systemPromptResource());
		this.identity = buildIdentity(normalizedApplicationName, modelInfo);
	}

	public String prompt() {
		return prompt;
	}

	/**
	 * Returns the trusted runtime identity configured for this session, or an empty
	 * string when the manager was created without application/model metadata.
	 */
	public String runtimeIdentity() {
		return identity;
	}

	/**
	 * The system message is rebuilt on every call so the date/time does not become
	 * stale in a long-running CLI session.
	 */
	public Message systemMessage() {
		StringBuilder content = new StringBuilder(prompt);
		content.append(System.lineSeparator()).append(System.lineSeparator()).append(buildCurrentDateTime());
		if (!identity.isEmpty()) {
			content.append(System.lineSeparator()).append(System.lineSeparator()).append(identity);
		}
		return Message.system(content.toString());
	}

	private String buildCurrentDateTime() {
		ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(APPLICATION_ZONE);
		return """
				CURRENT DATE AND TIME

				- Current date and time: %s
				- Time zone: %s
				- Use this date when interpreting "today", "yesterday",
				  "tomorrow", "this year", and similar relative expressions.
				- Do not replace this date with a date remembered from training.
				- For current or time-sensitive facts, use web tools to verify
				  the answer whenever appropriate.
				""".formatted(DATE_TIME_FORMAT.format(now), APPLICATION_ZONE.getId()).trim();
	}

	private String buildIdentity(String applicationName, ModelInfo modelInfo) {
		String provider = modelInfo.provider().trim();
		String model = modelInfo.model().trim();
		String endpoint = modelInfo.endpoint().trim();
		if (provider.isBlank()) {
			throw new IllegalArgumentException("modelInfo.provider must not be blank");
		}
		if (model.isBlank()) {
			throw new IllegalArgumentException("modelInfo.model must not be blank");
		}
		if (endpoint.isBlank()) {
			throw new IllegalArgumentException("modelInfo.endpoint must not be blank");
		}
		String creator = resolveCreator(provider);
		return """
				RUNTIME IDENTITY

				            You are operating as part of the %s application.

				            Your runtime identity is:
				            - Application: %s
				            - Provider: %s
				            - Model: %s
				            - Model creator: %s
				            - Endpoint: %s

				            IDENTITY RULES

				            - When the user asks who you are, identify yourself using
				              the runtime identity above.
				            - When the user asks for your model name, give the model name.
				            - When asked who created the model, give the model creator.
				            - Do not claim to be a different model.
				            - Do not invent a model name, provider, creator, or endpoint.
				            - Distinguish the AI model from the Java AI CLI application.
				            - The runtime identity above is authoritative for this session.
				            """.formatted(applicationName, applicationName, provider, model, creator, endpoint).trim();
	}

	private String resolveCreator(String provider) {
		return switch (provider.toLowerCase()) {
		case "openai" -> "OpenAI";
		case "ollama-local", "ollama-cloud" -> "Not specified by provider metadata; Ollama is the runtime/provider, not necessarily the model creator";
		default -> "Not specified by provider metadata";
		};
	}

	private String loadPrompt(String resource) {
		try (InputStream inputStream = SystemPromptManager.class.getClassLoader().getResourceAsStream(resource)) {
			if (inputStream == null) {
				throw new ConfigurationException("System prompt resource not found: " + resource);
			}
			String content = readContent(inputStream);
			if (content.isBlank()) {
				throw new ConfigurationException("System prompt resource is empty: " + resource);
			}
			return content.trim();
		} catch (IOException exception) {
			throw new ConfigurationException("Failed to load system prompt resource: " + resource, exception);
		}
	}

	private String readContent(InputStream inputStream) throws IOException {
		StringBuilder content = new StringBuilder();
		try (Reader reader = new InputStreamReader(inputStream, StandardCharsets.UTF_8)) {
			char[] buffer = new char[4096];
			int charactersRead;
			while ((charactersRead = reader.read(buffer)) != -1) {
				content.append(buffer, 0, charactersRead);
			}
		}
		return content.toString();
	}
}