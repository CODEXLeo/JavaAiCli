package com.java.ai.cli.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class WebFetchUserAgentTest {

	@Test
	void contactEmailIsAddedInTheFormWikipediaAccepts() {
		assertEquals("JavaAiCli/0.0.1 (dev@example.com)", WebFetchConfig.userAgentWithContact("JavaAiCli/0.0.1", " dev@example.com "));
	}

	@Test
	void theEmailGoesOnlyToWikimediaSites() {
		// 2026-11-25: Wikipedia 403 without the email, oracle.com 403 with it.
		WebFetchConfig config = new WebFetchConfig("JavaAiCli/0.0.1", 5, 1000, 1000, 3, "dev@example.com");
		assertEquals("JavaAiCli/0.0.1 (dev@example.com)", config.userAgentFor(java.net.URI.create("https://en.wikipedia.org/wiki/C_(programming_language)")));
		assertEquals("JavaAiCli/0.0.1 (dev@example.com)", config.userAgentFor(java.net.URI.create("https://upload.wikimedia.org/x.png")));
		assertEquals("JavaAiCli/0.0.1", config.userAgentFor(java.net.URI.create("https://www.oracle.com/java/technologies/downloads/")));
		assertEquals("JavaAiCli/0.0.1", config.userAgentFor(java.net.URI.create("https://notwikipedia.org/")));
		assertEquals("JavaAiCli/0.0.1", config.userAgentFor(java.net.URI.create("https://wikipedia.org.evil.example/")));
		assertEquals("JavaAiCli/0.0.1", new WebFetchConfig("JavaAiCli/0.0.1", 5, 1000, 1000, 3).userAgentFor(java.net.URI.create("https://en.wikipedia.org/")));
	}

	@Test
	void withoutAValidEmailTheUserAgentIsUnchanged() {
		assertEquals("JavaAiCli/0.0.1", WebFetchConfig.userAgentWithContact("JavaAiCli/0.0.1", null));
		assertEquals("JavaAiCli/0.0.1", WebFetchConfig.userAgentWithContact("JavaAiCli/0.0.1", ""));
		assertEquals("JavaAiCli/0.0.1", WebFetchConfig.userAgentWithContact("JavaAiCli/0.0.1", "https://github.com/someone"));
		assertEquals("JavaAiCli/0.0.1", WebFetchConfig.userAgentWithContact("JavaAiCli/0.0.1", "a@b.com\r\nX-Injected: 1"));
	}
}
