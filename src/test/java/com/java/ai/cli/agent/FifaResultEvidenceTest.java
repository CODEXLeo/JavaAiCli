package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import com.java.ai.cli.agent.answer.EventResults;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.model.ToolDefinition;
import com.java.ai.cli.search.ExtractedPageText;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.model.ToolResult;
import com.java.ai.cli.tool.search.WebFetchTool;
import com.java.ai.cli.web.PageText;
import com.java.ai.cli.web.WebFetchResult;

/**
 * "fifa 2026 worldcup winner" on 2026-11-24: Tavily found fifa.com match pages,
 * which are built by JavaScript, so the app's fetch had no text and the
 * question failed twice. Now (1) Tavily's extracted copy of the same page is
 * used, and (2) without it, two independent news reports that agree are
 * accepted, but one alone is not.
 *
 * <p>
 * The team name in these fixtures is test data, not a claim about the result.
 */
class FifaResultEvidenceTest {

	private static final String QUESTION = "fifa 2026 worldcup winner";
	private static final String FIFA_FINAL = "https://www.fifa.com/en/tournaments/mens/worldcup/canadamexicousa2026/final";
	private static final String FIFA_HOME = "https://www.fifa.com/en/tournaments/mens/worldcup/canadamexicousa2026";
	private static final String REUTERS = "https://www.reuters.com/sports/soccer/world-cup-final-report-2026-07-19/";
	private static final String BBC = "https://www.bbc.com/sport/football/world-cup-2026-final";
	private static final String REPORT = "The 2026 FIFA World Cup final was played at MetLife Stadium in New Jersey in front of a sell-out crowd. "
			+ "Spain won the 2026 FIFA World Cup after a hard fought final that went to extra time, with goals in both halves and a late save "
			+ "that decided the tournament. Players and coaches celebrated on the pitch long after the final whistle while supporters sang in the stands.";
	/** What the app's fetcher gets from a fifa.com match page: metadata only. */
	private static final String JS_SHELL = "";

	@AfterEach
	void clearExtractedText() {
		ExtractedPageText.clear();
	}

	@Test
	void readabilityThreshold() {
		assertTrue(PageText.isUnreadable(""));
		assertTrue(PageText.isUnreadable("google-site-verification msapplication-TileColor theme-color viewport"));
		assertFalse(PageText.isUnreadable(REPORT));
	}

	@Test
	void unreadablePageIsReplacedByTheSearchProvidersCopyOfTheSameUrl() {
		ExtractedPageText.put(FIFA_FINAL, "Final | FIFA World Cup 26", REPORT, "Tavily");
		String output = WebFetchTool.output(FIFA_FINAL, new WebFetchResult(FIFA_FINAL, FIFA_FINAL, 200, "text/html", "", JS_SHELL));
		assertTrue(output.startsWith("URL: " + FIFA_FINAL + "\nHTTP status: 200"), output);
		assertTrue(output.contains("Text-Source: Tavily's extracted copy of this page"), output);
		assertTrue(output.contains("Spain won the 2026 FIFA World Cup"), output);
		// A readable page is never replaced, and an unknown URL gets no copy.
		String readable = WebFetchTool.output(FIFA_FINAL, new WebFetchResult(FIFA_FINAL, FIFA_FINAL, 200, "text/html", "Final", REPORT + " own text"));
		assertFalse(readable.contains("Text-Source"), readable);
		String other = WebFetchTool.output(FIFA_HOME, new WebFetchResult(FIFA_HOME, FIFA_HOME, 200, "text/html", "", JS_SHELL));
		assertFalse(other.contains("Text-Source"), other);
	}

	@Test
	void fifaPageReadThroughTavilysCopyAnswersTheQuestion() {
		ExtractedPageText.put(FIFA_FINAL, "Final | FIFA World Cup 26", REPORT, "Tavily");
		List<String> fetched = new ArrayList<>();
		String answer = run(query -> List.of(FIFA_FINAL, FIFA_HOME), url -> {
			fetched.add(url);
			return WebFetchTool.output(url, new WebFetchResult(url, url, 200, "text/html", "", JS_SHELL));
		});
		assertTrue(answer.startsWith("Spain won the 2026 FIFA World Cup"), answer);
		assertTrue(answer.contains(FIFA_FINAL), answer);
		assertEquals(List.of(FIFA_FINAL), fetched);
	}

