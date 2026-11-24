package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.search.SearchQueryNormalizer;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.tool.ToolDefinition;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.tool.ToolResult;

/**
 * End-to-end: the questions that ended in "couldn't verify" on 2026-11-23 with
 * qwen2.5-coder:3b, replayed against the real page content. The fake model
 * never names a version, so every answer must come from page evidence and
 * must pass the final answer guard.
 */
class StructuredVersionAnswerTest {

	private static final String FAILURE = "couldn't verify";

	@Test
	void javaIsAnsweredFromTheCurrentVersionsList() {
		String answer = run("java latest version", "JDK Release Notes", com.java.ai.cli.version.StructuredVersionEvidenceTest.JAVA_INDEX_URL,
				com.java.ai.cli.version.StructuredVersionEvidenceTest.JAVA_INDEX);
		assertTrue(answer.startsWith("Java 27 is the latest current release"), answer);
		assertFalse(answer.toLowerCase().contains(FAILURE), answer);
	}

	@Test
	void springBootIsAnsweredFromTheProjectPageHeading() {
		String answer = run("Spring Boot latest version", "Spring Boot", com.java.ai.cli.version.StructuredVersionEvidenceTest.SPRING_URL,
				com.java.ai.cli.version.StructuredVersionEvidenceTest.SPRING_PAGE);
		assertTrue(answer.startsWith("Spring Boot 4.2.0 is the latest current release"), answer);
	}

	@Test
	void springBootPageWithoutTitleLineIsStillEvidence() {
		// Real run 2026-11-24: spring.io/projects/spring-boot came back with no "Title:" line.
		// AgentLoop answered 4.2.0 from it, then the guard ignored the page and rejected the answer.
		String noTitle = com.java.ai.cli.version.StructuredVersionEvidenceTest.SPRING_PAGE.replaceAll("(?m)^Title:.*\\R", "");
		assertFalse(noTitle.contains("Title:"), "fixture must have no Title line");
		String answer = run("Spring Boot latest version", "Spring Boot", com.java.ai.cli.version.StructuredVersionEvidenceTest.SPRING_URL, noTitle);
		assertTrue(answer.startsWith("Spring Boot 4.2.0 is the latest current release"), answer);
		assertFalse(answer.toLowerCase().contains(FAILURE), answer);
	}

	/** Oracle's downloads page as fetched on 2026-11-24: two different "latest" sentences. */
	static final String ORACLE_URL = "https://www.oracle.com/java/technologies/downloads/";
	static final String ORACLE_PAGE = "URL: " + ORACLE_URL + "\nHTTP status: 200\nContent-Type: text/html\nTitle: Java Downloads | Oracle\n\n"
			+ "Java Downloads Java 27, Java 25, and earlier versions available now. "
			+ "JDK 27 is the latest release of the Java SE Platform. JDK 25 is the latest Long-Term Support (LTS) release of the Java SE Platform. "
			+ "JDK 27 JDK 25 Java 21 Java 17 Java 11 Java 8 Java 8 Enterprise Performance Pack";

	@Test
	void ltsQuestionIsAnsweredWithTheLtsNotTheNewestRelease() {
		String answer = run("latest java LTS version", "Java Downloads | Oracle", ORACLE_URL, ORACLE_PAGE);
		assertTrue(answer.startsWith("JDK 25 is the latest long-term support (LTS) release"), answer);
	}

	@Test
	void plainLatestQuestionOnTheSamePageIsStillTheNewestRelease() {
		String answer = run("java latest version", "Java Downloads | Oracle", ORACLE_URL, ORACLE_PAGE);
		assertTrue(answer.contains("JDK 27"), answer);
		assertFalse(answer.toLowerCase().contains(FAILURE), answer);
	}

	@Test
	void guardRejectsTheNewestReleasePresentedAsTheLts() {
		// Exactly what qwen2.5-coder:3b printed on 2026-11-24.
		String wrong = "The latest Long-Term Support (LTS) version of the Java SE Platform is JDK 27.";
		String guarded = ResearchAnswerGuard.guard("latest java LTS version", wrong, List.of(Message.tool(ORACLE_PAGE)));
		assertTrue(guarded.contains("couldn't verify the requested latest LTS"), guarded);
		String right = "The latest Long-Term Support (LTS) version of the Java SE Platform is JDK 25.";
		assertEquals(right, ResearchAnswerGuard.guard("latest java LTS version", right, List.of(Message.tool(ORACLE_PAGE))));
		assertEquals(right, ResearchAnswerGuard.guard("current java long term support release", right, List.of(Message.tool(ORACLE_PAGE))));
	}

