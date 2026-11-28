package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.version.VersionProfiles;

/** Replays of the 2026-11-28 13:12 and 13:32 runs with OpenAI and Ollama Cloud (target/fetched-pages/20261128-133311). */
class Run1128cReplayTest {

	private static String page(String folder, String name) {
		try (InputStream in = Run1128cReplayTest.class.getResourceAsStream("/" + folder + "/" + name)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	private static Agent agent(ChatModel model, Tool search, Tool fetch) {
		return new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
	}

	/*
	 * Results: Netaji Jayanti, a PIB press release, the Subhas Chandra Bose article, a
	 * coin shop. Jayanti and PIB both say only "23 January"; they used both fetches.
	 */
	@Test
	void netajiReadsTheBiographyAfterTheFirstTwoPagesLackTheYear() {
		List<String> fetched = new ArrayList<>();
		ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> new ModelResponse("Netaji Subhas Chandra Bose was born on 23 January 1897."));
		Tool search = StructuredVersionAnswerTest.tool("web_search", call -> page("research-pages", "netaji-search-1128.txt"));
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", call -> {
			String args = call.argumentsJson();
			fetched.add(args);
			if (args.contains("Netaji_Jayanti")) {
				return page("research-pages", "netaji-jayanti-wikipedia.txt");
			}
			if (args.contains("pib.gov.in")) {
				return page("research-pages", "netaji-pib-1128.txt");
			}
			if (args.contains("Subhas_Chandra_Bose")) {
				return page("research-pages", "netaji-bose-wikipedia-1128.txt");
			}
			return "URL: https://example.com/\nHTTP status: 404\nContent-Type: text/html\n\nNot found";
		});
		String answer = agent(model, search, fetch).chat("Netaji birthday");
		assertTrue(fetched.stream().anyMatch(f -> f.contains("Subhas_Chandra_Bose")), fetched.toString());
		assertTrue(answer.contains("1897"), answer + "\nfetched=" + fetched);
	}

	@Test
	void misspelledProductNamesAreRecognized() {
		assertEquals("Spring Boot", VersionProfiles.detect("Springbot latest version").profile().displayName());
		assertEquals("Spring Boot", VersionProfiles.detect("Latest Springbioot version").profile().displayName());
		assertEquals("Python", VersionProfiles.detect("Pyhton latest version").profile().displayName());
		assertEquals("Kubernetes", VersionProfiles.detect("Kubernets latest version").profile().displayName());
		assertNull(VersionProfiles.detect("Locker latest version").profile());
		assertNull(VersionProfiles.detect("Pandas latest version").profile());
		assertNull(VersionProfiles.detect("Rsut latest version").profile());
	}

	/* The model corrected the typo; the app replaced its query with "Springbot latest version". */
	@Test
	void theModelsCorrectedQueryIsKept() {
		List<String> queries = new ArrayList<>();
		List<ModelResponse> script = List.of(new ModelResponse("", List.of(new ToolCall("s1", "web_search", "{\"query\":\"Spring Boot latest version release\"}"))),
				new ModelResponse("", List.of(new ToolCall("f1", "web_fetch", "{\"url\":\"https://spring.io/blog/category/releases/\"}"))),
				new ModelResponse("Spring Boot 4.2.0 is the latest version."));
		int[] call = { 0 };
		ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> script.get(Math.min(call[0]++, script.size() - 1)));
		Tool search = StructuredVersionAnswerTest.tool("web_search", c -> {
			queries.add(c.argumentsJson());
			return page("version-pages", "springboot-search-1128.txt");
		});
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", c -> page("version-pages", "springboot-releases-1128.txt"));
		String answer = agent(model, search, fetch).chat("Springbot latest version");
		assertTrue(queries.stream().noneMatch(q -> q.toLowerCase().contains("springbot")), queries.toString());
		assertTrue(answer.startsWith("Spring Boot 4.2.0"), answer + "\nqueries=" + queries);
	}

	/* When the model itself spends both fetches on pages without the year, one more search and two fetches are allowed. */
	@Test
	void whenTheModelSpendsBothFetchesTheRecoveryGetsItsOwn() {
		List<String> fetched = new ArrayList<>();
		List<ModelResponse> script = List.of(new ModelResponse("", List.of(new ToolCall("s1", "web_search", "{\"query\":\"Netaji birthday\"}"))),
				new ModelResponse("", List.of(new ToolCall("f1", "web_fetch", "{\"url\":\"https://en.wikipedia.org/wiki/Netaji_Jayanti\"}"))),
				new ModelResponse("", List.of(new ToolCall("f2", "web_fetch", "{\"url\":\"https://www.pib.gov.in/Pressreleaseshare.aspx?PRID=1690007\"}"))),
				new ModelResponse("Netaji Subhas Chandra Bose was born on 23 January 1897."));
		int[] call = { 0 };
		ChatModel model = StructuredVersionAnswerTest.scriptedModel(messages -> script.get(Math.min(call[0]++, script.size() - 1)));
		Tool search = StructuredVersionAnswerTest.tool("web_search", c -> page("research-pages", "netaji-search-1128.txt"));
		Tool fetch = StructuredVersionAnswerTest.tool("web_fetch", c -> {
			String args = c.argumentsJson();
			fetched.add(args);
			if (args.contains("Netaji_Jayanti")) {
				return page("research-pages", "netaji-jayanti-wikipedia.txt");
			}
			if (args.contains("pib.gov.in")) {
				return page("research-pages", "netaji-pib-1128.txt");
			}
			if (args.contains("Subhas_Chandra_Bose")) {
				return page("research-pages", "netaji-bose-wikipedia-1128.txt");
			}
			return "URL: https://example.com/\nHTTP status: 404\nContent-Type: text/html\n\nNot found";
		});
		String answer = agent(model, search, fetch).chat("Netaji birthday");
		assertTrue(fetched.stream().anyMatch(f -> f.contains("Subhas_Chandra_Bose")), fetched.toString());
		assertTrue(answer.contains("1897"), answer + "\nfetched=" + fetched);
	}

	@Test
	void theBirthDateLookupAddsOneSearchAndTwoFetchesOnce() {
		ResearchBudget budget = new ResearchBudget("Netaji birthday");
		int searches = budget.maxSearches();
		int fetches = budget.maxFetches();
		assertTrue(budget.grantBirthDateLookup());
		assertEquals(searches + 1, budget.maxSearches());
		assertEquals(fetches + 2, budget.maxFetches());
		assertTrue(!budget.grantBirthDateLookup());
		assertEquals(fetches + 2, budget.maxFetches());
	}
}
