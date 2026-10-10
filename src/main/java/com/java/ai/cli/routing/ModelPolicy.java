package com.java.ai.cli.routing;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

import com.java.ai.cli.config.ModelConfig;

public final class ModelPolicy {

	public static final String OLLAMA_LOCAL = "ollama-local";
	public static final String OLLAMA_CLOUD = "ollama-cloud";
	public static final String OPENAI = "openai";

	private static final List<String> SUPPORTED_MODELS = List.of(OLLAMA_LOCAL, OLLAMA_CLOUD, OPENAI);
	private final String defaultModel;

	public ModelPolicy(ModelConfig modelConfig) {
		Objects.requireNonNull(modelConfig, "modelConfig must not be null");
		this.defaultModel = normalize(modelConfig.defaultModel());
	}

	public String defaultModel() {
		return defaultModel;
	}

	public boolean supports(String modelId) {
		Objects.requireNonNull(modelId, "modelId must not be null");
		return SUPPORTED_MODELS.contains(normalize(modelId));
	}

	public List<String> supportedModels() {
		return SUPPORTED_MODELS;
	}

	public static String normalize(String modelId) {
		Objects.requireNonNull(modelId, "modelId must not be null");
		String normalized = modelId.trim().toLowerCase(Locale.ROOT);
		if (normalized.isBlank()) {
			throw new IllegalArgumentException("Model identifier must not be blank.");
		}
		return normalized;
	}
}