	@Test
	void ltsQuestionFailsClosedWhenNoPageStatesTheLts() {
		String noLts = ORACLE_PAGE.replace("JDK 25 is the latest Long-Term Support (LTS) release of the Java SE Platform. ", "");
		String guarded = ResearchAnswerGuard.guard("latest java LTS version", "The latest LTS is JDK 27.", List.of(Message.tool(noLts)));
		assertTrue(guarded.contains("couldn't verify the requested latest LTS"), guarded);
		String answer = run("latest java LTS version", "Java Downloads | Oracle", ORACLE_URL, noLts);
		assertFalse(answer.contains("JDK 27 is the latest long-term"), answer);
		assertTrue(answer.contains("couldn't verify"), answer);
	}

	@Test
	void goAndRustAreAnsweredFromTheRealPages() {
		String go = run("go latest version", "Release History - The Go Programming Language", "https://go.dev/doc/devel/release",
				com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("go-release-history.txt"));
		assertTrue(go.startsWith("Go 1.27.4 is the latest current release"), go);
		String rust = run("rust latest version", "The Rust Release Announcements", "https://blog.rust-lang.org/releases/",
				com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("rust-releases.txt"));
		assertTrue(rust.startsWith("Rust 1.100.0 is the latest current release"), rust);
	}

	@Test
	void gccNewsArchiveDoesNotProduceAnOldVersion() {
		String answer = run("gcc latest version", "GCC news and announcements - GNU Project", "https://gcc.gnu.org/news.html",
				com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("gcc-news-archive.txt"));
		assertFalse(answer.contains("15.1 is the latest"), answer);
	}

	@Test
	void windowsIsAnsweredFromTheReleaseInformationTable() {
		String answer = run("Windows latest version", "Windows 11 - release information | Microsoft Learn",
				com.java.ai.cli.version.StructuredVersionEvidenceTest.WINDOWS_RELEASE_INFO_URL, com.java.ai.cli.version.StructuredVersionEvidenceTest.WINDOWS_RELEASE_INFO);
		assertTrue(answer.startsWith("Windows 11 version 26H2 is the latest current release"), answer);
	}

	@Test
	void evidenceIsUsedAfterTheAppFetchesThePageItself() {
		// Python on 2026-11-24: the model never called a tool, so the app searched and
		// fetched python.org/downloads itself, then handed back to the model without
		// reading the page. The 3B model's answer was rejected -> "couldn't verify".
		String url = "https://www.python.org/downloads/";
		String page = com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("python-downloads.txt");
		// First a memory answer, then (with the page in front of it) a refusal: the
		// refusal passes the in-loop check, so before the fix nothing read the page.
		java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
		ChatModel model = scriptedModel(messages -> new ModelResponse(calls.getAndIncrement() == 0 ? "Python 3.12 is the latest version."
				: "I couldn't verify the latest Python version from the fetched page."));
		Tool search = tool("web_search", call -> "Search engine: test\nQuery: Python latest version\nResults: 1\n\n1. Download Python | Python.org\nURL: " + url);
		Tool fetch = tool("web_fetch", call -> page);
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("Python latest version");
		assertTrue(answer.contains("Python 3.15.2"), answer);
		assertFalse(answer.contains("3.12"), answer);
		// The page is read as soon as the app has fetched it; the small model is not
		// given a second chance to answer (and be rejected) first.
		assertEquals(1, calls.get(), "model calls");
		assertFalse(answer.toLowerCase().contains(FAILURE), answer);
	}

