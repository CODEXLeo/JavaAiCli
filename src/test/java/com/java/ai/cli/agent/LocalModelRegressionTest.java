package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import com.java.ai.cli.agent.evidence.ClaimVerifier;
import com.java.ai.cli.agent.answer.EventResults;
import com.java.ai.cli.agent.answer.SourceCitations;
import com.java.ai.cli.agent.evidence.SourceRanking;
import com.java.ai.cli.agent.question.QuestionClassifier;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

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

/**
 * Reproduces the failures observed with ollama-local / qwen2.5-coder:3b on
 * 2026-11-23 (manual routing):
 * <ol>
 * <li>"python latets version" answered from memory with a fabricated source
 * list;</li>
 * <li>"java latest version" answered "JDK 24.0.2" from a JDK-24-only release
 * notes page;</li>
 * <li>"fifa 2026 winner" refused although FIFA's final report was fetched.</li>
 * </ol>
 */
class LocalModelRegressionTest {

	// ---------------------------------------------------------------- typos

	@Test
	void correctsMisspelledResearchIntentWords() {
		assertEquals("python latest version", IntentTypoCorrector.correct("python latets version"));
		assertEquals("C latest version", IntentTypoCorrector.correct("C latst verison"));
		assertEquals("spring boot current relase".replace("relase", "release"), IntentTypoCorrector.correct("spring boot curent relase"));
		assertEquals("Latest Java", IntentTypoCorrector.correct("Lastest Java"));
		// 2026-11-25: "winer" skipped research and the model answered from 2023 memory.
		assertEquals("Fifa 2026 worldcup winner", IntentTypoCorrector.correct("Fifa 2026 worldcup winer"));
		assertTrue(QuestionClassifier.isCurrentEventQuestion(IntentTypoCorrector.correct("Fifa 2026 worldcup winer")));
	}

	@Test
	void doesNotRewriteRealWordsOrProductNames() {
		assertEquals("latent space models", IntentTypoCorrector.correct("latent space models"));
		assertEquals("stale cache in python", IntentTypoCorrector.correct("stale cache in python"));
		assertEquals("currency converter", IntentTypoCorrector.correct("currency converter"));
		assertEquals("winter tyres and a winger", IntentTypoCorrector.correct("winter tyres and a winger"));
		assertEquals("qwen2.5-coder vs llama", IntentTypoCorrector.correct("qwen2.5-coder vs llama"));
	}

	// ------------------------------------------------- fabricated provenance

	@Test
	void previousAnswerFooterIsNotSentBackToTheModel() {
		String previous = "JDK 27 is current.\n\n" + SourceCitations.APP_SOURCES_HEADER + "\n\nPages fetched and inspected (1):\n- X\n  URL: https://example.org/";
		assertEquals("JDK 27 is current.", SourceCitations.stripApplicationFooter(previous));
		assertTrue(SourceCitations.hasFabricatedProvenance(previous));
		assertFalse(SourceCitations.hasFabricatedProvenance("Python 3.14 is the latest."));
	}

	@Test
	void typoQuestionWithFabricatedSourcesTriggersRealResearch() {
		AtomicInteger searches = new AtomicInteger();
		List<List<Message>> seenByModel = new ArrayList<>();
		ChatModel model = scriptedModel(messages -> {
			seenByModel.add(messages);
			boolean hasTool = messages.stream().anyMatch(m -> m.role() == MessageRole.TOOL);
			if (!hasTool) {
				// What qwen2.5-coder:3b actually produced: a stale answer plus a copied footer.
				return new ModelResponse("The latest version of Python is **Python 3.13.3**, which was released on October 30, 2023.\n\n" + SourceCitations.APP_SOURCES_HEADER
						+ "\n\nPages fetched and inspected (2):\n- Python 3.13.3 release notes\n  URL: https://docs.python.org/3/whatsnew/3.13.3.html");
			}
			return new ModelResponse("The latest Python release identified by the official Python downloads page is Python 3.15.1.");
		});
		Tool search = tool("web_search", call -> {
			searches.incrementAndGet();
			return "Search engine: test\nQuery: python latest version\nResults: 1\n\n1. Download Python\nURL: https://www.python.org/downloads/";
		});
		Tool fetch = tool("web_fetch", call -> "URL: https://www.python.org/downloads/\nHTTP status: 200\nContent-Type: text/html\nTitle: Download Python | Python.org\n\n"
				+ "Download the latest version for Windows: Python 3.15.1. Looking for a specific release? Python releases by version number are listed below. Active Python releases and their support status.");
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		// Earlier turn leaves an application footer in history (as in the real session).
		String answer = agent.chat("python latets version");
		assertTrue(searches.get() >= 1, "The misspelled current-version question must trigger web research.");
		assertTrue(answer.contains("3.15.1"), answer);
		assertFalse(answer.contains("3.13.3"), answer);
		assertFalse(answer.contains("docs.python.org/3/whatsnew/3.13.3"), answer);
		assertEquals("python latest version", agent.conversationHistory().getFirst().content());
	}

