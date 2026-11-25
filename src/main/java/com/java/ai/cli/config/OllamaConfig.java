package com.java.ai.cli.config;

import java.util.Objects;

/**
 * Local Ollama settings. {@code contextLength} is sent as Ollama's {@code num_ctx}
 * option; 0 leaves Ollama's own default (often 2048 or 4096 tokens), which a
 * single fetched web page can overflow, silently dropping the start of the conversation.
 */
public record OllamaConfig(String localBaseUrl, String localModel, int contextLength) {
	public OllamaConfig {
		Objects.requireNonNull(localBaseUrl, "localBaseUrl must not be null");
		Objects.requireNonNull(localModel, "localModel must not be null");
		if (localBaseUrl.isBlank()) {
			throw new IllegalArgumentException("localBaseUrl must not be blank");
		}

		if (localModel.isBlank()) {
			throw new IllegalArgumentException("localModel must not be blank");
		}
		if (contextLength < 0) {
			throw new IllegalArgumentException("contextLength must not be negative");
		}
	}

	public OllamaConfig(String localBaseUrl, String localModel) {
		this(localBaseUrl, localModel, 0);
	}
}
