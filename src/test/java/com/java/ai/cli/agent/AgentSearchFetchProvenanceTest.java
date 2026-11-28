package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.MessageRole;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.model.ToolDefinition;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.model.ToolResult;

class AgentSearchFetchProvenanceTest {

	private static final String OFFICIAL_URL = "https://docs.ollama.com/capabilities/tool-calling";
	private static final String PAGE_TEXT = "Ollama supports tool calling, including parallel tool calls.";

	@Test
	void shouldPassSearchResultUrlToFetchAndReturnFetchedTextForFinalAnswer() {
		RecordingSearchTool searchTool = new RecordingSearchTool();
		RecordingFetchTool fetchTool = new RecordingFetchTool();
		RecordingResearchModel model = new RecordingResearchModel(OFFICIAL_URL, PAGE_TEXT);
		ToolRegistry registry = new ToolRegistry(List.of(searchTool, fetchTool));
		AgentLoop loop = new AgentLoop(model, registry, new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter());
		List<Message> history = new java.util.ArrayList<>(List.of(Message.user("Find and verify the official Ollama tool-calling documentation.")));
		ModelResponse response = loop.run(history);
		assertEquals(OFFICIAL_URL, fetchTool.requestedUrl, "web_fetch must receive the exact URL returned by web_search");
		assertTrue(model.sawSearchResultBeforeFetch, "the model must receive the search result before requesting web_fetch");
		assertTrue(model.sawFetchedPageBeforeFinalAnswer, "the fetched page text must be included in the model context before final synthesis");
		assertTrue(response.content().contains("parallel tool calls"));
		assertEquals(3, model.calls, "search, fetch, and final synthesis should take three model calls");
	}

	@Test
	void shouldAllowVerifiedClaimAboutOneFetchedOfficialSourceWhenSearchAlsoReturnedThirdPartyResults() {
		RecordingSearchTool searchTool = new RecordingSearchTool();
		RecordingFetchTool fetchTool = new RecordingFetchTool();
		String answer = "I verified the official source: " + OFFICIAL_URL + "; it explains parallel tool calls.";
		RecordingResearchModel model = new RecordingResearchModel(OFFICIAL_URL, PAGE_TEXT, answer, false);
		ToolRegistry registry = new ToolRegistry(List.of(searchTool, fetchTool));
		AgentLoop loop = new AgentLoop(model, registry, new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter());
		List<Message> history = new java.util.ArrayList<>(List.of(Message.user("Find and verify the official Ollama tool-calling documentation.")));
		ModelResponse response = loop.run(history);
		assertTrue(response.content().startsWith(answer), "The original answer should remain intact before the application-generated source list.");
		assertTrue(response.content().contains("Sources (generated from this turn's actual web-tool results)"), "The application should append a source list generated from real tool evidence.");
		assertTrue(response.content().contains("Pages fetched and inspected (1):"), "Only the successfully fetched official page should be listed as inspected.");
		assertTrue(response.content().contains("- Tool calling — Ollama\n  URL: " + OFFICIAL_URL), "The fetched page should show its title and bare URL on separate lines.");
		assertFalse(response.content().contains("]("), "Source URLs must not be wrapped in Markdown parentheses in terminal output.");
		assertTrue(response.content().contains("Distinct search results returned (3)"), "Search results should be disclosed separately from pages that were fetched.");
		assertTrue(response.content().contains("docs.parallel.ai") && response.content().contains("ibm.com/think/tutorials"),
				"Third-party search results may be listed as search results, not represented as fetched pages.");
		assertEquals(3, model.calls, "A correctly scoped claim about one fetched official source should not be rejected because other search results are third-party.");
	}

	@Test
	void shouldRejectFinalAnswerThatLabelsThirdPartySearchResultsAsOfficial() {
		RecordingSearchTool searchTool = new RecordingSearchTool();
		RecordingFetchTool fetchTool = new RecordingFetchTool();
		String misleadingAnswer = "I verified these official URLs: " + OFFICIAL_URL + " and https://docs.parallel.ai/integrations/ollama-tool-calling";
		RecordingResearchModel model = new RecordingResearchModel(OFFICIAL_URL, PAGE_TEXT, misleadingAnswer, true);
		ToolRegistry registry = new ToolRegistry(List.of(searchTool, fetchTool));
		AgentLoop loop = new AgentLoop(model, registry, new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter());
		List<Message> history = new java.util.ArrayList<>(List.of(Message.user("Find and verify the official Ollama tool-calling documentation.")));
		ModelResponse response = loop.run(history);
		assertTrue(model.sawOfficialClassificationBeforeFetch, "application-derived official/third-party labels must be sent to the model");
		assertTrue(model.sawCorrectionInstruction, "the agent must request correction after an unsupported official-source claim");
		assertTrue(response.content().contains("rejected the generated answer"), "repeated unsupported claims must trigger a deterministic safe response");
		assertTrue(response.content().contains(OFFICIAL_URL), "the safe response should identify the official source actually fetched");
		assertTrue(!response.content().contains("docs.parallel.ai"), "the safe response must not repeat the third-party URL as official");
		assertEquals(4, model.calls);
	}

	private static final class RecordingSearchTool implements Tool {

		@Override
		public String name() {
			return "web_search";
		}

