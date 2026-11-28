package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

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
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.model.ToolDefinition;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.model.ToolResult;

/**
 * Regression tests for deterministic research enforcement. These tests
 * deliberately make the model try to answer without using tools first.
 */
class AgentLoopCurrentVersionResearchTest {

	private static final String JAVA_DOC_URL = "https://www.oracle.com/java/technologies/downloads/";
	private static final String PYTHON_DOWNLOADS_URL = "https://www.python.org/downloads/";

	@Test
	void latestCVersionUsesGenericResearchWithoutProductSpecificAllowlist() {
		ChatModel model = new ChatModel() {

			int calls;

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				calls++;
				if (calls == 1)
					return new ModelResponse("The latest C version is C17.");
				assertTrue(messages.stream().anyMatch(m -> m.role() == com.java.ai.cli.model.MessageRole.TOOL && m.content().contains("C23 is the latest published C language standard revision")));
				return new ModelResponse("C23 is the latest published C language standard revision.");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "generic-current-version", "test://model");
			}
		};
		Tool search = new Tool() {

			@Override
			public String name() {
				return "web_search";
			}

			@Override
			public String description() {
				return "Searches for a C language standard source.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				return ToolResult.success(call.id(), name(), "Search engine: test\nQuery: latest C standard version\nResults: 1\n\n1. C23 standard\nURL: https://www.open-std.org/jtc1/sc22/wg14/");
			}
		};
		Tool fetch = new Tool() {

			@Override
			public String name() {
				return "web_fetch";
			}

			@Override
			public String description() {
				return "Fetches a searched C standard source.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\"}},\"required\":[\"url\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				Map<String, Object> args = JsonParser.parseObject(call.argumentsJson());
				assertEquals("https://www.open-std.org/jtc1/sc22/wg14/", args.get("url"));
				return ToolResult.success(call.id(), name(),
						"URL: https://www.open-std.org/jtc1/sc22/wg14/\nHTTP status: 200\nContent-Type: text/html; charset=utf-8\nTitle: C23 standard\n\nC23 is the latest published C language standard revision. The C programming language standard defines syntax, semantics, and library requirements for conforming implementations. The latest revision supersedes the earlier C17 standard for current language-standard references.");
			}
		};
		AgentLoop loop = new AgentLoop(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter(), 6);
		ModelResponse response = loop.run(new ArrayList<>(List.of(Message.user("latest C version"))));
		assertTrue(response.content().contains("C23"));
		assertTrue(response.content().contains("https://www.open-std.org/jtc1/sc22/wg14/"));
		assertFalse(response.content().contains("C17"));
	}

	@Test
	void rejectsUnrelatedFetchedVersionPageAndContinuesResearch() {
		String pythonUrl = "https://www.python.org/downloads/";
		String cStandardUrl = "https://www.open-std.org/jtc1/sc22/wg14/";
		ChatModel model = new ChatModel() {

			int calls;

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				calls++;
				if (calls == 1) {
					return new ModelResponse("The latest C release is v1.85.0-pre1.");
				}
				assertTrue(messages.stream().anyMatch(m -> m.role() == com.java.ai.cli.model.MessageRole.TOOL && m.content().contains("C23 is the latest published C language standard revision")),
						"The agent should fetch a relevant C standard page after rejecting the unrelated Python downloads page.");
				return new ModelResponse("C23 is the latest published C language standard revision.");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "reject-irrelevant-version-source", "test://model");
			}
		};
		AtomicInteger searchCalls = new AtomicInteger();
		List<String> cQueries = new ArrayList<>();
		Tool search = new Tool() {

			@Override
			public String name() {
				return "web_search";
			}

			@Override
			public String description() {
				return "Searches for release sources.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				int attempt = searchCalls.incrementAndGet();
				cQueries.add(call.argumentsJson());
				if (attempt == 1) {
					return ToolResult.success(call.id(), name(), "Search engine: test\nQuery: C latest release\nResults: 1\n\n1. Download Python | Python.org\nURL: " + pythonUrl);
				}
				return ToolResult.success(call.id(), name(), "Search engine: test\nQuery: C language standard latest revision\nResults: 1\n\n1. C23 standard\nURL: " + cStandardUrl);
			}
		};
		Tool fetch = new Tool() {

			@Override
			public String name() {
				return "web_fetch";
			}

			@Override
			public String description() {
				return "Fetches a searched source.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\"}},\"required\":[\"url\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				String url = String.valueOf(JsonParser.parseObject(call.argumentsJson()).get("url"));
				if (pythonUrl.equals(url)) {
					return ToolResult.success(call.id(), name(), "URL: " + pythonUrl
							+ "\nHTTP status: 200\nTitle: Download Python | Python.org\n\nLatest Python 3 Release Python 3.15.0. Download the latest version for Windows, macOS, and Linux.");
				}
				assertEquals(cStandardUrl, url);
				return ToolResult.success(call.id(), name(), "URL: " + cStandardUrl
						+ "\nHTTP status: 200\nTitle: C23 standard\n\nC23 is the latest published C language standard revision. The C programming language standard defines syntax and semantics. The latest revision supersedes C17.");
			}
		};
		AgentLoop loop = new AgentLoop(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter(), 8);
		ModelResponse response = loop.run(new ArrayList<>(List.of(Message.user("latest C version"))));
		assertTrue(response.content().contains("C23"));
		assertFalse(response.content().contains("v1.85.0-pre1"));
		assertFalse(response.content().contains("Python 3.15.0"));
		// The irrelevant fetch permits the remaining search, which (since 2026-11-24) goes to iso.org,
		// where the current ISO/IEC 9899 edition is listed. open-std.org does not state the current
		// edition, so one more search looks for independent reports.
		assertEquals(3, searchCalls.get(), "An irrelevant fetch should permit the remaining research search: " + cQueries);
		assertTrue(cQueries.stream().anyMatch(query -> query.contains("site:iso.org")), cQueries.toString());
	}

	@Test
	void factualRefusalAboutAnUnfamiliarEntityTriggersSearchAndGroundedSynthesis() {
		String url = "https://qwen.ai/";
		AtomicInteger searches = new AtomicInteger();
		AtomicInteger fetches = new AtomicInteger();
		ChatModel model = new ChatModel() {

			int calls;

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				calls++;
				if (calls == 1)
					return new ModelResponse("I am not able to answer questions about specific AI models like Qwen.");
				assertTrue(messages.stream().anyMatch(m -> m.role() == com.java.ai.cli.model.MessageRole.TOOL && m.content().contains("developed by Alibaba's Qwen team")));
				return new ModelResponse("Qwen was developed by Alibaba's Qwen team. Source: " + url);
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "factual-refusal-recovery", "test://model");
			}
		};
		Tool search = new Tool() {

			@Override
			public String name() {
				return "web_search";
			}

			@Override
			public String description() {
				return "Searches for facts about the requested entity.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				searches.incrementAndGet();
				return ToolResult.success(call.id(), name(), "Search engine: test\nQuery: who created Qwen\nResults: 1\n\n1. Qwen - Alibaba Cloud\nURL: " + url);
			}
		};
		Tool fetch = new Tool() {

			@Override
			public String name() {
				return "web_fetch";
			}

			@Override
			public String description() {
				return "Fetches a searched factual source.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\"}},\"required\":[\"url\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				fetches.incrementAndGet();
				return ToolResult.success(call.id(), name(),
						"URL: " + url + "\nHTTP status: 200\nTitle: Qwen - Alibaba Cloud\n\nQwen is a family of large language models developed by Alibaba's Qwen team.");
			}
		};
		AgentLoop loop = new AgentLoop(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter(), 8);
		ModelResponse response = loop.run(new ArrayList<>(List.of(Message.user("Who created Qwen?"))));
		assertTrue(response.content().contains("developed by Alibaba's Qwen team"));
		assertTrue(response.content().contains(url));
		assertEquals(1, searches.get());
		assertEquals(1, fetches.get());
	}

	@Test
	void latestJavaVersionRejectsMemoryOnlyAnswerAndSearchesThenFetchesOfficialPage() {
		ScriptedResearchModel model = new ScriptedResearchModel();
		ToolRegistry registry = new ToolRegistry(List.of(new SearchTool(), new FetchTool()));
		AgentLoop loop = new AgentLoop(model, registry, new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter(), 6);
		List<Message> history = new ArrayList<>(List.of(Message.user("Deep search web for latest Java version as of today")));
		ModelResponse response = loop.run(history);
		assertTrue(response.content().startsWith("JDK 27 is the latest current release") && response.content().contains("The latest LTS release is JDK 25."), response.content());
		assertTrue(response.content().contains(JAVA_DOC_URL), "The application should append the successfully fetched source URL.");
		/*
		 * Changed 2026-11-24. The application searches and fetches by itself after the
		 * model's memory-only answer, then answers from the fetched official page
		 * directly. It no longer hands the page back to the model first: on the real
		 * Python run that hand-back let qwen2.5-coder:3b answer wrongly and the turn
		 * ended in "couldn't verify" although the page stated the version. So the
		 * model is asked once (its rejected memory answer), not twice.
		 */
		assertEquals(1, model.calls, "The fetched official page answers directly; the model is not asked to re-synthesize it.");
	}

	@Test
	void repeatedUnsupportedJavaVersionAnswerFallsBackToExtractedOfficialEvidence() {
		ChatModel model = new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				return new ModelResponse("The latest stable Java version is Java 19.");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "repeated-bad-version", "test://model");
			}
		};
		ToolRegistry registry = new ToolRegistry(List.of(new SearchTool(), new FetchTool()));
		AgentLoop loop = new AgentLoop(model, registry, new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter(), 6);
		ModelResponse response = loop.run(new ArrayList<>(List.of(Message.user("latest Java version"))));
		assertTrue(response.content().contains("JDK 27"), "Use the explicit latest-release claim from the fetched official page.");
		assertTrue(response.content().contains("JDK 25"), "Preserve the distinct LTS release claim.");
		assertTrue(response.content().contains(JAVA_DOC_URL), "Include the exact source URL.");
		assertTrue(!response.content().contains("Java 19"), "Never return the unsupported model claim.");
	}

	@Test
	void failedSearchesAfterPrematureFinalReturnHonestLimitation() {
		AtomicInteger searchExecutions = new AtomicInteger();
		Tool failingSearch = new Tool() {

			@Override
			public String name() {
				return "web_search";
			}

			@Override
			public String description() {
				return "Simulates an unavailable search provider.";
			}

			@Override
			public String parametersJson() {
				return """
						{"type":"object","properties":{"query":{"type":"string"}},"required":["query"],"additionalProperties":false}
						""";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				searchExecutions.incrementAndGet();
				return ToolResult.failure(call.id(), name(), "All configured search engines failed.");
			}
		};
		ChatModel model = new ChatModel() {

			int calls;

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				calls++;
				return new ModelResponse("The latest stable Java version is Java 19.");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "failed-research", "test://model");
			}
		};
		ToolRegistry registry = new ToolRegistry(List.of(failingSearch, new FetchTool()));
		AgentLoop loop = new AgentLoop(model, registry, new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter(), 4);
		ModelResponse response = loop.run(new ArrayList<>(List.of(Message.user("latest Java version"))));
		assertEquals(2, searchExecutions.get(), "The application should use its remaining search budget after the first provider failure.");
		assertTrue(response.content().contains("Research status: The web search could not be completed successfully"));
		assertTrue(!response.content().contains("Java 19"), "The unverified model answer must not be returned as the final answer.");
	}

	@Test
	void emptyJsonFinalIsNotReturnedAsTheAnswer() {
		ChatModel model = new ChatModel() {

			int calls;

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				calls++;
				return new ModelResponse("{}");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "empty-final", "test://model");
			}
		};
		AgentLoop loop = new AgentLoop(model, new ToolRegistry(), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter(), 3);
		ModelResponse response = loop.run(new ArrayList<>(List.of(Message.user("What is a Java record?"))));
		assertTrue(response.content().contains("couldn't produce a usable answer"));
	}

	@Test
	void explicitKnowledgeGapTriggersGenericSearchAndFetchWithoutProductSpecificRules() {
		AtomicInteger searches = new AtomicInteger();
		AtomicInteger fetches = new AtomicInteger();
		String documentationUrl = "https://example.com/docs/widget-foo-mode";
		Tool genericSearch = new Tool() {

			@Override
			public String name() {
				return "web_search";
			}

			@Override
			public String description() {
				return "Search the web for relevant evidence.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				searches.incrementAndGet();
				return ToolResult.success(call.id(), name(), "Query: widget fooMode API\nResults: 1\n\n1. Widget API documentation\nURL: " + documentationUrl);
			}
		};
		Tool genericFetch = new Tool() {

			@Override
			public String name() {
				return "web_fetch";
			}

			@Override
			public String description() {
				return "Fetch a web page.";
			}

			@Override
			public String parametersJson() {
				return "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\"}},\"required\":[\"url\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				fetches.incrementAndGet();
				return ToolResult.success(call.id(), name(),
						"URL: " + documentationUrl + "\nHTTP status: 200\nTitle: Widget API documentation\n\nThe fooMode option enables compatibility behavior for legacy widgets.");
			}
		};
		ChatModel model = new ChatModel() {

			int calls;

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				calls++;
				if (calls == 1)
					return new ModelResponse("I'm not sure what the fooMode option does, and I don't have enough information to answer reliably.");
				assertTrue(messages.stream().anyMatch(m -> m.role() == com.java.ai.cli.model.MessageRole.TOOL && m.content().contains("fooMode option enables compatibility behavior")),
						"The model must receive fetched evidence before synthesizing its answer.");
				return new ModelResponse("The fetched documentation says fooMode enables compatibility behavior for legacy widgets. Source: " + documentationUrl);
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "knowledge-gap-research", "test://model");
			}
		};
		AgentLoop loop = new AgentLoop(model, new ToolRegistry(List.of(genericSearch, genericFetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter(), 5);
		ModelResponse response = loop.run(new ArrayList<>(List.of(Message.user("What does the obscure Widget API fooMode option do?"))));
		assertEquals(1, searches.get(), "A knowledge-gap answer should trigger one generic search.");
		assertEquals(1, fetches.get(), "The application should fetch the exact search-result URL.");
		assertTrue(response.content().contains("compatibility behavior for legacy widgets"));
	}

	@Test
	void latestPythonVersionUsesFetchedOfficialDownloadsEvidenceWhenModelHallucinates() {
		ChatModel model = new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				return new ModelResponse("The latest Python version is Python 3.8.0.");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "python-version-research", "test://model");
			}
		};
		ToolRegistry registry = new ToolRegistry(List.of(new PythonSearchTool(), new PythonFetchTool()));
		AgentLoop loop = new AgentLoop(model, registry, new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter(), 6);
		ModelResponse response = loop.run(new ArrayList<>(List.of(Message.user("latest python version"))));
		assertTrue(response.content().contains("Python 3.15.0"), "Use the latest-version claim in the fetched official Python downloads page.");
		assertTrue(response.content().contains(PYTHON_DOWNLOADS_URL), "Include the exact official source URL.");
		assertTrue(!response.content().contains("Python 3.8.0"), "Never return the unsupported model claim.");
	}

	private static final class ScriptedResearchModel implements ChatModel {

		int calls;
		boolean sawSearchResult;
		boolean sawFetchedOfficialPage;

		@Override
		public ModelResponse chat(List<Message> messages) {
			return chat(messages, List.of());
		}

		@Override
		public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
			calls++;
			sawSearchResult |= messages.stream().anyMatch(m -> m.role() == com.java.ai.cli.model.MessageRole.TOOL && m.content().contains(JAVA_DOC_URL) && m.content().contains("Results: 1"));
			sawFetchedOfficialPage |= messages.stream()
					.anyMatch(m -> m.role() == com.java.ai.cli.model.MessageRole.TOOL && m.content().contains("JDK 27 is the latest release") && m.content().contains("JDK 25"));
			if (calls == 1) {
				return new ModelResponse("The latest stable Java version is Java 19.");
			}
			assertTrue(sawSearchResult, "A search must execute even when the model returns a final answer first.");
			assertTrue(sawFetchedOfficialPage, "A source page must be fetched before synthesis.");
			return new ModelResponse("Oracle's official downloads page identifies JDK 27 as the latest release and JDK 25 as the latest LTS release.");
		}

		@Override
		public ModelInfo info() {
			return new ModelInfo("test", "current-version-research", "test://model");
		}
	}

	private static final class SearchTool implements Tool {

		@Override
		public String name() {
			return "web_search";
		}

		@Override
		public String description() {
			return "Searches for official Java release documentation.";
		}

		@Override
		public String parametersJson() {
			return "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"],\"additionalProperties\":false}";
		}

		@Override
		public ToolResult execute(ToolCall call) {
			return ToolResult.success(call.id(), name(),
					"Search engine: test\n" + "Query: latest Java SE JDK release official Oracle\n" + "Results: 1\n\n" + "1. Java Downloads | Oracle\n" + "URL: " + JAVA_DOC_URL);
		}
	}

	private static final class PythonSearchTool implements Tool {

		@Override
		public String name() {
			return "web_search";
		}

		@Override
		public String description() {
			return "Searches for the official Python downloads page.";
		}

		@Override
		public String parametersJson() {
			return "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"],\"additionalProperties\":false}";
		}

		@Override
		public ToolResult execute(ToolCall call) {
			return ToolResult.success(call.id(), name(), "Search engine: test\nQuery: latest Python release official\nResults: 1\n\n1. Download Python | Python.org\nURL: " + PYTHON_DOWNLOADS_URL);
		}
	}

	private static final class PythonFetchTool implements Tool {

		@Override
		public String name() {
			return "web_fetch";
		}

		@Override
		public String description() {
			return "Fetches the official Python downloads page.";
		}

		@Override
		public String parametersJson() {
			return "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\"}},\"required\":[\"url\"],\"additionalProperties\":false}";
		}

		@Override
		public ToolResult execute(ToolCall call) {
			Map<String, Object> args = JsonParser.parseObject(call.argumentsJson());
			assertEquals(PYTHON_DOWNLOADS_URL, args.get("url"));
			return ToolResult.success(call.id(), name(), "URL: " + PYTHON_DOWNLOADS_URL
					+ "\nHTTP status: 200\nContent-Type: text/html; charset=utf-8\nTitle: Download Python | Python.org\n\nLatest Python 3 Release Python 3.15.0. Download the latest version for Windows, macOS, and Linux. The official Python downloads page lists installers, release notes, and source archives for supported platforms.");
		}
	}

	private static final class FetchTool implements Tool {

		@Override
		public String name() {
			return "web_fetch";
		}

		@Override
		public String description() {
			return "Fetches a URL returned by search.";
		}

		@Override
		public String parametersJson() {
			return "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\"}},\"required\":[\"url\"],\"additionalProperties\":false}";
		}

		@Override
		public ToolResult execute(ToolCall call) {
			Map<String, Object> args = JsonParser.parseObject(call.argumentsJson());
			assertEquals(JAVA_DOC_URL, args.get("url"));
			return ToolResult.success(call.id(), name(), "URL: " + JAVA_DOC_URL + "\n" + "HTTP status: 200\n" + "Title: Java Downloads | Oracle\n\n"
					+ "JDK 27 is the latest release of the Java SE Platform.\n" + "JDK 25 is the latest Long-Term Support (LTS) release.");
		}
	}
}