	@Test
	void withoutACopyTwoAgreeingNewsReportsAreFetchedAndAccepted() {
		List<String> fetched = new ArrayList<>();
		String answer = run(query -> query.contains("match report") ? List.of(REUTERS, BBC) : List.of(FIFA_FINAL, FIFA_HOME), url -> {
			fetched.add(url);
			if (url.contains("fifa.com")) {
				return WebFetchTool.output(url, new WebFetchResult(url, url, 200, "text/html", "", JS_SHELL));
			}
			return "URL: " + url + "\nHTTP status: 200\nContent-Type: text/html\nTitle: World Cup final report\n\n" + REPORT;
		});
		assertTrue(answer.startsWith("Spain won the 2026 FIFA World Cup"), answer + "\nfetched=" + fetched);
		assertTrue(answer.contains(REUTERS) && answer.contains(BBC), "both agreeing sources are cited: " + answer);
		assertFalse(fetched.contains(FIFA_HOME), "a second JavaScript-only fifa.com page is not fetched: " + fetched);
	}

	@Test
	void oneNewsReportAloneIsNotEnough() {
		String answer = run(query -> query.contains("match report") ? List.of(REUTERS) : List.of(FIFA_FINAL), url -> url.contains("fifa.com")
				? WebFetchTool.output(url, new WebFetchResult(url, url, 200, "text/html", "", JS_SHELL))
				: "URL: " + url + "\nHTTP status: 200\nContent-Type: text/html\nTitle: World Cup final report\n\n" + REPORT);
		assertFalse(answer.startsWith("Spain won"), answer);
		assertFalse(answer.contains("Brazil"), "the model's unsupported claim must not be shown: " + answer);
	}

	// ------------------------------------------------------------- harness

	private static String run(Function<String, List<String>> searchResults, Function<String, String> fetch) {
		ChatModel model = new ChatModel() {
			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				// A small model answering from memory and never calling a tool.
				return new ModelResponse("Brazil won the 2026 FIFA World Cup.");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "fifa-test", "test://model");
			}
		};
		Tool search = tool("web_search", call -> {
			String query = String.valueOf(com.java.ai.cli.json.JsonParser.parseObject(call.argumentsJson()).get("query"));
			List<String> urls = searchResults.apply(query);
			StringBuilder out = new StringBuilder("Search engine: test\nQuery: " + query + "\nResults: " + urls.size() + "\n");
			for (int i = 0; i < urls.size(); i++) {
				out.append("\n").append(i + 1).append(". FIFA World Cup 2026 final\nURL: ").append(urls.get(i)).append("\n");
			}
			return out.toString();
		});
		Tool fetchTool = tool("web_fetch", call -> fetch.apply(String.valueOf(com.java.ai.cli.json.JsonParser.parseObject(call.argumentsJson()).get("url"))));
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetchTool)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		return agent.chat(QUESTION);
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
				return ToolResult.success(call.id(), name, body.apply(call));
			}
		};
	}


	@org.junit.jupiter.api.Test
	void theTeamNameComesFromThePageTitleNotTheVenueBeforeIt() {
		// Real inside.fifa.com page (2026-11-25): the body runs "...Champions in New York New Jersey Spain
		// claim second FIFA World Cup title", which gave "New Jersey Spain won the 2026 FIFA World Cup".
		String page = com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("fifa-inside-spain-crowned.txt");
		org.junit.jupiter.api.Assertions.assertEquals("Spain",
				EventResults.extractFifaWorldCupWinner("2026", "https://inside.fifa.com/organisation/news/spain-crowned-world-cup-2026-champions-new-york-new-jersey", page));
	}
}
