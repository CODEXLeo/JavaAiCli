package com.java.ai.cli.provider.ollama;

import java.util.List;
import java.util.Objects;

import com.java.ai.cli.config.OllamaConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.model.ToolDefinition;

public final class OllamaLocalModel implements ChatModel {

	private final OllamaConfig configuration;
	private final OllamaModelSupport support;

	public OllamaLocalModel(OllamaConfig configuration) {

		this.configuration = Objects.requireNonNull(configuration, "configuration must not be null");

		this.support = new OllamaModelSupport(configuration.localBaseUrl(), configuration.localModel(), null, configuration.contextLength());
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

		return new ModelInfo("ollama-local", configuration.localModel(), configuration.localBaseUrl());
	}
}