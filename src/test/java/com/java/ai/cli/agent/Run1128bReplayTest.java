package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.version.IndependentReports;
import com.java.ai.cli.version.StructuredVersionEvidenceTest;
import com.java.ai.cli.version.VersionProfiles;

/** Replays of the 2026-11-28 10:19 run (target/fetched-pages/20261128-101928). */
class Run1128bReplayTest {

	private static final String AUTHORITY = "https://www.androidauthority.com/android-17-release-date-3639790/";

	private static Agent agent(ChatModel model, Tool search, Tool fetch) {
		return new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
	}

	/* February 2026, about Beta 1: "here's when the stable Android 17 release will arrive". */
	@Test
	void anArticleAboutTheComingReleaseDoesNotConfirmIt() {
		assertTrue(IndependentReports.statedStable(VersionProfiles.detect("Android latest version"), AUTHORITY,
				StructuredVersionEvidenceTest.realPage("android-authority-17-release-date-beta.txt")).isEmpty());
	}

	@Test
	void anArticleSayingTheStableBuildIsOutStillCounts() {
		assertEquals("17", IndependentReports.statedStable(VersionProfiles.detect("Android latest version"), "https://www.androidcentral.com/apps-software/android-os/android-17",
				StructuredVersionEvidenceTest.realPage("android-central-17-everything.txt")).orElse(null));
	}

	@Test
	void theReleaseDateComesFromAnExplicitStatement() {
		ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> new ModelResponse("Android 17 was released in 2026."));
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> {
			String args = call.argumentsJson();
			if (args.contains("site:9to5google.com")) {
				return StructuredVersionEvidenceTest.realPage("android-search-reports-release-date-1128.txt");
			}
			if (args.contains("official current source")) {
				return "Search engine: test\nQuery: q\nResults: 0\n\nNo results.";
			}
			return StructuredVersionEvidenceTest.realPage("android-search-release-date-1128.txt");
		});
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> {
			String args = call.argumentsJson();
			if (args.contains("Android_version_history")) {
				return StructuredVersionEvidenceTest.realPage("android-wikipedia-version-history-1128.txt");
			}
			if (args.contains("Android_(operating_system)")) {
				return StructuredVersionEvidenceTest.realPage("android-wikipedia.txt");
			}
			if (args.contains("android-17-release-date")) {
				return StructuredVersionEvidenceTest.realPage("android-authority-17-release-date-beta.txt");
			}
			if (args.contains("androidcentral.com/apps-software/android-os/android-17")) {
				return StructuredVersionEvidenceTest.realPage("android-central-17-everything.txt");
			}
			return "URL: https://example.com/\nHTTP status: 404\nContent-Type: text/html\n\nNot found";
		});
		String answer = agent(model, search, fetch).chat("Android latest version release date");
		assertTrue(answer.startsWith("Android 17"), answer);
		assertTrue(answer.contains("June 16, 2026"), answer);
		assertTrue(!answer.contains("androidauthority.com/android-17-release-date"), answer);
	}
}
