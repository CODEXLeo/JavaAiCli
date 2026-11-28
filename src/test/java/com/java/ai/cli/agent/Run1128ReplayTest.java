package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import com.java.ai.cli.agent.query.ResearchQueries;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
import com.java.ai.cli.version.VersionProfiles;

/** Replays of the 2026-11-28 09:53 run (target/fetched-pages/20261128-095414). */
class Run1128ReplayTest {

	private static Agent agent(ChatModel model, Tool search, Tool fetch) {
		return new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
	}

	private static final String FETCH_FAILED = "URL: https://directory.fsf.org/emacs.html\nHTTP status: 504\nContent-Type: text/html\n\nFailed to fetch URL";

	@Test
	void asPerIntroducesTheSourceNotTheProduct() {
		assertEquals("Emacs", VersionProfiles.detect("What is the latest version as per Emacs download page?").profile().displayName());
		assertEquals("Python", VersionProfiles.detect("What is the latest Python version according to python.org").profile().displayName());
	}

	@Test
	void recoveryQueriesUseTheProductNameNotTheTypo() {
		assertEquals("Android latest version release date", ResearchQueries.profiledVersionTopic("Android latest version release dtae"));
		assertEquals("Emacs latest version", ResearchQueries.profiledVersionTopic("What is the latest version as per Emacs download page?"));
		assertEquals(null, ResearchQueries.profiledVersionTopic("Netaji birthday"));
	}

	/*
	 * The real run: results were the FSF directory (fetch failed) and a YouTube video
	 * about installing Emacs 30.2. The gnu.org search never ran, because the product
	 * was not recognized.
	 */
	@Test
	void theEmacsDownloadPageQuestionReachesGnuOrg() {
		List<String> queries = new ArrayList<>();
		ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> new ModelResponse("The latest version is Emacs 30.2."));
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> {
			queries.add(call.argumentsJson());
			return call.argumentsJson().contains("site:gnu.org") ? StructuredVersionEvidenceTest.realPage("emacs-search-site-1128.txt")
					: StructuredVersionEvidenceTest.realPage("emacs-search-as-per-1128.txt");
		});
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> {
			String args = call.argumentsJson();
			if (args.contains("youtube.com")) {
				return StructuredVersionEvidenceTest.realPage("emacs-youtube-1128.txt");
			}
			if (args.contains("gnu.org/software/emacs/history.html")) {
				return StructuredVersionEvidenceTest.realPage("emacs-history-1127.txt");
			}
			return FETCH_FAILED;
		});
		String answer = agent(model, search, fetch).chat("What is the latest version as per Emacs download page?");
		assertTrue(answer.startsWith("Emacs 31.1"), answer + "\nqueries=" + queries);
	}

	/*
	 * The first Emacs question: gnu.org answered HTTP 429 to history.html, the FAQ and
	 * the home page. Tavily had read history.html for its results.
	 */
	@Test
	void whenGnuOrgRefusesTheSearchProvidersCopyIsUsedAndSaidSo() {
		String historyPage = StructuredVersionEvidenceTest.realPage("emacs-history-1127.txt");
		String historyText = historyPage.substring(historyPage.indexOf("\n\n") + 2);
		com.java.ai.cli.search.ExtractedPageText.clear();
		com.java.ai.cli.search.ExtractedPageText.put("https://www.gnu.org/software/emacs/history.html", "GNU Emacs Release History", historyText, "Tavily");
		try {
			ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> new ModelResponse("Emacs 30.2 is the latest version."));
			Tool search = StructuredVersionAnswerTest.tool("web_search", call -> call.argumentsJson().contains("site:gnu.org")
					? StructuredVersionEvidenceTest.realPage("emacs-search-site-1128.txt")
					: StructuredVersionEvidenceTest.realPage("emacs-search.txt"));
			Tool fetch = new com.java.ai.cli.tool.search.WebFetchTool(url -> {
				throw new IllegalStateException("Web server returned HTTP 429 for " + url);
			}, System::currentTimeMillis);
			String answer = agent(model, search, fetch).chat("Emacs latest version");
			assertTrue(answer.startsWith("Emacs 31.1"), answer);
			assertTrue(answer.contains("Read from Tavily's copy of the page: the site answered HTTP 429 to this fetch."), answer);
		} finally {
			com.java.ai.cli.search.ExtractedPageText.clear();
		}
	}

	@Test
	void noCopyMeansTheFetchStillFails() {
		com.java.ai.cli.search.ExtractedPageText.clear();
		assertEquals(null, com.java.ai.cli.tool.search.WebFetchTool.extractedCopyWhenRefused("https://www.gnu.org/software/emacs/", "Web server returned HTTP 429 for https://www.gnu.org/software/emacs/"));
		com.java.ai.cli.search.ExtractedPageText.put("https://www.gnu.org/software/emacs/", "GNU Emacs", "GNU Emacs An extensible, customizable, free text editor and more.", "Tavily");
		assertEquals(null, com.java.ai.cli.tool.search.WebFetchTool.extractedCopyWhenRefused("https://www.gnu.org/software/emacs/", "Failed to fetch URL: timed out"));
		com.java.ai.cli.search.ExtractedPageText.clear();
	}
}
