package com.java.ai.cli.tool.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.search.SearchEngine;
import com.java.ai.cli.search.SearchManager;
import com.java.ai.cli.search.SearchRequest;
import com.java.ai.cli.search.SearchResponse;
import com.java.ai.cli.search.SearchResult;
import com.java.ai.cli.tool.ToolResult;
import com.java.ai.cli.tool.search.WebSearchTool;

class WebSearchToolTest {

	@Test
	void webSearchShouldReturnSearchResults() {
		SearchManager searchManager = new SearchManager(List.of(new FakeSearchEngine("google")), "google", 5);
		WebSearchTool tool = new WebSearchTool(searchManager);
		ToolCall toolCall = new ToolCall("call-1", "web_search", """
				{
				  "query": "Java 25"
				}
				""");
		ToolResult result = tool.execute(toolCall);
		assertTrue(result.success());
		assertEquals("call-1", result.toolCallId());
		assertEquals("web_search", result.toolName());
		assertTrue(result.content().contains("Java 25"));
		assertTrue(result.content().contains("https://example.com"));
	}

	@Test
	void invalidArgumentsShouldReturnFailure() {
		SearchManager searchManager = new SearchManager(List.of(new FakeSearchEngine("google")), "google", 5);
		WebSearchTool tool = new WebSearchTool(searchManager);
		ToolCall toolCall = new ToolCall("call-2", "web_search", """
				{
				  "query": ""
				}
				""");
		ToolResult result = tool.execute(toolCall);
		assertTrue(!result.success());
		assertTrue(result.content().contains("query"));
	}

	private static final class FakeSearchEngine implements SearchEngine {

		private final String name;

		private FakeSearchEngine(String name) {
			this.name = name;
		}

		@Override
		public String name() {
			return name;
		}

		@Override
		public SearchResponse search(SearchRequest request) {

			return new SearchResponse(name, request.query(), List.of(new SearchResult("Java 25 result", "https://example.com", "Information about Java 25.")));
		}
	}
}