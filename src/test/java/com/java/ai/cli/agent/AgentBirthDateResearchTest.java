package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.model.ToolDefinition;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.model.ToolResult;

class AgentBirthDateResearchTest {

	private static final String FIRST_SOURCE_URL = "https://www.computerhistory.org/profile/james-gosling/";
	private static final String SECOND_SOURCE_URL = "https://www.computerhistory.org/bio/james-gosling/";
	private static final String SOURCE_TEXT = "James Gosling was born on May 19, 1955. " + "He created the Java programming language " + "and worked at Sun Microsystems.";

	@Test
	void ordinaryBirthdayQuestionAutomaticallySearchesFetchesAndRejectsUnsupportedModelDate() {
		AtomicInteger modelCalls = new AtomicInteger();
		List<String> fetchedUrls = new ArrayList<>();

		ChatModel model = new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {

				modelCalls.incrementAndGet();

				// Deliberately return an incorrect date.
				// The application's research and answer guard must
				// reject this unsupported answer and recover using
				// evidence obtained from the fetched pages.
				return new ModelResponse("James Gosling was born on January 22, 1941.");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "birth-date-regression-model", "test://model");
			}
		};

		Tool search = new Tool() {

			@Override
			public String name() {
				return "web_search";
			}

			@Override
			public String description() {
				return "Test search tool returning two candidate pages.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\"," + "\"properties\":{" + "\"query\":{\"type\":\"string\"}" + "}," + "\"required\":[\"query\"]," + "\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				return ToolResult.success(call.id(), name(),
						"Search engine: test\n" + "Query: James Gosling birthday\n" + "Results: 2\n\n" + "1. James Gosling Biography\n" + "URL: " + FIRST_SOURCE_URL + "\n"
								+ "Snippet: Biography and career of James Gosling.\n\n" + "2. James Gosling Profile\n" + "URL: " + SECOND_SOURCE_URL + "\n"
								+ "Snippet: Biography and career of James Gosling.");
			}
		};

		Tool fetch = new Tool() {

			@Override
			public String name() {
				return "web_fetch";
			}

			@Override
			public String description() {
				return "Test fetch tool returning controlled page content.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\"," + "\"properties\":{" + "\"url\":{\"type\":\"string\"}" + "}," + "\"required\":[\"url\"]," + "\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				Map<String, Object> arguments = JsonParser.parseObject(call.argumentsJson());

				Object requestedUrl = arguments.get("url");

				assertTrue(requestedUrl instanceof String, "The fetch tool must receive a URL string.");

				String url = (String) requestedUrl;
				fetchedUrls.add(url);

				if (FIRST_SOURCE_URL.equals(url)) {
					// The first page is successfully fetched, but
					// it does not contain the requested birth date.
					return ToolResult.success(call.id(), name(), "URL: " + FIRST_SOURCE_URL + "\n" + "HTTP status: 200\n" + "Content-Type: text/html\n" + "Title: James Gosling Biography\n\n"
							+ "James Gosling created the Java programming " + "language and worked at Sun Microsystems.");
				}

				if (SECOND_SOURCE_URL.equals(url)) {
					// The second page contains the evidence needed
					// to answer the original question.
					return ToolResult.success(call.id(), name(), "URL: " + SECOND_SOURCE_URL + "\n" + "HTTP status: 200\n" + "Content-Type: text/html\n" + "Title: James Gosling Profile\n\n" + SOURCE_TEXT);
				}

				throw new AssertionError("Unexpected URL fetched: " + url);
			}
		};

		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")));

		String answer = agent.chat("James Gosling birthday");

		// The agent should make additional model calls while
		// conducting research and recovering from the first page.
		assertTrue(modelCalls.get() >= 2, "The model should be called again after deterministic research recovery.");

		// The first page must be fetched before the second page:
		// the first lacks the date, while the second supplies it.
		assertTrue(fetchedUrls.size() >= 2, "The agent should fetch another page when the first page lacks evidence.");

		assertEquals(FIRST_SOURCE_URL, fetchedUrls.get(0), "The first candidate should be fetched first.");

		assertEquals(SECOND_SOURCE_URL, fetchedUrls.get(1), "The second candidate should be fetched during recovery.");

		// Respect the configured research budget of at most two fetches.
		assertTrue(fetchedUrls.size() <= 2, "The agent must respect the maximum of two fetches.");

		// The final answer must use the supported birth date and
		// must not repeat the model's fabricated date.
		assertTrue(answer.contains("19 May 1955") || answer.contains("May 19, 1955") || answer.contains("19 May, 1955"),
				"The answer should contain the birth date supported by the fetched page. Actual answer: " + answer);

		assertFalse(answer.contains("January 22, 1941"), "The answer must not contain the unsupported model date. Actual answer: " + answer);
	}
}