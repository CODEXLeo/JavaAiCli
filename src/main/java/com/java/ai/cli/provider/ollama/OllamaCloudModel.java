package com.java.ai.cli.provider.ollama;

import java.util.List;
import java.util.Objects;

import com.java.ai.cli.config.OllamaCloudConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.security.SecretManager;
import com.java.ai.cli.model.ToolDefinition;

public final class OllamaCloudModel implements ChatModel {

	public static final String SECRET_NAME = "ollama-cloud.api-key";
	private final OllamaCloudConfig configuration;
	private final OllamaModelSupport support;

	public OllamaCloudModel(OllamaCloudConfig configuration, SecretManager secretManager) {
		this.configuration = Objects.requireNonNull(configuration, "configuration must not be null");
		Objects.requireNonNull(secretManager, "secretManager must not be null");
		String apiKey = secretManager.require(SECRET_NAME);
		this.support = new OllamaModelSupport(configuration.baseUrl(), configuration.model(), apiKey);
	}

	@Override
	public ModelResponse chat(List<Message> messages) {
		return chat(messages, List.of());
	}

	@Override
	public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
		return support.chat(messages, tools);
	}

	@Override
	public ModelResponse stream(List<Message> messages, List<ToolDefinition> tools, ModelStreamHandler handler) {
		return support.stream(messages, tools, handler);
	}

	@Override
	public ModelInfo info() {

		return new ModelInfo("ollama-cloud", configuration.model(), configuration.baseUrl());
	}
}