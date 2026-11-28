package com.java.ai.cli.tool.search;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.WebFetchConfig;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.model.ToolResult;
import com.java.ai.cli.web.HtmlTextExtractor;
import com.java.ai.cli.web.WebClient;

class WebFetchToolTest {

	@Test
	void shouldExtractTitleAndVisibleText() {
		String html = """
				<!doctype html>
				<html>
				  <head>
				    <title>Test Page</title>
				    <style>
				      hidden style text
				    </style>
				  </head>
				  <body>
				    <h1>Hello from the test page.</h1>
				    <p>This is visible content.</p>
				    <script>
				      secret script text
				    </script>
				  </body>
				</html>
				""";
		String title = HtmlTextExtractor.extractTitle(html);
		String text = HtmlTextExtractor.extractText(html, 10_000);
		assertTrue(title.equals("Test Page"));
		assertTrue(text.contains("Hello from the test page."));
		assertTrue(text.contains("This is visible content."));
		assertFalse(text.contains("secret script text"));
		assertFalse(text.contains("hidden style text"));
	}

	@Test
	void shouldRejectLocalhost() {
		ToolResult result = execute("http://localhost:8080/");
		assertFalse(result.success());
		assertTrue(result.content().toLowerCase().contains("localhost"));
	}

	@Test
	void shouldRejectLoopbackIp() {
		ToolResult result = execute("http://127.0.0.1:8080/");
		assertFalse(result.success());
		assertTrue(result.content().toLowerCase().contains("local"));
	}

	@Test
	void shouldRejectPrivateIp() {

		ToolResult result = execute("http://192.168.1.1/");

		assertFalse(result.success());

		assertTrue(result.content().toLowerCase().contains("private"));
	}

	@Test
	void shouldRejectFileScheme() {
		ToolResult result = execute("file:///C:/secret.txt");
		assertFalse(result.success());
		assertTrue(result.content().toLowerCase().contains("http"));
	}

	@Test
	void shouldRejectUserInfoInUrl() {
		ToolResult result = execute("https://user:password@example.com/");
		assertFalse(result.success());
		assertTrue(result.content().toLowerCase().contains("credentials"));
	}

	private ToolResult execute(String url) {
		WebFetchConfig configuration = new WebFetchConfig("JavaAiCli-Test/1.0", 5, 1024 * 1024, 10_000, 3);
		WebFetchTool tool = new WebFetchTool(new WebClient(configuration));
		ToolCall toolCall = new ToolCall("test-call", "web_fetch", """
				{
				  "url": "%s"
				}
				""".formatted(url.replace("\"", "\\\"")));

		return tool.execute(toolCall);
	}

	@Test
	void shouldReportDnsFailureForUnreachableReservedHost() {
		ToolResult result = execute("https://java-ai-cli-unresolvable-test-host.invalid/");
		assertFalse(result.success());
		assertTrue(result.content().contains("Unable to resolve host"));
	}
}