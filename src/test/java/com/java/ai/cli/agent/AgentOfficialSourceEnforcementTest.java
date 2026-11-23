package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.model.Message;

/**
 * Regression tests that ensure supported-product version claims require an
 * official source.
 */
class AgentOfficialSourceEnforcementTest {

	@Test
	void rejectsVersionClaimSupportedOnlyByAnUnofficialPage() {
		String fetchedPage = """
				URL: https://example.org/java-release
				HTTP status: 200
				Content-Type: text/html
				Title: Java release information

				JDK 25 is the latest stable release and is generally available.
				""";
		String answer = "The latest stable Java version is JDK 25.";
		String guarded = ResearchAnswerGuard.guard("What is the latest stable Java version?", answer, List.of(Message.tool(fetchedPage)));
		assertTrue(guarded.contains("couldn't verify the requested latest/current version"));
		assertFalse(guarded.contains("JDK 25"));
	}

	@Test
	void acceptsVersionClaimSupportedByAnOfficialPage() {
		String fetchedPage = """
				URL: https://www.oracle.com/java/technologies/downloads/
				HTTP status: 200
				Content-Type: text/html
				Title: Java Downloads | Oracle

				JDK 25 is the latest stable release and is generally available.
				JDK 26 Early Access is available for testing.
				""";
		String answer = "The latest stable Java version is JDK 25.";
		String guarded = ResearchAnswerGuard.guard("What is the latest stable Java version?", answer, List.of(Message.tool(fetchedPage)));
		assertTrue(guarded.contains("JDK 25"));
		assertFalse(guarded.contains("couldn't verify the requested latest/current version"));
	}
}
