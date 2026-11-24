package com.java.ai.cli.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.net.URI;

import org.junit.jupiter.api.Test;

/** Pages that only send the browser on, as blog.rust-lang.org/releases/latest/ does. */
class HtmlRedirectTest {

	private static final URI LATEST = URI.create("https://blog.rust-lang.org/releases/latest/");

	@Test
	void shortRedirectPageWithOneSameSiteLinkIsFollowed() {
		String html = "<!doctype html><html><head><title>Redirect</title><script>window.location.replace('/2026/11/12/Rust-1.100.0/')</script></head>"
				+ "<body><p><a href=\"https://blog.rust-lang.org/2026/11/12/Rust-1.100.0/\">Click here</a> to be redirected to the latest Rust release announcement.</p></body></html>";
		String text = HtmlTextExtractor.extractText(html, 10_000);
		assertEquals(URI.create("https://blog.rust-lang.org/2026/11/12/Rust-1.100.0/"), WebClient.htmlRedirectTarget(html, LATEST, "Redirect", text).orElseThrow());
	}

	@Test
	void metaRefreshIsFollowed() {
		String html = "<html><head><meta http-equiv=\"refresh\" content=\"0; url=/2026/11/12/Rust-1.100.0/\"></head><body></body></html>";
		assertEquals(URI.create("https://blog.rust-lang.org/2026/11/12/Rust-1.100.0/"), WebClient.htmlRedirectTarget(html, LATEST, "", "").orElseThrow());
	}

	@Test
	void ordinaryPagesAndOtherSitesAreNotFollowed() {
		String elsewhere = "<html><head><title>Redirect</title></head><body><a href=\"https://example.net/x\">Click here</a> to be redirected.</body></html>";
		assertFalse(WebClient.htmlRedirectTarget(elsewhere, LATEST, "Redirect", "Click here to be redirected.").isPresent(), "another site");
		StringBuilder longText = new StringBuilder();
		for (int i = 0; i < 60; i++) {
			longText.append("release notes word ");
		}
		String article = "<html><head><title>Rust releases</title></head><body><p>" + longText + "</p><a href=\"/2026/11/12/Rust-1.100.0/\">redirected here</a></body></html>";
		assertFalse(WebClient.htmlRedirectTarget(article, LATEST, "Rust releases", longText + " redirected here").isPresent(), "a readable page is not a redirect page");
	}
}
