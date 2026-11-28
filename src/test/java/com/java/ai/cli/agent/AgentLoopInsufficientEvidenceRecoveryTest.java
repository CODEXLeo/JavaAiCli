package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.model.ToolDefinition;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.model.ToolResult;

class AgentLoopInsufficientEvidenceRecoveryTest {

	private static final String FIRST_URL = "https://www.fifa.com/en/tournaments/mens/worldcup/canadamexicousa2026";
	private static final String SECOND_URL = "https://www.reuters.com/sports/soccer/2026-world-cup-final-report/";
	private static final String QUESTION = "Search the web and verify the 2026 FIFA World Cup winner " + "from the fetched source.";

	@Test
	void fetchesASecondSearchedSourceWhenTheFirstPageDoesNotSupportTheClaim() {
		ChatModel model = new ChatModel() {

			private int calls;

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				calls++;
				return switch (calls) {
				case 1 -> new ModelResponse("", List.of(new ToolCall("search-1", "web_search", "{\"query\":\"FIFA World Cup 2026 winner\"}")));
				case 2 -> new ModelResponse("", List.of(new ToolCall("fetch-1", "web_fetch", "{\"url\":\"" + FIRST_URL + "\"}")));
				case 3 -> new ModelResponse("France won the 2026 FIFA World Cup.");
				default -> {
					assertTrue(messages.stream().anyMatch(message -> message.role().name().equals("TOOL") && message.content().contains("Spain won the 2026 FIFA World Cup")),
							"The second source must be in context before synthesis is retried.");
					yield new ModelResponse("Spain won the 2026 FIFA World Cup.");
				}
				};
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "insufficient-evidence-recovery-test", "test://model");
			}
		};
		Tool search = new Tool() {

			@Override
			public String name() {
				return "web_search";
			}

			@Override
			public String description() {
				return "Returns an official tournament page and an independent final report.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\"," + "\"properties\":{\"query\":{\"type\":\"string\"}}," + "\"required\":[\"query\"]," + "\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				return ToolResult.success(call.id(), name(), "Search engine: test\n" + "Query: FIFA World Cup 2026 winner\n" + "Results: 2\n\n" + "1. FIFA World Cup 2026\n" + "URL: " + FIRST_URL + "\n\n"
						+ "2. FIFA World Cup 2026 Final Report\n" + "URL: " + SECOND_URL);
			}
		};
		Tool fetch = new Tool() {

			@Override
			public String name() {
				return "web_fetch";
			}

			@Override
			public String description() {
				return "Fetches only URLs returned by search.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\"," + "\"properties\":{\"url\":{\"type\":\"string\"}}," + "\"required\":[\"url\"]," + "\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				Map<String, Object> args = JsonParser.parseObject(call.argumentsJson());
				String url = (String) args.get("url");
				if (FIRST_URL.equals(url)) {
					return ToolResult.success(call.id(), name(),
							"URL: " + FIRST_URL + "\n" + "HTTP status: 200\n" + "Title: FIFA World Cup 2026\n\n" + "The tournament page lists participating teams, "
									+ "match schedules, host cities, stadium details, " + "and general competition information. It does not " + "identify the final winner or describe the "
									+ "decisive match result.");
				}
				assertEquals(SECOND_URL, url, "Recovery must fetch the second exact URL returned by search.");
				return ToolResult.success(call.id(), name(),
						"URL: " + SECOND_URL + "\n" + "HTTP status: 200\n" + "Title: FIFA World Cup 2026 Final Report\n\n" + "Spain won the 2026 FIFA World Cup final. "
								+ "The official final report describes the " + "championship match and confirms Spain as " + "the tournament winner. The result section "
								+ "records the final outcome and identifies " + "the winning national team.");
			}
		};
		AgentLoop loop = new AgentLoop(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter(), 8);
		List<Message> history = new ArrayList<>(List.of(Message.user(QUESTION)));
		ModelResponse response = loop.run(history);
		assertTrue(response.content().contains("Spain won the 2026 FIFA World Cup"));
		assertFalse(response.content().contains("France won the 2026 FIFA World Cup"));
		assertTrue(history.stream().anyMatch(message -> message.role().name().equals("TOOL") && message.content().contains(SECOND_URL)));
	}
}