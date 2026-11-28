package com.java.ai.cli.agent;

import com.java.ai.cli.version.GenericVersionEvidenceExtractor;

import com.java.ai.cli.tool.AgentContext;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.version.StructuredVersionEvidenceTest;

/** Replays of the 2026-11-27 21:10 run (target/fetched-pages/20261127-211023). */
class Run1127ReplayTest {

	private static Agent agent(ChatModel model, Tool search, Tool fetch) {
		return new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
	}

	/*
	 * developer.android.com/latest-updates lists "Beta Android 17" and "Stable Android 16
	 * June 10, 2025". The app refused straight after that page, with a search and a fetch
	 * left, and never tried Wikipedia or news reports.
	 */
	@Test
	void androidGoesOnPastTheDeveloperUpdatesPage() {
		List<String> queries = new ArrayList<>();
		List<String> fetched = new ArrayList<>();
		ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> new ModelResponse("Android 16 is the latest version."));
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> {
			queries.add(call.argumentsJson());
			return queries.size() == 1 ? StructuredVersionEvidenceTest.realPage("android-search-1127.txt") : "Search engine: test\nQuery: q\nResults: 0\n\nNo results.";
		});
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> {
			String args = call.argumentsJson();
			fetched.add(args);
			if (args.contains("developer.android.com/latest-updates")) {
				return StructuredVersionEvidenceTest.realPage("android-latest-updates-1127.txt");
			}
			if (args.contains("Android_(operating_system)")) {
				return StructuredVersionEvidenceTest.realPage("android-wikipedia.txt");
			}
			if (args.contains("Android_version_history")) {
				return StructuredVersionEvidenceTest.realPage("android-wikipedia-version-history.txt");
			}
			return "URL: https://example.com/\nHTTP status: 404\nContent-Type: text/html\n\nNot found";
		});
		String answer = agent(model, search, fetch).chat("Android latest version");
		assertTrue(answer.startsWith("Android 17"), answer + "\nqueries=" + queries + "\nfetched=" + fetched);
	}

	@Test
	void aYearInADateIsNotAVersionButAYearNamedReleaseIs() {
		assertTrue(GenericVersionEvidenceExtractor.extract("Android latest version",
				"Stable Android 16 June 10, 2025 The latest version of Android is available for testing") == null);
		assertTrue("2025".equals(GenericVersionEvidenceExtractor.extract("Windows Server latest version", "Windows Server 2025 is the latest version of Windows Server")));
	}

	/* With the history page in hand (now reused instead of refetched), the date comes from it. */
	@Test
	void emacsReleaseDateComesFromTheHistoryPage() {
		ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> new ModelResponse("Emacs 31.1 was released on August 24, 2026."));
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> StructuredVersionEvidenceTest.realPage("emacs-search-release-date-1127.txt"));
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> call.argumentsJson().contains("history.html") ? StructuredVersionEvidenceTest.realPage("emacs-history-1127.txt")
				: "URL: https://example.com/\nHTTP status: 429\nContent-Type: text/html\n\nToo many requests");
		String answer = agent(model, search, fetch).chat("Emacs latest version release date");
		assertTrue(answer.startsWith("Emacs 31.1 is the latest current release") && answer.contains("It was released on 2026-08-24, according to the same page."), answer);
	}
}