	// ----------------------------------------------------------------- Java

	@Test
	void versionScopedJavaUrlsAreRecognized() {
		assertTrue(SourceRanking.isVersionScopedJavaUrl("https://www.oracle.com/java/technologies/javase/24all-relnotes.html"));
		assertTrue(SourceRanking.isVersionScopedJavaUrl("https://www.oracle.com/java/technologies/javase/24-0-2-relnotes.html"));
		assertTrue(SourceRanking.isVersionScopedJavaUrl("https://jdk.java.net/24/"));
		assertTrue(SourceRanking.isVersionScopedJavaUrl("https://docs.oracle.com/en/java/javase/24/"));
		assertTrue(SourceRanking.isVersionScopedJavaUrl("https://openjdk.org/projects/jdk/24/"));
		assertFalse(SourceRanking.isVersionScopedJavaUrl("https://www.oracle.com/java/technologies/javase/jdk-relnotes-index.html"));
		assertFalse(SourceRanking.isVersionScopedJavaUrl("https://www.oracle.com/java/technologies/downloads/"));
		assertFalse(SourceRanking.isVersionScopedJavaUrl("https://jdk.java.net/"));
		assertEquals(1, ClaimVerifier.compareVersions("27", "24.0.2"));
		assertEquals(-1, ClaimVerifier.compareVersions("25.0.1", "25.0.10"));
	}

	@Test
	void javaAnswerIsNotTakenFromAFeatureLineOnlyReleaseNotesPage() {
		String scopedUrl = "https://www.oracle.com/java/technologies/javase/24all-relnotes.html";
		String indexUrl = "https://www.oracle.com/java/technologies/javase/jdk-relnotes-index.html";
		AtomicInteger fetches = new AtomicInteger();
		ChatModel model = scriptedModel(messages -> {
			boolean hasTool = messages.stream().anyMatch(m -> m.role() == MessageRole.TOOL);
			if (!hasTool) {
				// The 3B model emits a fetch for the JDK 24 page (as in the log).
				return new ModelResponse("", List.of(new ToolCall("s1", "web_search", "{\"query\":\"java latest version\"}")));
			}
			boolean fetched = messages.stream().anyMatch(m -> m.role() == MessageRole.TOOL && m.content().contains("HTTP status:"));
			if (!fetched) {
				return new ModelResponse("", List.of(new ToolCall("f1", "web_fetch", "{\"url\":\"" + scopedUrl + "\"}")));
			}
			return new ModelResponse("JDK 24.0.2 is the latest release.");
		});
		Tool search = tool("web_search", call -> "Search engine: test\nQuery: java latest version\nResults: 2\n\n1. Consolidated JDK 24 Release Notes\nURL: " + scopedUrl
				+ "\n\n2. JDK Release Notes\nURL: " + indexUrl);
		Tool fetch = tool("web_fetch", call -> {
			fetches.incrementAndGet();
			String url = (String) JsonParser.parseObject(call.argumentsJson()).get("url");
			if (url.equals(scopedUrl)) {
				return "URL: " + scopedUrl + "\nHTTP status: 200\nContent-Type: text/html\nTitle: Consolidated JDK 24 Release Notes\n\n"
						+ "JDK 24.0.2 is the latest release of the JDK 24 line. This page contains all release notes for JDK 24 update releases, including security fixes and known issues for the Java SE 24 platform.";
			}
			return "URL: " + indexUrl + "\nHTTP status: 200\nContent-Type: text/html\nTitle: JDK Release Notes\n\n"
					+ "JDK 27 is the current feature release of the Java SE Platform. JDK 25 is the latest Long-Term Support (LTS) release. Release notes for every JDK version are listed below with their update releases.";
		});
		AgentLoop loop = new AgentLoop(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter(), 8);
		ModelResponse response = loop.run(new ArrayList<>(List.of(Message.user("java latest version"))));
		assertTrue(response.content().contains("JDK 27"), response.content());
		assertFalse(response.content().contains("24.0.2"), response.content());
		assertTrue(response.content().contains(indexUrl), response.content());
		assertEquals(2, fetches.get());
	}

