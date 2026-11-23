package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.model.Message;

/**
 * Correct answers that the old first-match VersionTopic enum rejected because
 * another product name appeared in the question.
 */
class ResearchAnswerGuardSubjectTest {

	private static final String FAILURE = "couldn't verify the requested latest/current version";

	@Test
	void springBootQuestionMentioningJavaIsCheckedAgainstSpringSources() {
		String page = page("https://spring.io/projects/spring-boot", "Spring Boot makes it easy.\n4.1.0\nCURRENT\nGA\nReference Doc.");
		String answer = "The official Spring Boot project page marks Spring Boot 4.1.0 as the CURRENT GA (latest stable) release.";
		String guarded = ResearchAnswerGuard.guard("spring boot latest version for java 21", answer, List.of(Message.tool(page)));
		assertFalse(guarded.contains(FAILURE), guarded);
	}

	@Test
	void libraryQuestionMentioningPythonIsNotTreatedAsPython() {
		String page = page("https://pandas.pydata.org/", "pandas 3.0.2 is the latest stable release of the pandas library.");
		String guarded = ResearchAnswerGuard.guard("pandas latest version python", "The latest stable pandas release is 3.0.2.", List.of(Message.tool(page)));
		assertFalse(guarded.contains(FAILURE), guarded);
	}

	@Test
	void windowsTerminalIsNotWindows() {
		String page = page("https://github.com/microsoft/terminal/releases", "Windows Terminal 1.23.1 is the latest stable release.");
		String guarded = ResearchAnswerGuard.guard("windows terminal latest version", "The latest stable Windows Terminal release is 1.23.1.", List.of(Message.tool(page)));
		assertFalse(guarded.contains(FAILURE), guarded);
	}

	@Test
	void newlyRegisteredProductRequiresItsOwnSource() {
		String blog = page("https://someblog.example/rust", "Rust 1.95.0 is the latest stable release.");
		assertTrue(ResearchAnswerGuard.guard("rust latest version", "Rust 1.95.0 is the latest stable release.", List.of(Message.tool(blog))).contains(FAILURE));
		String official = page("https://blog.rust-lang.org/releases/", "Rust 1.95.0 is the latest stable release.");
		assertFalse(ResearchAnswerGuard.guard("rust latest version", "Rust 1.95.0 is the latest stable release.", List.of(Message.tool(official))).contains(FAILURE));
	}

	@Test
	void singleReleaseLinePageCannotProveLatestForAnyProduct() {
		String page = page("https://nodejs.org/en/blog/release/v22.1.0", "Node.js 22.1.0 is the latest stable release of the 22.x line.");
		String guarded = ResearchAnswerGuard.guard("node.js latest version", "Node.js 22.1.0 is the latest stable release.", List.of(Message.tool(page)));
		assertTrue(guarded.contains(FAILURE), guarded);
	}

	private static String page(String url, String body) {
		return "URL: " + url + "\nHTTP status: 200\nContent-Type: text/html\nTitle: Release\n\n" + body + "\n";
	}
}
