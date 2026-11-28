package com.java.ai.cli.tool.search;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.model.ToolResult;
import com.java.ai.cli.search.ExtractedPageText;

/**
 * D-64. The 2026-11-28 17:58 run of "C latest version": iso.org answered HTTP 403
 * to both fetches and WG14's N3220 is a PDF, so no fetch succeeded and the answer
 * was refused, although Tavily had already extracted the ISO page.
 */
class WebFetchToolExtractedCopyTest {

	private static final String ISO = "https://www.iso.org/standard/82075.html";
	private static final String N3220 = "https://www.open-std.org/jtc1/sc22/wg14/www/docs/n3220.pdf";

	@AfterEach
	void clear() {
		ExtractedPageText.clear();
	}

	private static String isoPageText() throws IOException {
		try (InputStream input = WebFetchToolExtractedCopyTest.class.getClassLoader().getResourceAsStream("version-pages/iso-c-2024.txt")) {
			String page = new String(input.readAllBytes(), StandardCharsets.UTF_8);
			return page.substring(page.indexOf("\n\n") + 2);
		}
	}

	private static ToolResult fetch(String url, String error) {
		WebFetchTool tool = new WebFetchTool(requested -> {
			throw new IllegalStateException(error);
		}, System::currentTimeMillis);
		return tool.execute(new ToolCall("f", "web_fetch", "{\"url\":\"" + url + "\"}"));
	}

	@Test
	void aBotBlockUsesTheSearchApisExtractedCopy() throws IOException {
		ExtractedPageText.put(ISO, "ISO/IEC 9899:2024 - Information technology — Programming languages — C", isoPageText(), "Tavily");
		ToolResult result = fetch(ISO, "Web server returned HTTP 403 for " + ISO);
		assertTrue(result.success(), result.content());
		assertTrue(result.content().contains("Text-Source: Tavily's extracted copy of this page (the site answered HTTP 403 to this fetch)"), result.content());
		assertTrue(result.content().contains("Status : Published"), result.content());
	}

	@Test
	void aPdfUsesTheSearchApisExtractedCopy() {
		ExtractedPageText.put(N3220, "ISO/IEC 9899:2024", ("ISO/IEC 9899:2024 working draft N3220. This document specifies the form and establishes the interpretation of programs written in the C programming language. ").repeat(8),
				"Tavily");
		ToolResult result = fetch(N3220, "Unsupported web content type: application/pdf");
		assertTrue(result.success(), result.content());
		assertTrue(result.content().contains("(this fetcher cannot read application/pdf)"), result.content());
	}

	@Test
	void withoutAnExtractedCopyTheFetchStillFails() {
		assertFalse(fetch(ISO, "Web server returned HTTP 403 for " + ISO).success());
		assertFalse(fetch(N3220, "Unsupported web content type: application/pdf").success());
	}

	@Test
	void otherFailuresAreNotReplacedByTheCopy() throws IOException {
		ExtractedPageText.put(ISO, "ISO", isoPageText(), "Tavily");
		assertFalse(fetch(ISO, "Web server returned HTTP 404 for " + ISO).success(), "a missing page is not a refusal");
	}
}
