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
		// PostgreSQL has no registry profile; its own domain counts as official.
		String fetchedPage = """
				URL: https://www.postgresql.org/support/versioning/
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
	void rejectsASingleThirdPartyPageForAnUnknownProduct() {
		String fetchedPage = page("https://example.org/postgresql-releases", "PostgreSQL 18.1 is the latest stable release.");
		String guarded = ResearchAnswerGuard.guard("What is the latest PostgreSQL version?", "The latest stable PostgreSQL version is 18.1.", List.of(Message.tool(fetchedPage)));
		assertTrue(guarded.contains("couldn't verify the requested latest/current version"), guarded);
	}

	@Test
	void acceptsTwoIndependentThirdPartyPagesThatAgree() {
		List<Message> history = List.of(Message.tool(page("https://example.org/postgresql-releases", "PostgreSQL 18.1 is the latest stable release.")),
				Message.tool(page("https://news.example.net/db/postgres", "PostgreSQL 18.1 is the latest stable release of the database.")));
		String guarded = ResearchAnswerGuard.guard("What is the latest PostgreSQL version?", "The latest stable PostgreSQL version is 18.1.", history);
		assertFalse(guarded.contains("couldn't verify the requested latest/current version"), guarded);
	}

	@Test
	void twoPagesOnTheSameSiteAreNotIndependent() {
		List<Message> history = List.of(Message.tool(page("https://example.org/postgresql-releases", "PostgreSQL 18.1 is the latest stable release.")),
				Message.tool(page("https://blog.example.org/postgres", "PostgreSQL 18.1 is the latest stable release.")));
		String guarded = ResearchAnswerGuard.guard("What is the latest PostgreSQL version?", "The latest stable PostgreSQL version is 18.1.", history);
		assertTrue(guarded.contains("couldn't verify the requested latest/current version"), guarded);
	}

	private static String page(String url, String body) {
		return "URL: " + url + "\nHTTP status: 200\nContent-Type: text/html\nTitle: PostgreSQL\n\n" + body + "\n";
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
