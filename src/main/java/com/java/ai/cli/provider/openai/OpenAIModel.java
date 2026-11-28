package com.java.ai.cli.provider.openai;

import java.util.List;
import java.util.Objects;

import com.java.ai.cli.config.OpenAIConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.security.SecretManager;
import com.java.ai.cli.model.ToolDefinition;

public final class OpenAIModel implements ChatModel {

	public static final String SECRET_NAME = "openai.api-key";
	private final OpenAIConfig configuration;
	private final SecretManager secretManager;

	public OpenAIModel(OpenAIConfig configuration, SecretManager secretManager) {
		this.configuration = Objects.requireNonNull(configuration, "configuration must not be null");
		this.secretManager = Objects.requireNonNull(secretManager, "secretManager must not be null");
	}

	@Override
	public ModelResponse chat(List<Message> messages) {
		return chat(messages, List.of());
	}

	@Override
	public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
		return support().chat(messages, tools);
	}

	@Override
	public ModelResponse stream(List<Message> messages, List<ToolDefinition> tools, ModelStreamHandler handler) {
		return support().stream(messages, tools, handler);
	}

	@Override
	public ModelInfo info() {
		return new ModelInfo("openai", configuration.model(), configuration.baseUrl());
	}

	private OpenAIModelSupport support() {
		String apiKey = secretManager.require(SECRET_NAME);
		return new OpenAIModelSupport(configuration.baseUrl(), configuration.model(), apiKey);
	}
}