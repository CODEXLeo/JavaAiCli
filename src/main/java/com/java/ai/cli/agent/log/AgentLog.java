package com.java.ai.cli.agent.log;

import java.util.Objects;

/** The research debug log, on when the system property java-ai-cli.agent.debug is true. */
public final class AgentLog {

	private AgentLog() {
	}

	/** Keeps the logger name the research log has always had, so logging settings still apply. */
	public static final System.Logger LOGGER = System.getLogger("com.java.ai.cli.agent.AgentLoop");

	public static void debug(String message) {
		if (Boolean.getBoolean("java-ai-cli.agent.debug")) {
			LOGGER.log(System.Logger.Level.INFO, "[agent] " + message);
		}
	}

	public static String abbreviateForLog(String text) {
		String flat = Objects.requireNonNullElse(text, "").replaceAll("\\s+", " ").trim();
		return flat.length() > 400 ? flat.substring(0, 400) + "..." : flat;
	}
}
