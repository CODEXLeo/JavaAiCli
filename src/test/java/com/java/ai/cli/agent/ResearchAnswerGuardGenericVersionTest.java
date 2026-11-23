package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.model.Message;

/**
 * Integration-level tests for current-version evidence on products outside the
 * built-in allow-list.
 */
class ResearchAnswerGuardGenericVersionTest {

	@Test
	void acceptsAnUnknownProductOnlyWhenFetchedTextExplicitlyIdentifiesItsCurrentRelease() {
		String fetchedPage = """
				URL: https://example.org/postgresql-releases
				HTTP status: 200
				Content-Type: text/html
				Title: PostgreSQL release information

				PostgreSQL 18.1 is the latest stable release.
				""";
		String answer = "The latest stable PostgreSQL version is 18.1.";
		String guarded = ResearchAnswerGuard.guard("What is the latest PostgreSQL version?", answer, List.of(Message.tool(fetchedPage)));

		assertTrue(guarded.contains("18.1"));
		assertFalse(guarded.contains("couldn't verify the requested latest/current version"));
	}

	@Test
	void rejectsAnUnknownProductVersionWhenTheFetchedPageDoesNotSayItIsCurrent() {
		String fetchedPage = """
				URL: https://example.org/postgresql-releases
				HTTP status: 200
				Content-Type: text/html
				Title: PostgreSQL release information

				PostgreSQL version 18.1 was published recently. Version 17.7 is also available.
				""";
		String answer = "The latest stable PostgreSQL version is 18.1.";
		String guarded = ResearchAnswerGuard.guard("What is the latest PostgreSQL version?", answer, List.of(Message.tool(fetchedPage)));
		assertTrue(guarded.contains("couldn't verify the requested latest/current version"));
		assertFalse(guarded.contains("latest stable PostgreSQL version is 18.1"));
	}
}
