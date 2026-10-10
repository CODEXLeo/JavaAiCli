package com.java.ai.cli.model;

import java.util.Objects;

public record ModelInfo(String provider, String model, String endpoint) {

	public ModelInfo {
		Objects.requireNonNull(provider, "provider must not be null");
		Objects.requireNonNull(model, "model must not be null");
		Objects.requireNonNull(endpoint, "endpoint must not be null");
	}
}