	@Test
	void javaRecoverySkipsEarlyAccessPagesAndSearchesOraclesDownloadsPage() {
		// 2026-11-24 with Tavily: the only official results were jdk.java.net/28/... (JDK 28
		// Early-Access). The app fetched that page, which can never prove the latest release.
		String earlyAccess = "https://jdk.java.net/28/release-notes";
		List<String> queries = new java.util.ArrayList<>();
		List<String> fetched = new java.util.ArrayList<>();
		ChatModel model = scriptedModel(messages -> new ModelResponse("Java 21 is the latest version."));
		Tool search = tool("web_search", call -> {
			String query = call.argumentsJson();
			queries.add(query);
			String url = query.contains("oracle.com/java/technologies/downloads") ? ORACLE_URL : earlyAccess;
			return "Search engine: test\nQuery: q\nResults: 1\n\n1. Java page\nURL: " + url;
		});
		Tool fetch = tool("web_fetch", call -> {
			String url = call.argumentsJson().contains("oracle.com") ? ORACLE_URL : earlyAccess;
			fetched.add(url);
			return url.equals(ORACLE_URL) ? ORACLE_PAGE
					: "URL: " + earlyAccess + "\nHTTP status: 200\nContent-Type: text/html\nTitle: JDK 28 Early-Access Release Notes\n\nJDK 28 Early-Access Release Notes build 25";
		});
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("java latest version");
		assertFalse(fetched.contains(earlyAccess), "fetched the Early-Access page: " + fetched);
		assertTrue(answer.contains("JDK 27"), answer + "\nqueries=" + queries);
		assertFalse(answer.toLowerCase().contains(FAILURE), answer);
	}

	@Test
	void gccIsAnsweredFromTheReleaseNews() {
		String answer = run("gcc latest version", "GCC, the GNU Compiler Collection", com.java.ai.cli.version.StructuredVersionEvidenceTest.GCC_URL,
				com.java.ai.cli.version.StructuredVersionEvidenceTest.GCC_PAGE);
		assertTrue(answer.startsWith("gcc 16.2 is the latest current release"), answer);
		assertFalse(answer.toLowerCase().contains(FAILURE), answer);
	}

	@Test
	void cIsAnsweredFromTheIsoStatus() {
		String answer = run("C latest version", "ISO/IEC 9899:2024", com.java.ai.cli.version.StructuredVersionEvidenceTest.ISO_URL,
				com.java.ai.cli.version.StructuredVersionEvidenceTest.ISO_PAGE);
		assertTrue(answer.startsWith("C23 (ISO/IEC 9899:2024) is the latest current release"), answer);
		assertFalse(answer.toLowerCase().contains(FAILURE), answer);
	}

	@Test
	void windowsIsAnsweredFromTheCurrentReleaseLabel() {
		String answer = run("windows latest version", "Download Windows 11", com.java.ai.cli.version.StructuredVersionEvidenceTest.WINDOWS_URL,
				com.java.ai.cli.version.StructuredVersionEvidenceTest.WINDOWS_PAGE);
		assertTrue(answer.startsWith("Windows 11 version 26H2 is the latest current release"), answer);
	}

	@Test
	void pythonIsAnsweredFromTheDownloadButton() {
		String answer = run("python latest version", "Download Python | Python.org", com.java.ai.cli.version.StructuredVersionEvidenceTest.PYTHON_URL,
				com.java.ai.cli.version.StructuredVersionEvidenceTest.PYTHON_PAGE);
		assertTrue(answer.startsWith("Python 3.15.2 is the latest current release"), answer);
	}

	@Test
	void offTopicAnswerIsRejectedEvenIfTheSourceListContainsAVersion() {
		// Exactly what was printed on 2026-11-24: no version in the answer itself, but the
		// application's source list contains the title "How to get the Windows 11 2026 Update".
		String answer = "Windows 11 offers a multi-edition ISO file for x64 devices, which includes an ARM64 version available here. "
				+ "Windows 11 requires a 64-bit CPU and must meet system requirements before installation.\n\n" + AgentLoop.APP_SOURCES_HEADER
				+ "\n\nPages fetched and inspected (1):\n- Download Windows 11\n  URL: " + com.java.ai.cli.version.StructuredVersionEvidenceTest.WINDOWS_URL
				+ "\n\nDistinct search results returned (2):\n1 also listed above as fetched page(s)\nOther returned results not fetched:\n- How to get the Windows 11 2026 Update"
				+ "\n  URL: https://blogs.windows.com/windowsexperience/2026/09/29/how-to-get-windows-11-2026-update/";
		String guarded = ResearchAnswerGuard.guard("windows latest version", answer, List.of(Message.tool(com.java.ai.cli.version.StructuredVersionEvidenceTest.WINDOWS_PAGE)));
		assertTrue(guarded.contains("couldn't verify the requested latest/current version"), guarded);
	}

