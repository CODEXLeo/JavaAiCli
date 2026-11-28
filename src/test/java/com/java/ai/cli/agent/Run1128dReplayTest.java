package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.search.ExtractedPageText;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.AgentContext;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.tool.search.WebFetchTool;

/**
 * D-64, the 2026-11-28 17:58 run of "C latest version" with gpt-6-luna:
 * iso.org answered HTTP 403, so the turn ended "I couldn't verify". Tavily had
 * already extracted the ISO page; with that copy the answer comes from ISO's
 * "Published" status. Tavily's text joins the cells of ISO's table
 * ("Status: PublishedPublication date: 2024-10Stage: ..."), which the status rule
 * first missed (D-65): the 18:03 run fetched the copy and still refused.
 */
class Run1128dReplayTest {

	private static final String ISO = "https://www.iso.org/standard/82075.html";

	@AfterEach
	void clear() {
		ExtractedPageText.clear();
	}

	/** The shape of Tavily's raw_content for the ISO page, as captured on 2026-11-28. */
	static final String TAVILY_ISO_TEXT = "ISO/IEC 9899:2024 - Information technology — Programming languages — C Abstract This document specifies the form and "
			+ "establishes the interpretation of programs written in the C programming language. It is designed to promote the portability of C programs among a "
			+ "variety of data-processing systems. It is intended for use by implementers and programmers. General information Status: PublishedPublication date: "
			+ "2024-10Stage: International Standard published [60.60] Edition: 5Number of pages: 758 Technical Committee :ISO/IEC JTC 1/SC 22 ICS : 35.060 RSS "
			+ "updates Life cycle Previously WithdrawnISO/IEC 9899:2018 Now PublishedISO/IEC 9899:2024";

	@Test
	void tavilysRunTogetherCopyOfTheIsoPageIsReadToo() {
		assertTrue(answer(TAVILY_ISO_TEXT).contains("9899:2024"), "see the assertion message of answer()");
	}

	@Test
	void anIsoBotBlockIsAnsweredFromTheSearchApisCopy() throws IOException {
		String page;
		try (InputStream input = getClass().getClassLoader().getResourceAsStream("version-pages/iso-c-2024.txt")) {
			page = new String(input.readAllBytes(), StandardCharsets.UTF_8);
		}
		String answer = answer(page.substring(page.indexOf("\n\n") + 2));
		assertTrue(answer.contains("9899:2024") || answer.contains("C23"), answer);
	}

	private static String answer(String isoText) {
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> {
			// What Tavily does while searching: keep each result's extracted page text.
			ExtractedPageText.put(ISO, "ISO/IEC 9899:2024 - Information technology — Programming languages — C", isoText, "Tavily");
			return """
					Search engine: tavily
					Query: C programming language latest ISO C standard version
					Results: 2

					1. ISO/IEC 9899:2024 - Information technology — Programming languages — C
					URL: https://www.iso.org/standard/82075.html
					Snippet: General information Status: Published Publication date: 2024-10 Stage: International Standard published [60.60] Edition: 5

					2. ISO/IEC 9899:2024
					URL: https://www.open-std.org/jtc1/sc22/wg14/www/docs/n3220.pdf
					Snippet: This document is divided into four major subdivisions
					""";
		});
		Tool fetch = new WebFetchTool(url -> {
			throw new IllegalStateException("Web server returned HTTP 403 for " + url);
		}, System::currentTimeMillis);
		AtomicInteger step = new AtomicInteger();
		ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> switch (step.incrementAndGet()) {
		case 1 -> new ModelResponse("", List.of(new ToolCall("s1", "web_search", "{\"query\":\"C programming language latest ISO C standard version\"}")));
		case 2 -> new ModelResponse("", List.of(new ToolCall("f1", "web_fetch", "{\"url\":\"" + ISO + "\"}")));
		default -> new ModelResponse("The latest C standard is C23, ISO/IEC 9899:2024.");
		});
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("C latest version");
		assertTrue(!answer.toLowerCase().contains("couldn't verify"), answer);
		return answer;
	}
}
