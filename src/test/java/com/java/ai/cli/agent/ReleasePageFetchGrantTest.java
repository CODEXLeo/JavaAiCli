package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.AgentContext;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.tool.ToolRegistry;

/**
 * D-68, ollama-cloud on 2026-11-28: both fetches went to a 2025 milestone post and
 * the 2.1.1 reference docs; the second search then returned spring.io's release
 * news, and its fetch was refused as over budget. One more fetch is granted for
 * an official release page when the fetched pages did not establish the version.
 */
class ReleasePageFetchGrantTest {

	private static final String MILESTONE = "https://spring.io/blog/2025/08/21/spring-boot-4-0-0-M2-available-now";
	private static final String OLD_DOCS = "https://docs.spring.io/spring-boot/docs/2.1.1.RELEASE/reference/htmlsingle";
	private static final String RELEASES = "https://spring.io/blog/category/releases/";

	@Test
	void anOfficialReleasePageFoundLateIsStillFetched() throws IOException {
		String releases;
		try (InputStream input = getClass().getClassLoader().getResourceAsStream("version-pages/springboot-releases-1128.txt")) {
			releases = new String(input.readAllBytes(), StandardCharsets.UTF_8);
		}
		String releasesPage = releases;
		AtomicInteger searches = new AtomicInteger();
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> call.argumentsJson().contains("site:")
				// The application's own independent-reports search found nothing usable in the real run.
				? "Search engine: test\nQuery: q\nResults: 0\n"
				: searches.incrementAndGet() == 1
				? "Search engine: test\nQuery: q\nResults: 2\n\n1. Spring Boot 4.0.0-M2 available now\nURL: " + MILESTONE + "\nSnippet: milestone\n\n2. Spring Boot Reference Guide\nURL: " + OLD_DOCS
						+ "\nSnippet: Spring Boot 2.1.1.RELEASE"
				: "Search engine: test\nQuery: q\nResults: 1\n\n1. Releases | Spring\nURL: " + RELEASES + "\nSnippet: Spring Boot 4.2.0 available now");
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> {
			if (call.argumentsJson().contains("category/releases")) {
				return releasePage(releasesPage);
			}
			if (call.argumentsJson().contains("4-0-0-M2")) {
				return "URL: " + MILESTONE + "\nHTTP status: 200\nContent-Type: text/html\nTitle: Spring Boot 4.0.0-M2 available now\n\n" + "Spring Boot 4.0.0-M2 is a milestone. ".repeat(20);
			}
			return "URL: " + OLD_DOCS + "\nHTTP status: 200\nContent-Type: text/html\nTitle: Spring Boot Reference Guide\n\n" + "Last updated 2015-06-10. "
					+ "Spring Boot 2.1.1.RELEASE reference documentation. ".repeat(20);
		});
		AtomicInteger step = new AtomicInteger();
		ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> switch (step.incrementAndGet()) {
		case 1 -> new ModelResponse("", List.of(new ToolCall("s1", "web_search", "{\"query\":\"Spring Boot latest stable release version\"}")));
		case 2 -> new ModelResponse("", List.of(new ToolCall("f1", "web_fetch", "{\"url\":\"" + MILESTONE + "\"}"), new ToolCall("f2", "web_fetch", "{\"url\":\"" + OLD_DOCS + "\"}")));
		case 3 -> new ModelResponse("", List.of(new ToolCall("s2", "web_search", "{\"query\":\"Spring Boot latest GA version release spring.io\"}")));
		case 4 -> new ModelResponse("", List.of(new ToolCall("f3", "web_fetch", "{\"url\":\"" + RELEASES + "\"}")));
		default -> new ModelResponse("Spring Boot 4.2.0 is the latest release.");
		});
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("Spring Boot latest version");
		assertTrue(answer.contains("4.2.0"), answer);
		assertTrue(!answer.toLowerCase().contains("couldn't verify"), answer);
	}

	private static String releasePage(String fixture) {
		return fixture.startsWith("URL:") ? fixture : "URL: " + RELEASES + "\nHTTP status: 200\nContent-Type: text/html\nTitle: Releases\n\n" + fixture;
	}
}