	@Test
	void verifiedAnswerKeepsItsSourceList() {
		String answer = "Python 3.15.2 is the latest current release.\n\n" + AgentLoop.APP_SOURCES_HEADER + "\n\nPages fetched and inspected (1):\n- Download Python\n  URL: "
				+ com.java.ai.cli.version.StructuredVersionEvidenceTest.PYTHON_URL;
		String guarded = ResearchAnswerGuard.guard("python latest version", answer, List.of(Message.tool(com.java.ai.cli.version.StructuredVersionEvidenceTest.PYTHON_PAGE)));
		assertEquals(answer, guarded);
	}

	@Test
	void guardRejectsAnOlderVersionFromTheSameList() {
		String page = com.java.ai.cli.version.StructuredVersionEvidenceTest.JAVA_INDEX;
		String guarded = ResearchAnswerGuard.guard("java latest version", "JDK 25 is the latest release.", List.of(Message.tool(page)));
		assertTrue(guarded.contains("couldn't verify the requested latest/current version"), "25 is listed but 27 is the highest current version: " + guarded);
		String gccGuarded = ResearchAnswerGuard.guard("gcc latest version", "GCC 13.5 is the latest release.",
				List.of(Message.tool(com.java.ai.cli.version.StructuredVersionEvidenceTest.GCC_PAGE)));
		assertTrue(gccGuarded.contains("couldn't verify the requested latest/current version"), gccGuarded);
	}

	@Test
	void searchOperatorsSurviveQueryCleanup() {
		assertEquals("site:jdk.java.net current JDK feature release", SearchQueryNormalizer.normalize("site:jdk.java.net current JDK feature release"));
		assertEquals("site:python.org/downloads latest Python release", SearchQueryNormalizer.normalize("site:python.org/downloads latest Python release."));
		assertTrue(SearchQueryNormalizer.normalize("please find java 25 notes, thanks").startsWith("java 25"), SearchQueryNormalizer.normalize("please find java 25 notes, thanks"));
	}

	// ------------------------------------------------------------- harness

	private static String run(String question, String title, String url, String pageContent) {
		ChatModel model = scriptedModel(messages -> {
			boolean searched = messages.stream().anyMatch(m -> m.content() != null && m.content().contains("Search engine:"));
			boolean fetched = messages.stream().anyMatch(m -> m.content() != null && m.content().contains("HTTP status:"));
			if (!searched) {
				return new ModelResponse("", List.of(new ToolCall("s1", "web_search", "{\"query\":\"" + question + "\"}")));
			}
			if (!fetched) {
				return new ModelResponse("", List.of(new ToolCall("f1", "web_fetch", "{\"url\":\"" + url + "\"}")));
			}
			// A small model that cannot read the answer off the page.
			return new ModelResponse("I could not find the latest version on the page.");
		});
		Tool search = tool("web_search", call -> "Search engine: test\nQuery: " + question + "\nResults: 1\n\n1. " + title + "\nURL: " + url);
		Tool fetch = tool("web_fetch", call -> pageContent);
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		return agent.chat(question);
	}

	private static ChatModel scriptedModel(Function<List<Message>, ModelResponse> script) {
		return new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				return script.apply(messages);
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("ollama-local", "qwen2.5-coder:3b", "http://localhost:11434");
			}
		};
	}

	private static Tool tool(String name, Function<ToolCall, String> body) {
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
				return "web_search".equals(name) ? "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"],\"additionalProperties\":false}"
						: "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\"}},\"required\":[\"url\"],\"additionalProperties\":false}";
			}

			@Override
			public ToolResult execute(ToolCall call) {
				JsonParser.parseObject(call.argumentsJson());
				return ToolResult.success(call.id(), name, body.apply(call));
			}
		};
	}
}