	// ----------------------------------------------------------------- FIFA

	@Test
	void extractsWinnerFromFifaBrandedTwoDigitYear() {
		String page = "URL: https://www.fifa.com/en/tournaments/mens/worldcup/canadamexicousa2026/articles/spain-argentina-final-report-highlights\nHTTP status: 200\nTitle: Final report\n\n"
				+ "Spain beat Argentina 2-1 in the FIFA World Cup 26™ final at New York New Jersey Stadium to claim their second world title.";
		assertEquals("Spain", EventResults.extractFifaWorldCupWinner("2026",
				"https://www.fifa.com/en/tournaments/mens/worldcup/canadamexicousa2026/articles/spain-argentina-final-report-highlights", page));
		assertEquals("Spain", EventResults.extractFifaWorldCupWinner("2026", "https://www.fifa.com/x", "Spain are world champions! The FIFA World Cup 2026 final ended 2-1."));
		assertNull(EventResults.extractFifaWorldCupWinner("2026", "https://www.fifa.com/x", "The FIFA World Cup 2026 will be hosted by Canada, Mexico and the USA."));
		assertNull(EventResults.extractFifaWorldCupWinner("2026", "https://www.fifa.com/x", "Argentina won the 2022 FIFA World Cup in Qatar."));
	}

	@Test
	void fifaQuestionIsAnsweredFromFetchedFinalReport() {
		String url = "https://www.fifa.com/en/tournaments/mens/worldcup/canadamexicousa2026/articles/spain-argentina-final-report-highlights";
		ChatModel model = scriptedModel(messages -> new ModelResponse("I couldn't verify the winner."));
		Tool search = tool("web_search", call -> "Search engine: test\nQuery: FIFA World Cup 2026 winner\nResults: 1\n\n1. Spain v Argentina | Final report\nURL: " + url);
		Tool fetch = tool("web_fetch", call -> "URL: " + url + "\nHTTP status: 200\nContent-Type: text/html\nTitle: Spain v Argentina | Final | FIFA World Cup 26™\n\n"
				+ "Spain beat Argentina 2-1 in the FIFA World Cup 26™ final to lift the trophy for the second time. Match report, highlights and reaction from the final in New Jersey.");
		AgentLoop loop = new AgentLoop(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter(), 8);
		ModelResponse response = loop.run(new ArrayList<>(List.of(Message.user("fifa 2026 winner"))));
		assertTrue(response.content().startsWith("Spain won the 2026 FIFA World Cup"), response.content());
		assertTrue(response.content().contains(url), response.content());
	}

	// ----------------------------------------------------------- Spring Boot

	@Test
	void springBootProjectPageCurrentGaBadgeIsAccepted() {
		String url = "https://spring.io/projects/spring-boot";
		ChatModel model = scriptedModel(messages -> new ModelResponse("Spring Boot is a framework."));
		Tool search = tool("web_search", call -> "Search engine: test\nQuery: Spring Boot latest version\nResults: 1\n\n1. Spring Boot\nURL: " + url);
		Tool fetch = tool("web_fetch", call -> "URL: " + url + "\nHTTP status: 200\nContent-Type: text/html\nTitle: Spring Boot\n\n"
				+ "Spring Boot makes it easy to create stand-alone, production-grade Spring based Applications that you can just run.\n4.1.0\nCURRENT\nGA\nReference Doc.\nAPI Doc.\n4.1.1-SNAPSHOT\nSNAPSHOT\n4.0.6\nGA\nReference Doc.");
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("springboot latest version");
		assertTrue(answer.contains("Spring Boot 4.1.0"), answer);
		assertTrue(answer.contains(url), answer);
	}

	// --------------------------------------------------------------- helpers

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
				Map<String, Object> ignored = JsonParser.parseObject(call.argumentsJson());
				return ToolResult.success(call.id(), name, body.apply(call));
			}
		};
	}
}
