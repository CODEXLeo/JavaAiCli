package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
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

/**
 * Replays "How far away is Voyager 1 from Earth on November 18 2026" with
 * qwen2.5-coder:3b, 2026-11-25: after a good NASA fetch the model asked for the
 * same page again until the iteration limit, and the answer ("about 16.1 billion
 * miles") never reached it, because it sits 9,272 characters into the page,
 * after the site menu.
 */
class AgentLoopStalledResearchTest {

	private static final String QUESTION = "How far away is Voyager 1 from Earth on November 18 2026";
	private static final String NASA = "https://www.nasa.gov/news-release/nasas-voyager-1-makes-history-reaching-one-light-day-from-earth/";
	/* num_ctx 8192 at about four characters per token. */
	private static final int CONTEXT_CHARACTERS = 8192 * 4;

	private static String nasaPage() throws IOException {
		try (InputStream in = AgentLoopStalledResearchTest.class.getResourceAsStream("/research-pages/voyager-nasa-light-day.txt")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	@Test
	void aModelThatKeepsRefetchingStillGetsTheAnswerPassage() throws IOException {
		String page = nasaPage();
		List<Integer> requestSizes = new ArrayList<>();
		ChatModel model = new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				int size = messages.stream().mapToInt(message -> message.content() == null ? 0 : message.content().length()).sum();
				requestSizes.add(size);
				boolean searched = messages.stream().anyMatch(message -> message.role() == MessageRole.TOOL);
				if (!tools.isEmpty()) {
					if (!searched) {
						return new ModelResponse("", List.of(new ToolCall("s1", "web_search", "{\"query\":\"" + QUESTION + "\"}")));
					}
					// The 3b model's habit: fetch the page it already has, again and again.
					return new ModelResponse("", List.of(new ToolCall("f" + requestSizes.size(), "web_fetch", "{\"url\":\"" + NASA + "\"}")));
				}
				// Ollama drops what does not fit; a prompt over the window loses the start.
				boolean fits = size <= CONTEXT_CHARACTERS;
				boolean sawAnswer = messages.stream().anyMatch(message -> message.content() != null && message.content().contains("16.1 billion miles"));
				if (fits && sawAnswer) {
					return new ModelResponse("On November 18, 2026 Voyager 1 reached one light-day from Earth, about 16.1 billion miles (25.9 billion kilometers). Source: " + NASA);
				}
				return new ModelResponse("I'm sorry, but I cannot provide the requested information at this time.");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("ollama-local", "qwen2.5-coder:3b", "http://localhost:11434");
			}
		};
		Tool search = tool("web_search", call -> "Search engine: tavily\nQuery: " + QUESTION + "\nResults: 1\n\n1. NASA’s Voyager 1 Makes History Reaching One Light-Day From Earth - NASA\nURL: " + NASA);
		Tool fetch = tool("web_fetch", call -> page);
		AgentLoop loop = new AgentLoop(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter(), 8);
		ModelResponse response = loop.run(new ArrayList<>(List.of(Message.user(QUESTION))));

		assertTrue(response.content().contains("16.1 billion miles"), response.content());
		assertTrue(requestSizes.size() <= 5, "model calls: " + requestSizes.size() + " " + requestSizes);
		assertTrue(requestSizes.stream().allMatch(size -> size <= CONTEXT_CHARACTERS), "a request overflowed the context: " + requestSizes);
	}

	private static String resource(String name) throws IOException {
		try (InputStream in = AgentLoopStalledResearchTest.class.getResourceAsStream("/research-pages/" + name)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	/*
	 * 2026-11-25 18:52, real search results and pages: recovery fetched a NOVA Facebook
	 * post (one line, no distance) first; the model's answer was rejected, EarthSky was
	 * fetched ("about 16.1 billion miles"), and the retry was rejected too.
	 */
	@Test
	void voyagerIsAnsweredFromEarthSkyAndNotFromFacebook() throws IOException {
		voyagerRun(false);
	}

	/*
	 * The grounding retry: the model first answers from memory; the retry prompt
	 * holds the EarthSky passage and must fit the local model's context.
	 */
	@Test
	void theGroundingRetryFitsTheLocalModelsContext() throws IOException {
		List<Integer> sizes = voyagerRun(true);
		assertTrue(sizes.size() >= 3, sizes.toString());
	}

	private List<Integer> voyagerRun(boolean memoryAnswerFirst) throws IOException {
		String searchResults = resource("voyager-search.txt");
		String facebook = resource("voyager-facebook-nova.txt");
		String earthSky = resource("voyager-earthsky.txt");
		List<String> fetched = new ArrayList<>();
		List<Integer> requestSizes = new ArrayList<>();
		ChatModel model = new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				int size = messages.stream().mapToInt(message -> message.content() == null ? 0 : message.content().length()).sum();
				requestSizes.add(size);
				if (requestSizes.size() == 1) {
					return new ModelResponse("", List.of(new ToolCall("s1", "web_search", "{\"query\":\"" + QUESTION + "\"}")));
				}
				boolean sawAnswer = messages.stream().anyMatch(message -> message.content() != null && message.content().contains("16.1 billion miles"));
				boolean retryPrompt = messages.get(messages.size() - 1).content().startsWith("Your previous answer made one or more current factual claims");
				if (size <= CONTEXT_CHARACTERS && sawAnswer && (!memoryAnswerFirst || retryPrompt)) {
					return new ModelResponse("On November 18, 2026, Voyager 1 was about 16.1 billion miles (25.9 billion kilometers) from Earth, one light-day.");
				}
				// What a small model says from memory when the evidence is not in view.
				return new ModelResponse("Voyager 1 is about 15.6 billion miles from Earth.");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("ollama-local", "qwen2.5-coder:3b", "http://localhost:11434");
			}
		};
		Tool search = tool("web_search", call -> searchResults);
		Tool fetch = new Tool() {

			@Override
			public String name() {
				return "web_fetch";
			}

			@Override
			public String description() {
				return name();
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\"}},\"required\":[\"url\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				String args = call.argumentsJson();
				fetched.add(args);
				if (args.contains("facebook.com")) {
					return ToolResult.success(call.id(), name(), facebook);
				}
				if (args.contains("earthsky.org")) {
					return ToolResult.success(call.id(), name(), earthSky);
				}
				// NASA SVS and CNN: unreadable here, so EarthSky is the page that answers.
				return ToolResult.failure(call.id(), name(), "Web server returned HTTP 403 for " + args);
			}
		};
		AgentLoop loop = new AgentLoop(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter(), 8);
		ModelResponse response = loop.run(new ArrayList<>(List.of(Message.user(QUESTION))));

		assertTrue(response.content().contains("16.1 billion miles"), response.content() + "\nfetched=" + fetched + "\nsizes=" + requestSizes);
		assertTrue(fetched.stream().noneMatch(url -> url.contains("facebook.com")), "a Facebook post was fetched: " + fetched);
		assertTrue(requestSizes.stream().allMatch(size -> size <= CONTEXT_CHARACTERS), "a request overflowed the context: " + requestSizes);
		return requestSizes;
	}

	private interface Body {
		String of(ToolCall call);
	}

	private static Tool tool(String name, Body body) {
		return new Tool() {

			@Override
			public String name() {
				return name;
			}

			@Override
			public String description() {
				return name;
			}

			@Override
			public String parametersJson() {
				String field = "web_fetch".equals(name) ? "url" : "query";
				return "{\"type\":\"object\",\"properties\":{\"" + field + "\":{\"type\":\"string\"}},\"required\":[\"" + field + "\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				return ToolResult.success(call.id(), name, body.of(call));
			}
		};
	}
}
