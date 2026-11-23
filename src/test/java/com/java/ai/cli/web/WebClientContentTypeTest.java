package com.java.ai.cli.web;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WebClientContentTypeTest {

	@Test
	void preservesXmlElementNamesForReleaseMetadata() {
		String xml = """
				<?xml version="1.0" encoding="UTF-8"?>
				<metadata>
				  <versioning>
				    <latest>4.2.0</latest>
				    <release>4.1.1</release>
				  </versioning>
				</metadata>
				""";
		String extracted = WebClient.extractReadableText(xml, "application/xml", 2000);
		assertTrue(extracted.contains("<latest>4.2.0</latest>"));
		assertTrue(extracted.contains("<release>4.1.1</release>"));
	}

	@Test
	void keepsPlainTextReadableWithoutApplyingHtmlTagStripping() {
		String plain = "Spring Boot release: 4.1.1; latest stable version.";

		assertTrue(WebClient.extractReadableText(plain, "text/plain", 1000).contains("4.1.1"));
	}
}