package com.java.ai.cli.exception;

public class SecretException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public SecretException(String message) {
		super(message);
	}

	public SecretException(String message, Throwable cause) {
		super(message, cause);
	}
}