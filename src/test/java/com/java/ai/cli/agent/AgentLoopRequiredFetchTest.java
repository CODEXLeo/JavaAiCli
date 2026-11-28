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
import com.java.ai.cli.model.MessageRole;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.model.ToolDefinition;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.model.ToolResult;

class AgentLoopRequiredFetchTest {

	private static final String URL = "https://docs.example.test/guide";
	private static final String REQUEST = "Search for a specific detail in the documentation, " + "fetch the source page, and explain it based on " + "the fetched content.";

	@Test
	void rejectsPrematureFinalAnswerAndContinuesToFetch() {
		ScriptedModel model = new ScriptedModel(false, false);
		AgentLoop loop = loop(model, registry(false), 6);
		List<Message> history = new ArrayList<>(List.of(Message.user(REQUEST)));
		ModelResponse response = loop.run(history);
		assertTrue(response.content().contains("Verified explanation based on fetched page text."));
		assertTrue(response.content().contains("https://docs.example.test/guide"));
		assertEquals(3, model.calls, "The application fetches after the premature final and then requests synthesis.");
		assertTrue(model.sawFetchedPage, "Fetched content must be in context before accepting the final answer.");
		assertTrue(history.stream().anyMatch(message -> message.role() == MessageRole.TOOL && message.content().contains("Fetched detail: blue")));
	}

	@Test
	void returnsHonestLimitationWhenFetchFails() {
		ScriptedModel model = new ScriptedModel(true, false);
		AgentLoop loop = loop(model, registry(true), 4);
		List<Message> history = new ArrayList<>(List.of(Message.user(REQUEST)));
		ModelResponse response = loop.run(history);
		assertTrue(response.content().toLowerCase().contains("no source page was successfully fetched") || response.content().toLowerCase().contains("no source page was successfully fetched from"));
		assertFalse(response.content().contains("Based on the content fetched"));
		assertEquals(2, model.calls, "After research budget exhaustion, the agent should stop with a limitation instead of asking for another unsupported answer.");
	}

