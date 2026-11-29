package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.model.Message;
import com.java.ai.cli.version.GenericVersionEvidenceExtractor;
import com.java.ai.cli.version.VersionProfiles;

/**
 * D-73, D-74, the 2026-11-29 12:05 held-out run with qwen2.5-coder:3b: "What is the latest Gradle release?" was answered
 * "Gradle 2.2" from gradle.org/whats-new/gradle-9/, whose sentences (verbatim) name Kotlin's version, not Gradle's.
 */
class VersionOfAnotherProductTest {

	static final String GRADLE_9_URL = "https://gradle.org/whats-new/gradle-9/";
	static final String GRADLE_9_TEXT = "Kotlin 2.1.0 (November 2024) and 2.2.0 (June 2025) followed with further improvements. "
			+ "Gradle 9 embeds the latest stable release of the Kotlin 2.2.x runtime and uses Kotlin language version 2.2. "
			+ "Gradle embeds the latest stable release of Groovy 4.0, a major upgrade from the Groovy 3.0 version used in Gradle 7 and 8.";

	private static String page(String url, String text) {
		return "URL: " + url + "\nHTTP status: 200\nTitle: What's new in Gradle 9\n\n" + text;
	}

	@Test
	void aReleaseLinePageOfARegisteredProductIsScoped() {
		assertTrue(VersionProfiles.require("gradle").isVersionScoped(GRADLE_9_URL));
		assertFalse(VersionProfiles.require("gradle").isVersionScoped("https://gradle.org/releases/"));
		assertFalse(VersionProfiles.require("windows").isVersionScoped("https://www.microsoft.com/en-us/windows/windows-11"), "11 is part of the product's name");
	}

	@Test
	void theWrongLiveAnswerIsRejected() {
		String guarded = ResearchAnswerGuard.guard("What is the latest Gradle release?",
				"The fetched source identifies Gradle 2.2 as the requested current release.\nSource: " + GRADLE_9_URL, List.of(Message.tool(page(GRADLE_9_URL, GRADLE_9_TEXT))));
		assertFalse(guarded.contains("Gradle 2.2 as"), guarded);
	}

	@Test
	void anotherProductsVersionIsNotRead() {
		// Same sentence on a page that is not a release-line page: the version still belongs to Kotlin and Groovy.
		String url = "https://gradle.org/whats-new/";
		assertNull(GenericVersionEvidenceExtractor.extract("What is the latest Gradle release?", page(url, GRADLE_9_TEXT)));
		String guarded = ResearchAnswerGuard.guard("What is the latest Gradle release?", "Gradle 2.2 is the latest release.\nSource: " + url,
				List.of(Message.tool(page(url, GRADLE_9_TEXT))));
		assertFalse(guarded.startsWith("Gradle 2.2"), guarded);
	}

	@Test
	void theProductsOwnNamesStillOwnTheirVersions() {
		String url = "https://maven.apache.org/download.cgi";
		String answer = "Apache Maven 3.10.2 is the latest release.\nSource: " + url;
		String guarded = ResearchAnswerGuard.guard("latest stable maven version", answer,
				List.of(Message.tool("URL: " + url + "\nHTTP status: 200\n\nApache Maven 3.10.2 is the latest release. It is the recommended version for all users.")));
		assertTrue(guarded.startsWith("Apache Maven 3.10.2"), guarded);
	}
}
