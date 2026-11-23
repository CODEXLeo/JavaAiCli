package com.java.ai.cli.web;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HtmlTextExtractorTest {

	@Test
	void extractsMetaDescriptionWhenVisibleContentIsRenderedByJavascript() {
		String html = """
				<html><head>
				<title>Spring Initializr</title>
				<meta name="description"
				      content="Create a Spring Boot project with the latest Spring Boot release metadata.">
				<script src="/app.js"></script>
				</head><body><div id="app"></div></body></html>
				""";

		String text = HtmlTextExtractor.extractText(html, 1000);

		assertTrue(text.contains("Create a Spring Boot project"));
		assertTrue(text.contains("latest Spring Boot release metadata"));
	}

	@Test
	void extractsJsonLdButDoesNotExposeJavascriptBundlesAsReadableText() {
		String html = """
				<html><head>
				<script type="application/ld+json">
				{"name":"Spring Boot",
				 "description":"Spring Boot release documentation"}
				</script>
				<script>const secretAppBundle = "DO_NOT_INCLUDE";</script>
				</head><body><p>Official release notes.</p></body></html>
				""";

		String text = HtmlTextExtractor.extractText(html, 1000);

		assertTrue(text.contains("Spring Boot release documentation"));
		assertTrue(text.contains("Official release notes"));
		assertTrue(!text.contains("DO_NOT_INCLUDE"));
	}
}