	@Test
	void blocksGuessedFetchAfterEmptySearchAndUsesSecondSearchResult() {
		String verifiedUrl = "https://docs.example.test/verified-guide";
		ChatModel model = new ChatModel() {

			private int calls;

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				calls++;
				if (calls == 1) {
					return new ModelResponse("", List.of(new ToolCall("search-1", "web_search", "{\"query\":\"first query\"}")));
				}
				if (calls == 2) {
					return new ModelResponse("", List.of(new ToolCall("fetch-guessed", "web_fetch", "{\"url\":\"https://docs.example.test/guessed-path\"}")));
				}
				if (calls == 3) {
					assertTrue(messages.stream().anyMatch(message -> message.content().contains("previous web_search returned no usable source URLs")));
					return new ModelResponse("", List.of(new ToolCall("search-2", "web_search", "{\"query\":\"different documentation query\"}")));
				}
				if (calls == 4) {
					return new ModelResponse("I found the source and will explain it now.");
				}
				assertTrue(messages.stream().anyMatch(message -> message.role() == MessageRole.TOOL && message.content().contains("Fetched detail: green")));
				return new ModelResponse("Verified explanation based on the fetched page.");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "unverified-fetch-test", "test://model");
			}
		};
		Tool search = new Tool() {

			private int calls;

			@Override
			public String name() {
				return "web_search";
			}

			@Override
			public String description() {
				return "Searches for a source.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}}," + "\"required\":[\"query\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				calls++;
				if (calls == 1) {
					return ToolResult.success(call.id(), name(), "Search engine: test\n" + "Query: first query\n" + "Results: 0\n\n" + "No search results were found.");
				}
				return ToolResult.success(call.id(), name(), "Search engine: test\n" + "Query: different documentation query\n" + "Results: 1\n\n" + "1. Documentation guide\n" + "URL: " + verifiedUrl);
			}
		};
		Tool fetch = new Tool() {

			@Override
			public String name() {
				return "web_fetch";
			}

			@Override
			public String description() {
				return "Fetches only verified result URLs.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\"}}," + "\"required\":[\"url\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				Map<String, Object> args = JsonParser.parseObject(call.argumentsJson());
				assertEquals(verifiedUrl, args.get("url"), "A guessed URL must never reach the fetch tool.");
				return ToolResult.success(call.id(), name(), "URL: " + verifiedUrl + "\n" + "HTTP status: 200\n" + "Title: Documentation guide\n\n" + "Fetched detail: green");
			}
		};
		AgentLoop loop = loop(model, new ToolRegistry(List.of(search, fetch)), 8);
		List<Message> history = new ArrayList<>(List.of(Message.user(REQUEST)));
		ModelResponse response = loop.run(history);
		assertTrue(response.content().contains("Verified explanation based on the fetched page."));
		assertTrue(response.content().contains("https://docs.example.test/verified-guide"));
	}

	@Test
	void retriesSynthesisOnceWhenModelRefusesAfterSuccessfulFetch() {
		ChatModel model = new ChatModel() {

			private int calls;

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				calls++;
				return new ModelResponse("I apologize, but I'm unable to assist with that request.");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "generic-refusal-test", "test://model");
			}
		};
		AgentLoop loop = loop(model, registry(false), 6);
		List<Message> history = new ArrayList<>(List.of(Message.user(REQUEST)));
		ModelResponse response = loop.run(history);
		assertTrue(response.content().contains("Sources inspected"));
		assertTrue(response.content().contains("https://docs.example.test/guide"));
		assertFalse(response.content().contains("Fetched detail: blue"), "The fallback must not dump raw fetched page text as an answer.");
	}

	@Test
	void currentEventQuestionMustFetchAndRejectUnsupportedWinnerAndScoreClaims() {
		ChatModel model = new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				return new ModelResponse("The 2026 FIFA World Cup was won by France, " + "who defeated England 4-2 in the final.");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "hallucinating-current-event-test", "test://model");
			}
		};
		AgentLoop loop = loop(model, registry(false), 6);
		List<Message> history = new ArrayList<>(List.of(Message.user("2026 FIFA World Cup winner")));
		ModelResponse response = loop.run(history);
		assertTrue(history.stream().anyMatch(message -> message.role() == MessageRole.TOOL && message.content().contains("HTTP status: 200")),
				"Current-event questions must cause a real source fetch even if the model answers immediately.");
		assertTrue(response.content().contains("couldn't verify the generated current-fact answer"), "Unsupported result claims must fail closed instead of being returned as facts.");
		assertFalse(response.content().contains("France, who defeated England 4-2"), "The hallucinated winner and score must not escape the grounding safeguard.");
	}

	@Test
	void currentJavaVersionMustNotAcceptAnOlderPatchFromAReleasePage() {
		String url = "https://www.oracle.com/java/technologies/downloads/";
		String sourceText = "URL: " + url + "\nHTTP status: 200\nTitle: Java Downloads | Oracle\n" + "Java SE Development Kit downloads. JDK 26 is the current feature release. "
				+ "JDK 17.0.20.1 is also listed for the Java 17 update line.";
		Tool search = new Tool() {

			@Override
			public String name() {
				return "web_search";
			}

			@Override
			public String description() {
				return "Searches Oracle release pages.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				return ToolResult.success(call.id(), name(),
						"Search engine: test\nQuery: Java JDK current stable release Oracle official downloads\n" + "Results: 1\n\n1. Java Downloads | Oracle\nURL: " + url);
			}
		};
		Tool fetch = new Tool() {

			@Override
			public String name() {
				return "web_fetch";
			}

			@Override
			public String description() {
				return "Fetches the Oracle release page.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\"}},\"required\":[\"url\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				Map<String, Object> args = JsonParser.parseObject(call.argumentsJson());
				assertEquals(url, args.get("url"));
				return ToolResult.success(call.id(), name(), sourceText);
			}
		};
		ChatModel model = new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				return new ModelResponse("The latest Java version is JDK 17.0.20.1.");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "stale-java-version-test", "test://model");
			}
		};
		AgentLoop loop = loop(model, new ToolRegistry(List.of(search, fetch)), 7);
		List<Message> history = new ArrayList<>(List.of(Message.user("latest Java version")));
		ModelResponse response = loop.run(history);
		assertTrue(response.content().startsWith("JDK 26 is the latest current release"), "The explicit current-feature-release statement should recover a deterministic answer. Response was: " + response.content());
		assertFalse(response.content().contains("JDK 17.0.20.1"), "An old update-line patch must not be reported as the latest Java feature release.");
	}

	@Test
	void currentEventBareWinnerNameMustBeGroundedInOutcomeEvidence() {
		ChatModel model = new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				return new ModelResponse("Spain");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "bare-current-event-answer-test", "test://model");
			}
		};
		AgentLoop loop = loop(model, registry(false), 6);
		List<Message> history = new ArrayList<>(List.of(Message.user("2026 FIFA World Cup winner")));
		ModelResponse response = loop.run(history);
		assertTrue(response.content().contains("couldn't verify the generated current-fact answer"), "A bare team name is not evidence that the fetched source identifies that team as the winner.");
		assertFalse(response.content().equals("Spain"), "The ungrounded one-word answer must not escape the safeguard.");
	}

	@Test
	void ordinaryDirectQuestionDoesNotRequireFetch() {
		ScriptedModel model = new ScriptedModel(false, true);
		AgentLoop loop = loop(model, new ToolRegistry(), 4);
		List<Message> history = new ArrayList<>(List.of(Message.user("What is a Java record?")));
		ModelResponse response = loop.run(history);
		assertEquals("A record is a concise data-carrier class.", response.content());
		assertEquals(1, model.calls);
	}

	private AgentLoop loop(ChatModel model, ToolRegistry registry, int maxIterations) {
		return new AgentLoop(model, registry, new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter(), maxIterations);
	}

	private ToolRegistry registry(boolean failFetch) {
		return new ToolRegistry(List.of(new SearchTool(), new FetchTool(failFetch)));
	}

	private static final class ScriptedModel implements ChatModel {

		private final boolean failFetch;
		private final boolean directAnswer;
		private int calls;
		private boolean sawContinuationInstruction;
		private boolean sawFetchedPage;

		private ScriptedModel(boolean failFetch, boolean directAnswer) {
			this.failFetch = failFetch;
			this.directAnswer = directAnswer;
		}

		@Override
		public ModelResponse chat(List<Message> messages) {
			return chat(messages, List.of());
		}

		@Override
		public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
			calls++;
			if (directAnswer) {
				return new ModelResponse("A record is a concise data-carrier class.");
			}
			sawContinuationInstruction |= messages.stream().anyMatch(message -> message.role() == MessageRole.USER && message.content().contains("user explicitly required a fetched source page"));
			sawFetchedPage |= messages.stream().anyMatch(message -> message.role() == MessageRole.TOOL && message.content().contains("Fetched detail: blue"));
			if (calls == 1) {
				return new ModelResponse("", List.of(new ToolCall("search-1", "web_search", "{\"query\":\"documentation detail\"}")));
			}
			if (failFetch && calls == 3) {
				return new ModelResponse("", List.of(new ToolCall("fetch-1", "web_fetch", "{\"url\":\"" + URL + "\"}")));
			}
			if (!failFetch && calls == 3) {
				assertTrue(sawFetchedPage);
				return new ModelResponse("Verified explanation based on fetched page text.");
			}
			return new ModelResponse("Based on the content fetched from the documentation, " + "the detail is blue.");
		}

		@Override
		public ModelInfo info() {
			return new ModelInfo("test", "required-fetch-test", "test://model");
		}
	}

	private static final class SearchTool implements Tool {

		@Override
		public String name() {
			return "web_search";
		}

		@Override
		public String description() {
			return "Returns one source URL for testing.";
		}

		@Override
		public String parametersJson() {
			return "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}}," + "\"required\":[\"query\"],\"additionalProperties\":false}";
		}

		@Override
		public ToolResult execute(ToolCall call) {
			return ToolResult.success(call.id(), name(), "Search engine: test\n" + "Query: documentation detail\n" + "Results: 1\n\n" + "1. Documentation guide\n" + "URL: " + URL);
		}
	}

	private static final class FetchTool implements Tool {

		private final boolean fail;

		private FetchTool(boolean fail) {
			this.fail = fail;
		}

		@Override
		public String name() {
			return "web_fetch";
		}

		@Override
		public String description() {
			return "Fetches one page for testing.";
		}

		@Override
		public String parametersJson() {
			return "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\"}}," + "\"required\":[\"url\"],\"additionalProperties\":false}";
		}

		@Override
		public ToolResult execute(ToolCall call) {
			Map<String, Object> args = JsonParser.parseObject(call.argumentsJson());
			assertEquals(URL, args.get("url"));
			if (fail) {
				return ToolResult.failure(call.id(), name(), "Connection timed out");
			}
			return ToolResult.success(call.id(), name(), "URL: " + URL + "\n" + "HTTP status: 200\n" + "Title: Documentation guide\n\n" + "Fetched detail: blue");
		}
	}
}