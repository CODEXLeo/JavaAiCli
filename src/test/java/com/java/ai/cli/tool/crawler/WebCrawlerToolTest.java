package com.java.ai.cli.tool.crawler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.WebCrawlerConfig;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.model.ToolResult;
import com.java.ai.cli.web.WebPage;

class WebCrawlerToolTest {

	private static final WebCrawlerConfig CONFIG = new WebCrawlerConfig(5, 20, 10, 10_000);

	@Test
	void shouldCrawlSameOriginPagesBreadthFirst() {
		WebCrawlerTool tool = new WebCrawlerTool((url, maxLinks) -> switch (url) {
		case "https://example.com/" -> page(url, "Home", "Home page", List.of("https://example.com/about", "https://example.com/docs", "https://other.example.com/outside"));
		case "https://example.com/about" -> page(url, "About", "About page", List.of("https://example.com/team"));
		case "https://example.com/docs" -> page(url, "Docs", "Documentation", List.of());
		case "https://example.com/team" -> page(url, "Team", "Team page", List.of());
		default -> throw new IllegalArgumentException("Unexpected URL: " + url);
		}, CONFIG);
		ToolResult result = tool.execute(new ToolCall("crawl-1", "web_crawler", """
				{
				  "url": "https://example.com/"
				}
				"""));
		assertTrue(result.success());

		assertEquals("crawl-1", result.toolCallId());
		assertTrue(result.content().contains("Pages crawled: 4"));
		assertTrue(result.content().contains("Home page"));
		assertTrue(result.content().contains("About page"));
		assertTrue(result.content().contains("Documentation"));
		assertTrue(result.content().contains("Team page"));
		assertFalse(result.content().contains("outside"));
	}

	@Test
	void shouldRespectMaxPages() {
		WebCrawlerTool tool = new WebCrawlerTool((url, maxLinks) -> page(url, "Page", "content", List.of("https://example.com/two", "https://example.com/three")), CONFIG);
		ToolResult result = tool.execute(new ToolCall("crawl-2", "web_crawler", """
				{
				  "url": "https://example.com/",
				  "maxPages": 2
				}
				"""));
		assertTrue(result.success());
		assertTrue(result.content().contains("Pages crawled: 2"));
	}

	@Test
	void shouldRejectMaxPagesAboveConfiguredLimit() {
		/*
		 * The configuration itself must be valid:
		 *
		 * defaultMaxPages <= maxPages
		 *
		 * We therefore use 3/3 and test a requested value of 4.
		 */
		WebCrawlerConfig restrictedConfig = new WebCrawlerConfig(3, 3, 10, 10_000);
		WebCrawlerTool tool = new WebCrawlerTool((url, maxLinks) -> page(url, "Page", "content", List.of()), restrictedConfig);
		ToolResult result = tool.execute(new ToolCall("crawl-3", "web_crawler", """
				{
				  "url": "https://example.com/",
				  "maxPages": 4
				}
				"""));
		assertFalse(result.success());
		assertTrue(result.content().contains("configured crawler limit"));
	}

	@Test
	void shouldContinueWhenChildPageFails() {
		WebCrawlerTool tool = new WebCrawlerTool((url, maxLinks) -> {
			if (url.equals("https://example.com/broken")) {
				throw new IllegalStateException("HTTP 500");
			}
			return page(url, "Page", "content", List.of("https://example.com/broken"));
		}, CONFIG);
		ToolResult result = tool.execute(new ToolCall("crawl-4", "web_crawler", """
				{
				  "url": "https://example.com/"
				}
				"""));
		assertTrue(result.success());
		assertTrue(result.content().contains("Pages crawled: 1"));
		assertTrue(result.content().contains("Pages failed: 1"));
		assertTrue(result.content().contains("HTTP 500"));
	}

	@Test
	void shouldRejectBlankUrl() {

		WebCrawlerTool tool =
				new WebCrawlerTool(
						(url, maxLinks) -> {
							throw new IllegalStateException("Fetcher should not be called");
						},
						CONFIG);

		ToolResult result =
				tool.execute(
						new ToolCall(
								"crawl-5",
								"web_crawler",
								"""
								{
								  "url": ""
								}
								"""));

		assertFalse(result.success());
	}

	private WebPage page(String url, String title, String text, List<String> links) {

		return new WebPage(url, url, 200, "text/html", title, text, links);
	}
}