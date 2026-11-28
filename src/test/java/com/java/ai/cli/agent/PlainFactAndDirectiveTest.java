package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import com.java.ai.cli.agent.question.QuestionClassifier;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.search.WebSearchDirective;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.version.VersionProfiles;

/** Replays of the wrong answers in the 2026-11-25 19:54 run. */
class PlainFactAndDirectiveTest {

	private static String page(String folder, String name) {
		try (InputStream in = PlainFactAndDirectiveTest.class.getResourceAsStream("/" + folder + "/" + name)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	private static Agent agent(ChatModel model, Tool search, Tool fetch) {
		return new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
	}

	private static String independenceDay(String modelAnswer, List<String> fetched) {
		AtomicInteger calls = new AtomicInteger();
		ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> switch (calls.getAndIncrement()) {
		case 0 -> new ModelResponse("", List.of(new ToolCall("s1", "web_search", "{\"query\":\"India Independence day\"}")));
		case 1 -> new ModelResponse("", List.of(new ToolCall("f1", "web_fetch", "{\"url\":\"https://en.wikipedia.org/wiki/Independence_Day_(India)\"}")));
		default -> new ModelResponse(modelAnswer);
		});
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> page("research-pages", "india-independence-search.txt"));
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> {
			fetched.add(call.argumentsJson());
			return page("research-pages", "india-independence-wikipedia.txt");
		});
		return agent(model, search, fetch).chat("India Independence day. search web");
	}

	/* The real run: Wikipedia's Independence Day page fetched, then Netaji's date from the previous question. */
	@Test
	void aDateThatIsNotOnTheFetchedPageIsRejected() {
		String answer = independenceDay("25 January 1897", new ArrayList<>());
		assertFalse(answer.contains("1897"), answer);
	}

	@Test
	void aDateThatIsOnTheFetchedPageIsKept() {
		String answer = independenceDay("India's Independence Day is observed on 15 August; India became independent on 15 August 1947.", new ArrayList<>());
		assertTrue(answer.startsWith("India's Independence Day is observed on 15 August"), answer);
	}

	@Test
	void listNumberingIsNotAClaim() {
		String answer = independenceDay("1. Date: 15 August\n2. Year: 1947", new ArrayList<>());
		assertTrue(answer.contains("15 August") && answer.contains("1947"), answer);
	}

	@Test
	void plainFactQuestionsAreRecognised() {
		for (String question : List.of("India Independence day", "In which year India gained Independence", "Father of computer", "Netaji birthday", "who invented the telephone",
				"how many states in India")) {
			assertTrue(QuestionClassifier.isPlainFactQuestion(question), question);
		}
		for (String question : List.of("Java code for Prime numbers in a range with BufferedReader try with catch resources", "explain dependency injection", "hi")) {
			assertFalse(QuestionClassifier.isPlainFactQuestion(question), question);
		}
	}

	@Test
	void webSearchDirectivesAndTheirTyposAreRecognisedAndRemoved() {
		for (String text : List.of("Father of computer. web search", "India Independence day. search web", "Rust latest version. eb earch", "Emacs latest version, search the web",
				"web serach who won", "search online for it", "deep search")) {
			assertTrue(WebSearchDirective.isPresent(text), text);
		}
		for (String text : List.of("binary search in Java", "research methods", "what is a website", "we search for answers")) {
			assertFalse(WebSearchDirective.isPresent(text), text);
		}
		assertEquals("Rust latest version", WebSearchDirective.strip("Rust latest version. eb earch"));
		assertEquals("Father of computer", WebSearchDirective.strip("Father of computer. web search"));
		assertEquals("Emacs latest version", WebSearchDirective.strip("Emacs latest version, search the web"));
	}

	/* "Father of computer. web search" got no tools and the answer "Ada Lovelace" came from memory. */
	@Test
	void webSearchAtTheEndAuthorisesResearch() {
		List<Integer> toolCounts = new ArrayList<>();
		ChatModel model = new ChatModel() {

			@Override
			public ModelResponse chat(List<com.java.ai.cli.model.Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<com.java.ai.cli.model.Message> messages, List<com.java.ai.cli.model.ToolDefinition> tools) {
				toolCounts.add(tools.size());
				return new ModelResponse("Charles Babbage is called the father of the computer.");
			}

			@Override
			public com.java.ai.cli.model.ModelInfo info() {
				return new com.java.ai.cli.model.ModelInfo("ollama-local", "qwen2.5-coder:3b", "http://localhost:11434");
			}
		};
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> "Search engine: test\nQuery: q\nResults: 0\n\nNo results.");
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> "URL: https://example.com/\nHTTP status: 404\n\nNot found");
		agent(model, search, fetch).chat("Father of computer. web search");
		assertTrue(!toolCounts.isEmpty() && toolCounts.get(0) > 0, "web tools offered on the first call: " + toolCounts);
	}

	/* "Rust latest version. eb earch": the typo was searched for and a 2020 post was taken as the latest release. */
	@Test
	void aFiveYearOldAnnouncementIsNotTheLatestRelease() {
		List<String> queries = new ArrayList<>();
		AtomicInteger calls = new AtomicInteger();
		ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> calls.getAndIncrement() == 0
				? new ModelResponse("", List.of(new ToolCall("s1", "web_search", "{\"query\":\"Rust latest version. eb earch\"}")))
				: new ModelResponse("Rust 1.49.0 is the latest current release, based on the fetched source text."));
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> {
			queries.add(call.argumentsJson());
			return call.argumentsJson().contains("site:") ? "Search engine: test\nQuery: q\nResults: 0\n\nNo results." : page("version-pages", "rust-search-typo.txt");
		});
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> page("version-pages", "rust-blog-1-49-0.txt"));
		String answer = agent(model, search, fetch).chat("Rust latest version. eb earch");
		assertFalse(answer.contains("1.49.0 is the latest"), answer);
		assertTrue(queries.stream().noneMatch(query -> query.contains("eb earch")), "the typo was searched for: " + queries);
	}

	@Test
	void datedPagesOlderThanAYearAreScoped() {
		LocalDate today = LocalDate.of(2026, 11, 25);
		assertTrue(VersionProfiles.isVersionScopedUrl("https://blog.rust-lang.org/2020/12/31/Rust-1.49.0/", today));
		assertFalse(VersionProfiles.isVersionScopedUrl("https://blog.rust-lang.org/2026/11/12/Rust-1.100.0/", today));
		assertFalse(VersionProfiles.isVersionScopedUrl("https://blog.rust-lang.org/2025/12/11/Rust-1.92.0/", today), "within twelve months");
		assertTrue(VersionProfiles.isVersionScopedUrl("https://spring.io/blog/2025/06/25/spring-boot-3-5-3-available-now", today), "seventeen months");
	}

	/*
	 * Emacs, 2026-11-25 19:58: the searches returned the FSF directory ("30.2 (stable)",
	 * out of date), Wikipedia and a blog; the app refused. GNU's page lists releases newest
	 * first. The gnu.org fixture is reconstructed from that page's layout (headings
	 * "Emacs N.N" with "Released Mon D, YYYY"); replace it with a captured page.
	 */
	@Test
	void emacsIsReadFromGnuOrgAndNotFromTheFsfDirectory() {
		com.java.ai.cli.version.VersionSubject emacs = VersionProfiles.detect("Emacs latest version");
		assertTrue(emacs.is("emacs"), emacs.toString());
		var found = com.java.ai.cli.version.StructuredVersionEvidence.find(emacs, "https://www.gnu.org/software/emacs/", page("version-pages", "emacs-gnu-org-reconstructed.txt"));
		assertEquals("31.1", found.map(com.java.ai.cli.version.StructuredVersionEvidence.Finding::version).orElse(null), found.toString());
		assertTrue(com.java.ai.cli.version.StructuredVersionEvidence.find(emacs, "https://directory.fsf.org/emacs.html", page("version-pages", "emacs-fsf-directory.txt")).isEmpty(),
				"the FSF directory said 30.2 after 31.1 was out; it is not a source");
	}

	@Test
	void emacsSearchesTheOfficialPageWhenGeneralSearchesMissIt() {
		List<String> queries = new ArrayList<>();
		AtomicInteger calls = new AtomicInteger();
		ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> calls.getAndIncrement() == 0
				? new ModelResponse("", List.of(new ToolCall("s1", "web_search", "{\"query\":\"Emacs latest version\"}")))
				: new ModelResponse("Emacs 30.2 is the latest version."));
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> {
			queries.add(call.argumentsJson());
			if (call.argumentsJson().contains("site:gnu.org/software/emacs")) {
				return "Search engine: test\nQuery: q\nResults: 1\n\n1. GNU Emacs - GNU Project\nURL: https://www.gnu.org/software/emacs/";
			}
			return page("version-pages", "emacs-search.txt");
		});
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> call.argumentsJson().contains("gnu.org/software/emacs")
				? page("version-pages", "emacs-gnu-org-reconstructed.txt")
				: call.argumentsJson().contains("directory.fsf.org") ? page("version-pages", "emacs-fsf-directory.txt")
						: "URL: https://example.com/\nHTTP status: 404\n\nNot found");
		String answer = agent(model, search, fetch).chat("Emacs latest version");
		assertTrue(answer.startsWith("Emacs 31.1"), answer + "\nqueries=" + queries);
	}

	private static Tool failingSearch(List<String> queries) {
		return new Tool() {

			@Override
			public String name() {
				return "web_search";
			}

			@Override
			public String description() {
				return name();
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"],\"additionalProperties\":false}";
			}

			@Override
			public com.java.ai.cli.model.ToolResult execute(ToolCall call) {
				queries.add(call.argumentsJson());
				return com.java.ai.cli.model.ToolResult.failure(call.id(), name(), "SearXNG is unavailable");
			}
		};
	}

	/** A model that answers from "memory" with a wrong year unless the Wikipedia page is in front of it. */
	private static ChatModel independenceModel(String provider, List<Integer> toolCounts) {
		return new ChatModel() {

			@Override
			public ModelResponse chat(List<com.java.ai.cli.model.Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<com.java.ai.cli.model.Message> messages, List<com.java.ai.cli.model.ToolDefinition> tools) {
				toolCounts.add(tools.size());
				boolean sawPage = messages.stream().anyMatch(message -> message.content() != null && message.content().contains("15 August 1947"));
				return new ModelResponse(sawPage ? "India gained independence on 15 August 1947." : "India gained independence on 26 August 1947.");
			}

			@Override
			public com.java.ai.cli.model.ModelInfo info() {
				return new com.java.ai.cli.model.ModelInfo(provider, "model", "http://localhost");
			}
		};
	}

	/* "26 August 1947" from memory: the local model now researches plain facts, with SearXNG only. */
	@Test
	void plainFactsOnTheLocalModelAreSearchedWithSearxngOnly() {
		List<String> queries = new ArrayList<>();
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> {
			queries.add(call.argumentsJson());
			return page("research-pages", "india-independence-search.txt");
		});
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> page("research-pages", "india-independence-wikipedia.txt"));
		String answer = agent(independenceModel("ollama-local", new ArrayList<>()), search, fetch).chat("In which year India gained Independence");
		assertTrue(answer.contains("15 August 1947") && !answer.contains("26 August"), answer + "\nqueries=" + queries);
		assertFalse(queries.isEmpty(), "researched");
		assertTrue(queries.stream().allMatch(query -> query.contains("\"engine\":\"searxng\"") && query.contains("\"freeOnly\":true")), "free search only: " + queries);
	}

	@Test
	void whenSearxngFindsNothingTheMemoryAnswerIsLabelled() {
		List<String> queries = new ArrayList<>();
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> "URL: https://example.com/\nHTTP status: 404\n\nNot found");
		String answer = agent(independenceModel("ollama-local", new ArrayList<>()), failingSearch(queries), fetch).chat("In which year India gained Independence");
		assertTrue(answer.startsWith("Not verified: the free web search (SearXNG) found no usable page"), answer);
	}

	@Test
	void cloudModelsAnswerPlainFactsAsBefore() {
		List<String> queries = new ArrayList<>();
		List<Integer> toolCounts = new ArrayList<>();
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> "URL: https://example.com/\nHTTP status: 404\n\nNot found");
		agent(independenceModel("openai", toolCounts), failingSearch(queries), fetch).chat("In which year India gained Independence");
		assertTrue(queries.isEmpty(), "no search for a cloud model: " + queries);
	}

	@Test
	void aVerifiedPlainFactIsSavedAndReusedWithoutSearching() throws IOException {
		java.nio.file.Path directory = java.nio.file.Files.createTempDirectory("fact-cache-test");
		String previous = System.getProperty(FactCache.DIRECTORY_PROPERTY);
		System.setProperty(FactCache.DIRECTORY_PROPERTY, directory.toString());
		try {
			List<String> queries = new ArrayList<>();
			Tool search = StructuredVersionAnswerTest.tool("web_search", call -> {
				queries.add(call.argumentsJson());
				return page("research-pages", "india-independence-search.txt");
			});
			Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> page("research-pages", "india-independence-wikipedia.txt"));
			String first = agent(independenceModel("ollama-local", new ArrayList<>()), search, fetch).chat("In which year India gained Independence");
			int searchesAfterFirst = queries.size();
			assertTrue(first.contains("15 August 1947"), first);
			String second = agent(independenceModel("ollama-local", new ArrayList<>()), search, fetch).chat("in which year india gained independence?");
			assertEquals(searchesAfterFirst, queries.size(), "no new search for a saved answer");
			assertTrue(second.contains("15 August 1947") && second.contains("Saved answer"), second);
			String refreshed = agent(independenceModel("ollama-local", new ArrayList<>()), search, fetch).chat("In which year India gained Independence. search web");
			assertTrue(queries.size() > searchesAfterFirst, "\"search web\" checks again");
			assertFalse(refreshed.contains("Saved answer"), refreshed);
		} finally {
			if (previous == null) {
				System.clearProperty(FactCache.DIRECTORY_PROPERTY);
			} else {
				System.setProperty(FactCache.DIRECTORY_PROPERTY, previous);
			}
		}
	}

	@Test
	void aRejectedAnswerIsNotSaved() throws IOException {
		java.nio.file.Path directory = java.nio.file.Files.createTempDirectory("fact-cache-test");
		FactCache cache = FactCache.at(directory);
		assertTrue(cache.get("India Independence day").isEmpty());
		cache.put("India Independence day. search web", "15 August");
		assertEquals("15 August", cache.get("india independence day?").orElse(null), "one key for the same question");
	}
}
