package com.java.ai.cli.exception;

public class ConfigurationException extends RuntimeException {

	private static final long serialVersionUID = 4956964126570291613L;
	public ConfigurationException(String message) {
		super(message);
	}

	public ConfigurationException(String message, Throwable cause) {
		super(message, cause);
	}
}