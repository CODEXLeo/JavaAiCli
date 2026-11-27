package com.java.ai.cli.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** gnu.org answered HTTP 429 on 2026-11-26; the client waits once before retrying. */
class WebClientRetryAfterTest {

	@Test
	void usesTheServersDelayInSeconds() {
		assertEquals(2000L, WebClient.retryAfterMillis("2"));
	}

	@Test
	void capsLongDelaysAtEightSeconds() {
		assertEquals(8000L, WebClient.retryAfterMillis("120"));
	}

	@Test
	void defaultsToThreeSecondsWhenTheHeaderIsMissingOrADate() {
		assertEquals(3000L, WebClient.retryAfterMillis(""));
		assertEquals(3000L, WebClient.retryAfterMillis(null));
		assertEquals(3000L, WebClient.retryAfterMillis("Wed, 26 Nov 2026 10:31:00 GMT"));
	}
}
