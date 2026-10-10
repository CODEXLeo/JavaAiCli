package com.java.ai.cli.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Test;

class HtmlLinkExtractorTest {

	@Test
	void shouldExtractAbsoluteAndRelativeLinks() {
		String html = """
				<html>
				  <body>
				    <a href="/docs">Docs</a>
				    <a href="guide.html">Guide</a>
				    <a href="https://example.com/about">
				      About
				    </a>
				  </body>
				</html>
				""";
		List<String> links = HtmlLinkExtractor.extractLinks(html, URI.create("https://example.com/start"), 20);
		assertEquals(List.of("https://example.com/docs", "https://example.com/guide.html", "https://example.com/about"), links);
	}

	@Test
	void shouldIgnoreNonHttpLinks() {
		String html = """
				<a href="mailto:test@example.com">Mail</a>
				<a href="javascript:void(0)">JS</a>
				<a href="ftp://example.com/file">FTP</a>
				<a href="/valid">Valid</a>
				""";
		List<String> links = HtmlLinkExtractor.extractLinks(html, URI.create("https://example.com/"), 20);
		assertEquals(List.of("https://example.com/valid"), links);
	}

	@Test
	void shouldRemoveFragments() {

		String html = """
				<a href="/docs#intro">Intro</a>
				<a href="/docs#install">Install</a>
				""";
		List<String> links = HtmlLinkExtractor.extractLinks(html, URI.create("https://example.com/"), 20);
		assertEquals(List.of("https://example.com/docs"), links);
	}

	@Test
	void shouldDeduplicateLinks() {
		String html = """
				<a href="/docs">Docs</a>
				<a href="/docs">Docs again</a>
				<a href="/docs#section">Section</a>
				""";
		List<String> links = HtmlLinkExtractor.extractLinks(html, URI.create("https://example.com/"), 20);
		assertEquals(1, links.size());
		assertTrue(links.contains("https://example.com/docs"));
	}

	@Test
	void shouldRespectMaximumLinks() {
		String html = """
				<a href="/one">One</a>
				<a href="/two">Two</a>
				<a href="/three">Three</a>
				<a href="/four">Four</a>
				""";
		List<String> links = HtmlLinkExtractor.extractLinks(html, URI.create("https://example.com/"), 2);

		assertEquals(2, links.size());
	}
}