		@Override
		public String description() {
			return "Deterministic search tool for the provenance test.";
		}

		@Override
		public String parametersJson() {
			return """
					{"type":"object","properties":{"query":{"type":"string"}},"required":["query"],"additionalProperties":false}
					""";
		}

		@Override
		public ToolResult execute(ToolCall call) {
			String content = """
					Search engine: searxng
					Query: official Ollama tool calling documentation
					Results: 3

					1. Tool calling — Ollama
					URL: %s
					Snippet: Official documentation for using tools with Ollama.

					2. Ollama integration — Parallel
					URL: https://docs.parallel.ai/integrations/ollama-tool-calling
					Snippet: Third-party integration guide.

					3. Local tool calling with Ollama — IBM
					URL: https://www.ibm.com/think/tutorials/local-tool-calling-ollama-granite
					Snippet: Third-party tutorial.
					""".formatted(OFFICIAL_URL).trim();
			return ToolResult.success(call.id(), name(), content);
		}
	}

	private static final class RecordingFetchTool implements Tool {

		private String requestedUrl;

		@Override
		public String name() {
			return "web_fetch";
		}

		@Override
		public String description() {
			return "Deterministic fetch tool for the provenance test.";
		}

		@Override
		public String parametersJson() {
			return """
					{"type":"object","properties":{"url":{"type":"string"}},"required":["url"],"additionalProperties":false}
					""";
		}

		@Override
		public ToolResult execute(ToolCall call) {
			Map<String, Object> arguments = JsonParser.parseObject(call.argumentsJson());
			Object value = arguments.get("url");
			if (!(value instanceof String url) || url.isBlank()) {
				return ToolResult.failure(call.id(), name(), "Missing URL");
			}
			requestedUrl = url;
			return ToolResult.success(call.id(), name(), """
					URL: %s
					HTTP status: 200
					Content-Type: text/html
					Title: Tool calling — Ollama

					%s
					""".formatted(url, PAGE_TEXT).trim());
		}
	}

	private static final class RecordingResearchModel implements ChatModel {

		private final String expectedUrl;
		private final String expectedPageText;
		private final String finalAnswer;
		private final boolean repeatFinalAnswer;
		private int calls;
		private boolean sawSearchResultBeforeFetch;
		private boolean sawFetchedPageBeforeFinalAnswer;
		private boolean sawOfficialClassificationBeforeFetch;
		private boolean sawCorrectionInstruction;

		private RecordingResearchModel(String expectedUrl, String expectedPageText) {
			this(expectedUrl, expectedPageText, "The official Ollama guide explains tool calling and parallel tool calls.", false);
		}

		private RecordingResearchModel(String expectedUrl, String expectedPageText, String finalAnswer, boolean repeatFinalAnswer) {
			this.expectedUrl = expectedUrl;
			this.expectedPageText = expectedPageText;
			this.finalAnswer = finalAnswer;
			this.repeatFinalAnswer = repeatFinalAnswer;
		}

		@Override
		public ModelResponse chat(List<Message> messages) {
			return chat(messages, List.of());
		}

		@Override
		public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
			calls++;
			if (calls == 1) {
				assertTrue(messages.stream().anyMatch(message -> message.role() == MessageRole.USER));
				return new ModelResponse("", List.of(new ToolCall("search-call", "web_search", "{\"query\":\"official Ollama tool calling documentation\"}")));
			}
			if (calls == 2) {
				String searchEvidence = toolMessages(messages).stream().map(Message::content).filter(content -> content.contains("Results: 3")).findFirst()
						.orElseThrow(() -> new AssertionError("Search result was not returned to the model"));
				assertTrue(searchEvidence.contains(expectedUrl));
				assertTrue(searchEvidence.contains("Application source classification: RECOGNIZED_OFFICIAL_DOMAIN"));
				assertTrue(searchEvidence.contains("Application source classification: UNRECOGNIZED_OR_THIRD_PARTY_DOMAIN"));
				sawOfficialClassificationBeforeFetch = true;
				sawSearchResultBeforeFetch = true;
				return new ModelResponse("", List.of(new ToolCall("fetch-call", "web_fetch", "{\"url\":\"" + expectedUrl + "\"}")));
			}
			if (calls == 3 || (repeatFinalAnswer && calls >= 4)) {
				if (calls >= 4) {
					sawCorrectionInstruction = messages.stream().anyMatch(message -> message.role() == MessageRole.USER && message.content().contains("unsupported claim about official or verified URLs"));
				}
				String fetchedEvidence = toolMessages(messages).stream().map(Message::content).filter(content -> content.contains("HTTP status: 200")).findFirst()
						.orElseThrow(() -> new AssertionError("Fetched page was not returned to the model"));
				assertTrue(fetchedEvidence.contains(expectedUrl));
				assertTrue(fetchedEvidence.contains(expectedPageText));
				sawFetchedPageBeforeFinalAnswer = true;
				return new ModelResponse(finalAnswer);
			}
			throw new AssertionError("Unexpected model call: " + calls);
		}

		private List<Message> toolMessages(List<Message> messages) {
			return messages.stream().filter(message -> message.role() == MessageRole.TOOL).toList();
		}

		@Override
		public ModelInfo info() {
			return new ModelInfo("test", "provenance-test-model", "test://model");
		}
	}
}
