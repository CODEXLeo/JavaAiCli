package com.java.ai.cli.agent;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.exception.ConfigurationException;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelInfo;

public final class SystemPromptManager {

	private final String prompt;
	private final String identity;

	/**
	 * Creates a system prompt manager without runtime model identity.
	 *
	 * <p>
	 * This constructor is retained for backward compatibility and for tests that
	 * only need the configured static system prompt.
	 * </p>
	 */
	public SystemPromptManager(AgentConfig configuration) {

		Objects.requireNonNull(configuration, "configuration must not be null");
		this.prompt = loadPrompt(configuration.systemPromptResource());
		this.identity = "";
	}

	/**
	 * Creates a system prompt manager with runtime application and model identity.
	 *
	 * <p>
	 * The static prompt remains configuration-driven while the runtime identity is
	 * supplied by the actual ChatModel selected by ModelRouter.
	 * </p>
	 */
	public SystemPromptManager(AgentConfig configuration, String applicationName, ModelInfo modelInfo) {
		Objects.requireNonNull(configuration, "configuration must not be null");
		Objects.requireNonNull(applicationName, "applicationName must not be null");
		Objects.requireNonNull(modelInfo, "modelInfo must not be null");
		String normalizedApplicationName = applicationName.trim();
		if (normalizedApplicationName.isBlank()) {
			throw new IllegalArgumentException("applicationName must not be blank");
		}
		this.prompt = loadPrompt(configuration.systemPromptResource());
		this.identity = buildIdentity(normalizedApplicationName, modelInfo);
	}

	/**
	 * Returns the static configured system prompt.
	 *
	 * <p>
	 * This intentionally does not include runtime identity so callers that inspect
	 * the configured prompt continue to receive exactly the resource contents.
	 * </p>
	 */
	public String prompt() {

		return prompt;
	}

	/**
	 * Returns the complete system message sent to the model.
	 */
	public Message systemMessage() {
		if (identity.isEmpty()) {
			return Message.system(prompt);
		}
		return Message.system(prompt + System.lineSeparator() + System.lineSeparator() + identity);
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

				- When the user asks who you are, identify yourself using the runtime identity above.
				- When the user asks for your model name, give the model name shown above.
				- When the user asks who created or provides the model, give the model creator shown above.
				- Do not claim to be a different model.
				- Do not invent a model name, provider, creator, or endpoint.
				- If the user asks about capabilities, distinguish your general AI capabilities from capabilities provided by the Java AI CLI.
				- The runtime identity above is authoritative for this application session.
				""".formatted(applicationName, applicationName, provider, model, creator, endpoint).trim();
	}

	private String resolveCreator(String provider) {
		return switch (provider.toLowerCase()) {
		case "openai" -> "OpenAI";
		case "ollama-local", "ollama-cloud" -> "Ollama";
		default -> provider;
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