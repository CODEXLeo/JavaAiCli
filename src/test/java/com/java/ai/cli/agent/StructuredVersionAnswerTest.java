package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import com.java.ai.cli.agent.answer.SourceCitations;
import com.java.ai.cli.agent.answer.ReleaseDates;
import com.java.ai.cli.agent.evidence.SourceRanking;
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
import com.java.ai.cli.model.ToolDefinition;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.model.ToolResult;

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
		assertTrue(answer.startsWith("JDK 27 is the latest current release"), answer);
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
	void gccSeriesPageIsNotProofOfTheLatestVersion() {
		// 2026-11-24: the model fetched gcc.gnu.org/gcc-16/ ("GCC 16 Release Series") and the app
		// answered 16.2 from it. Right today, but that page cannot show a GCC 17. The answer must
		// come from the full release list instead.
		String series = "https://gcc.gnu.org/gcc-16/";
		String releases = "https://gcc.gnu.org/releases.html";
		String seriesPage = "URL: " + series + "\nHTTP status: 200\nContent-Type: text/html\nTitle: GCC 16 Release Series - GNU Project\n\n"
				+ "GCC 16 Release Series August 7, 2026 The GNU project and the GCC developers are pleased to announce the release of GCC 16.2. "
				+ "Release History GCC 16.2 August 7, 2026 GCC 16.1 April 30, 2026";
		String releasesPage = "URL: " + releases + "\nHTTP status: 200\nContent-Type: text/html\nTitle: GCC Releases - GNU Project\n\n"
				+ "GCC Timeline The table is sorted by date. Release Release date GCC 13.5 September 11, 2026 GCC 16.2 August 7, 2026 GCC 14.4 June 26, 2026 GCC 15.3 June 12, 2026";
		java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
		List<String> fetched = new java.util.ArrayList<>();
		ChatModel model = scriptedModel(messages -> switch (calls.getAndIncrement()) {
			case 0 -> new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("s1", "web_search", "{\"query\":\"gcc latest version\"}")));
			case 1 -> new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("f1", "web_fetch", "{\"url\":\"" + series + "\"}")));
			default -> new ModelResponse("The latest GCC version is GCC 16.2.");
		});
		Tool search = tool("web_search", call -> "Search engine: test\nQuery: gcc latest version\nResults: 2\n\n1. GCC 16 Release Series\nURL: " + series
				+ "\n\n2. GCC Releases\nURL: " + releases);
		Tool fetch = tool("web_fetch", call -> {
			String url = call.argumentsJson().contains("releases.html") ? releases : series;
			fetched.add(url);
			return url.equals(releases) ? releasesPage : seriesPage;
		});
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("gcc latest version");
		assertTrue(fetched.contains(releases), "the full release list must be fetched: " + fetched);
		assertTrue(answer.contains("16.2") && answer.contains(releases), answer);
		assertFalse(answer.contains("Source: " + series), "a series page is not the source: " + answer);
	}

	@Test
	void androidIsAnsweredFromTwoAgreeingIndependentReports() {
		// 2026-11-24: Google's pages do not state the current stable Android; the app fetched only the
		// security bulletin and said "couldn't verify". Now it fetches independent reports and needs two.
		String bulletin = "https://source.android.com/docs/security/bulletin";
		String authority = com.java.ai.cli.version.IndependentReportsTest.AUTHORITY;
		String nine = com.java.ai.cli.version.IndependentReportsTest.NINE_TO_FIVE;
		List<String> fetched = new java.util.ArrayList<>();
		ChatModel model = scriptedModel(messages -> new ModelResponse("Android 14 is the latest version."));
		Tool search = tool("web_search", call -> "Search engine: test\nQuery: q\nResults: 3\n\n1. Android Security Bulletins\nURL: " + bulletin
				+ "\n\n2. Android 17 stable is officially here\nURL: " + authority + "\n\n3. Android 17 rolling out\nURL: " + nine);
		Tool fetch = tool("web_fetch", call -> {
			String args = call.argumentsJson();
			String url = args.contains("androidauthority") ? authority : args.contains("9to5google") ? nine : bulletin;
			fetched.add(url);
			String body = url.equals(authority) ? com.java.ai.cli.version.IndependentReportsTest.AUTHORITY_PAGE + " More details about the release follow here for readers."
					: url.equals(nine) ? com.java.ai.cli.version.IndependentReportsTest.NINE_TO_FIVE_PAGE + " More details about the release follow here for readers."
							: "Android Security Bulletins. This page lists the monthly security bulletins and the security patch levels for supported devices.";
			return "URL: " + url + "\nHTTP status: 200\nContent-Type: text/html\nTitle: page\n\n" + body;
		});
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("Android latest version");
		assertTrue(answer.startsWith("Android 17 is the latest stable release according to independent reports"), answer + "\nfetched=" + fetched);
		assertTrue(answer.contains(authority) && answer.contains(nine), answer);
		assertFalse(answer.contains("Android 14"), answer);

		// Asked for the official version, reports never decide; Google's pages don't state it.
		fetched.clear();
		Agent officialAgent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")),
				AgentContext.allowAllTools(), new PrivacyFilter());
		String official = officialAgent.chat("official Android latest version");
		assertFalse(official.contains("Android 17 is the latest"), official);
		assertFalse(fetched.contains(authority) || fetched.contains(nine), "news sites fetched for an official-source question: " + fetched);
	}

	@Test
	void androidReportsAreAlsoUsedWhenTheModelDrivesTheResearch() {
		// 2026-11-24 evening: the model searched and fetched source.android.com/docs itself, then
		// answered from memory. Android Central (not yet on the trusted list) had "Android 17 is
		// finally here". The independent-reports stage now also runs on this path.
		String docs = "https://source.android.com/docs";
		String central = "https://www.androidcentral.com/apps-software/android-os/android-17-is-finally-here";
		String authority = com.java.ai.cli.version.IndependentReportsTest.AUTHORITY;
		java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
		ChatModel model = scriptedModel(messages -> switch (calls.getAndIncrement()) {
			case 0 -> new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("s1", "web_search", "{\"query\":\"android latest version\"}")));
			case 1 -> new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("f1", "web_fetch", "{\"url\":\"" + docs + "\"}")));
			default -> new ModelResponse("Android 14 is the latest version.");
		});
		Tool search = tool("web_search", call -> "Search engine: test\nQuery: q\nResults: 3\n\n1. Android OS Source Documentation\nURL: " + docs
				+ "\n\n2. Android 17 is finally here | Android Central\nURL: " + central + "\n\n3. Android 17 stable is officially here\nURL: " + authority);
		Tool fetch = tool("web_fetch", call -> {
			String args = call.argumentsJson();
			String url = args.contains("androidcentral") ? central : args.contains("androidauthority") ? authority : docs;
			String body = url.equals(central) ? "Android 17 is finally here. Android 17 is now rolling out to Pixel phones today, with more devices to follow later this year."
					: url.equals(authority) ? com.java.ai.cli.version.IndependentReportsTest.AUTHORITY_PAGE + " More details about the release follow here for readers."
							: "Android OS Source Documentation. Set up, build and contribute to the Android Open Source Project with these guides and references.";
			return "URL: " + url + "\nHTTP status: 200\nContent-Type: text/html\nTitle: page\n\n" + body;
		});
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("Android latest version");
		assertTrue(answer.startsWith("Android 17 is the latest stable release according to independent reports"), answer);
		assertTrue(answer.contains("androidcentral.com"), answer);
	}

	@Test
	void androidReportsAreSearchedWhenNeitherSearchFoundAnOfficialPage() {
		// 2026-11-24 20:42: "Android latest version", then "Android official documentation"; neither
		// returned an official page, nothing was fetched, and the model repeated the blocked second
		// search six times until the iteration limit. The app now stops at the first repeat and
		// searches for independent reports with one extra search.
		String blog = "https://medium.com/@someone/android-versions-explained";
		String guide = "https://www.techrepublic.com/article/android-guide/";
		String authority = com.java.ai.cli.version.IndependentReportsTest.AUTHORITY;
		String nine = com.java.ai.cli.version.IndependentReportsTest.NINE_TO_FIVE;
		java.util.concurrent.atomic.AtomicInteger modelCalls = new java.util.concurrent.atomic.AtomicInteger();
		ChatModel model = scriptedModel(messages -> switch (modelCalls.getAndIncrement()) {
			case 0 -> new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("s1", "web_search", "{\"query\":\"Android latest version\"}")));
			case 1, 2, 3, 4, 5, 6, 7 -> new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("s" + modelCalls.get(), "web_search", "{\"query\":\"Android official documentation\"}")));
			default -> new ModelResponse("Android 14 is the latest version.");
		});
		List<String> queries = new java.util.ArrayList<>();
		Tool search = tool("web_search", call -> {
			queries.add(call.argumentsJson());
			return queries.size() <= 2 ? "Search engine: test\nQuery: q\nResults: 2\n\n1. Android versions explained\nURL: " + blog + "\n\n2. The Android guide\nURL: " + guide
					: "Search engine: test\nQuery: q\nResults: 2\n\n1. Android 17 stable is officially here\nURL: " + authority + "\n\n2. Android 17 rolling out\nURL: " + nine;
		});
		Tool fetch = tool("web_fetch", call -> {
			String args = call.argumentsJson();
			String url = args.contains("androidauthority") ? authority : args.contains("9to5google") ? nine : args.contains("medium") ? blog : guide;
			String body = url.equals(authority) ? com.java.ai.cli.version.IndependentReportsTest.AUTHORITY_PAGE + " More details about the release follow here for readers."
					: url.equals(nine) ? com.java.ai.cli.version.IndependentReportsTest.NINE_TO_FIVE_PAGE + " More details about the release follow here for readers."
							: "A general article about Android phones, their features and how to use them every day.";
			return "URL: " + url + "\nHTTP status: 200\nContent-Type: text/html\nTitle: page\n\n" + body;
		});
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("Android latest version");
		assertTrue(answer.startsWith("Android 17 is the latest stable release according to independent reports"), answer + "\nqueries=" + queries);
		assertTrue(modelCalls.get() <= 4, "the repeated blocked search should end the loop, model calls=" + modelCalls.get());
		assertEquals(3, queries.size(), "two model searches plus one search for independent reports: " + queries);
	}

	@Test
	void urlsWithParenthesesAreFetchedWhole() {
		// 2026-11-24: the search result https://en.wikipedia.org/wiki/C_(programming_language) was
		// recorded without its closing parenthesis, and the fetch got HTTP 404.
		String wiki = "https://en.wikipedia.org/wiki/C_(programming_language)";
		java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
		ChatModel model = scriptedModel(messages -> calls.getAndIncrement() == 0
				? new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("s1", "web_search", "{\"query\":\"C latest version\"}")))
				: new ModelResponse("C17 is the latest version."));
		Tool search = tool("web_search", call -> "Search engine: test\nQuery: q\nResults: 1\n\n1. C (programming language) - Wikipedia\nURL: " + wiki);
		List<String> fetched = new java.util.ArrayList<>();
		Tool fetch = tool("web_fetch", call -> {
			String url = String.valueOf(com.java.ai.cli.json.JsonParser.parseObject(call.argumentsJson()).get("url"));
			fetched.add(url);
			return "URL: " + url + "\nHTTP status: 200\nContent-Type: text/html\nTitle: C (programming language) - Wikipedia\n\nC is a general-purpose programming language created in the 1970s.";
		});
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		agent.chat("C latest version");
		assertFalse(fetched.isEmpty(), "the searched page should be fetched");
		assertEquals(wiki, fetched.get(0));
	}

	@Test
	void cIsAnsweredFromIsoWhenTheModelOnlySearches() {
		// 2026-11-24 23:54: the model searched twice (one non-official result each), then kept asking
		// for a third search with the budget spent, and never fetched. Now the blocked search ends the
		// loop and the app searches iso.org, fetching the newest edition's page first.
		String blog = "https://www.geeksforgeeks.org/c/c-programming-language-standard";
		String withdrawn = "https://www.iso.org/standard/74528.html";
		String current = com.java.ai.cli.version.StructuredVersionEvidenceTest.ISO_URL;
		java.util.concurrent.atomic.AtomicInteger modelCalls = new java.util.concurrent.atomic.AtomicInteger();
		ChatModel model = scriptedModel(messages -> switch (modelCalls.getAndIncrement()) {
			case 0 -> new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("s1", "web_search", "{\"query\":\"latest version of C language\"}")));
			case 1 -> new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("s2", "web_search", "{\"query\":\"latest version of C standard official documentation\"}")));
			case 2, 3, 4, 5, 6 -> new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("s3", "web_search", "{\"query\":\"official documentation C standard latest version\"}")));
			default -> new ModelResponse("C17 is the latest version.");
		});
		List<String> queries = new java.util.ArrayList<>();
		Tool search = tool("web_search", call -> {
			queries.add(call.argumentsJson());
			return call.argumentsJson().contains("site:iso.org")
					? "Search engine: test\nQuery: q\nResults: 2\n\n1. ISO/IEC 9899:2018 - Programming languages - C\nURL: " + withdrawn + "\n\n2. ISO/IEC 9899:2024 - Programming languages - C\nURL: " + current
					: "Search engine: test\nQuery: q\nResults: 1\n\n1. Standard in C - GeeksforGeeks\nURL: " + blog;
		});
		List<String> fetched = new java.util.ArrayList<>();
		Tool fetch = tool("web_fetch", call -> {
			String args = call.argumentsJson();
			String url = args.contains("82075") ? current : args.contains("74528") ? withdrawn : blog;
			fetched.add(url);
			if (url.equals(current)) {
				return com.java.ai.cli.version.StructuredVersionEvidenceTest.ISO_PAGE;
			}
			if (url.equals(withdrawn)) {
				return "URL: " + withdrawn + "\nHTTP status: 200\nContent-Type: text/html\nTitle: ISO/IEC 9899:2018\n\nISO/IEC 9899:2018 Information technology Programming languages C Status : Withdrawn Publication date : 2018-06";
			}
			return "URL: " + blog + "\nHTTP status: 200\nContent-Type: text/html\nTitle: Standard in C\n\nThe C language has several standards such as C89, C99, C11 and C17 described here.";
		});
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("C latest version");
		assertTrue(answer.startsWith("C23 (ISO/IEC 9899:2024) is the latest current release"), answer + "\nqueries=" + queries + "\nfetched=" + fetched);
		assertEquals(current, fetched.get(0), "the newest ISO edition is fetched first: " + fetched);
		assertTrue(modelCalls.get() <= 4, "the blocked search should end the loop, model calls=" + modelCalls.get());
	}

	@Test
	void cFollowsTheWithdrawnEditionToItsReplacement() {
		// 2026-11-25 11:46: the ISO search returned the 2018, 2011, 1999 and 1990 editions but not
		// ISO/IEC 9899:2024. The 2018 page (real text below) links its replacement, which is fetched.
		String withdrawn = "https://www.iso.org/standard/74528.html";
		String older = "https://www.iso.org/standard/57853.html";
		String current = "https://www.iso.org/standard/82075.html";
		java.util.concurrent.atomic.AtomicInteger modelCalls = new java.util.concurrent.atomic.AtomicInteger();
		ChatModel model = scriptedModel(messages -> modelCalls.getAndIncrement() == 0
				? new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("s1", "web_search", "{\"query\":\"C latest version\"}")))
				: new ModelResponse("C17 is the latest version."));
		Tool search = tool("web_search", call -> "Search engine: test\nQuery: q\nResults: 2\n\n1. ISO/IEC 9899:2018\nURL: " + withdrawn + "\n\n2. ISO/IEC 9899:2011\nURL: " + older);
		List<String> fetched = new java.util.ArrayList<>();
		Tool fetch = tool("web_fetch", call -> {
			String args = call.argumentsJson();
			String url = args.contains("82075") ? current : args.contains("74528") ? withdrawn : older;
			fetched.add(url);
			if (url.equals(current)) {
				return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("iso-c-2024.txt");
			}
			if (url.equals(withdrawn)) {
				return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("iso-c-2018.txt");
			}
			return "URL: " + older + "\nHTTP status: 200\nContent-Type: text/html\nTitle: ISO/IEC 9899:2011\n\nISO/IEC 9899:2011 Programming languages C Status : Withdrawn";
		});
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("C latest version");
		assertTrue(answer.startsWith("C23 (ISO/IEC 9899:2024) is the latest current release"), answer + "\nfetched=" + fetched);
		assertTrue(fetched.contains(current), "the replacement named by the withdrawn page was not fetched: " + fetched);
	}

	@Test
	void cSkipsCppStandardPagesByTheirSearchTitle() {
		// 2026-11-25 12:22: the search returned two C++ standard pages (ISO/IEC 14882) before the C one.
		// The app fetched both C++ pages first and had no fetch left for the 2024 edition the C page links.
		String cpp2020 = "https://www.iso.org/standard/79358.html";
		String cpp2024 = "https://www.iso.org/standard/83626.html";
		String withdrawn = "https://www.iso.org/standard/74528.html";
		String current = "https://www.iso.org/standard/82075.html";
		java.util.concurrent.atomic.AtomicInteger modelCalls = new java.util.concurrent.atomic.AtomicInteger();
		ChatModel model = scriptedModel(messages -> modelCalls.getAndIncrement() == 0
				? new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("s1", "web_search", "{\"query\":\"C latest version\"}")))
				: new ModelResponse("C17 is the latest version."));
		Tool search = tool("web_search", call -> "Search engine: test\nQuery: q\nResults: 3\n\n1. ISO/IEC 14882:2020 - Programming languages — C++\nURL: " + cpp2020
				+ "\n\n2. ISO/IEC 14882:2024 - Programming languages — C++\nURL: " + cpp2024 + "\n\n3. ISO/IEC 9899:2018 - Information technology — Programming languages — C\nURL: " + withdrawn);
		List<String> fetched = new java.util.ArrayList<>();
		Tool fetch = tool("web_fetch", call -> {
			String args = call.argumentsJson();
			String url = args.contains("82075") ? current : args.contains("74528") ? withdrawn : args.contains("83626") ? cpp2024 : cpp2020;
			fetched.add(url);
			if (url.equals(current)) {
				return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("iso-c-2024.txt");
			}
			if (url.equals(withdrawn)) {
				return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("iso-c-2018.txt");
			}
			return "URL: " + url + "\nHTTP status: 200\nContent-Type: text/html\nTitle: ISO/IEC 14882 - Programming languages — C++\n\nISO/IEC 14882 Programming languages C++ Status : Published Normative references ISO/IEC 9899:2018";
		});
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("C latest version");
		assertTrue(answer.startsWith("C23 (ISO/IEC 9899:2024) is the latest current release"), answer + "\nfetched=" + fetched);
		assertEquals(List.of(withdrawn, current), fetched, "the C page first, then the edition it links; no C++ page");
	}

	/** Replays "Android latest version" from 2026-11-25 12:34 with the real captured searches and pages. */
	private static String androidRun(String confirmingSearchResults, List<String> queries, List<String> fetched) {
		return androidRun(confirmingSearchResults, queries, fetched, args -> args.contains("9to5google")
				? "URL: " + com.java.ai.cli.version.IndependentReportsTest.NINE_TO_FIVE + "\nHTTP status: 200\nContent-Type: text/html\nTitle: Android 17 rolling out\n\n"
						+ com.java.ai.cli.version.IndependentReportsTest.NINE_TO_FIVE_PAGE + " The update brings new features to Pixel 8 and later devices."
				: null);
	}

	private static String androidRun(String confirmingSearchResults, List<String> queries, List<String> fetched, java.util.function.Function<String, String> newsPages) {
		String wiki = "https://en.wikipedia.org/wiki/Android_(operating_system)";
		java.util.concurrent.atomic.AtomicInteger modelCalls = new java.util.concurrent.atomic.AtomicInteger();
		ChatModel model = scriptedModel(messages -> modelCalls.getAndIncrement() == 0
				? new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("s1", "web_search", "{\"query\":\"Android latest version\"}")))
				: new ModelResponse("Android 14 is the latest version."));
		Tool search = tool("web_search", call -> {
			String args = call.argumentsJson();
			queries.add(args);
			if (args.contains("site:")) {
				return confirmingSearchResults;
			}
			return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage(args.contains("official current source") ? "android-search-official.txt" : "android-search-latest.txt");
		});
		Tool fetch = tool("web_fetch", call -> {
			String args = call.argumentsJson();
			fetched.add(args);
			if (args.contains("Android_(operating_system)")) {
				return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("android-wikipedia.txt");
			}
			if (args.contains("security/bulletin")) {
				return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("android-source-bulletin.txt");
			}
			if (args.contains("setup/download")) {
				return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("android-source-download.txt");
			}
			String news = newsPages.apply(args);
			return news != null ? news : "URL: https://example.com/\nHTTP status: 404\nContent-Type: text/html\n\nNot found";
		});
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		assertTrue(wiki.contains("Android"));
		return agent.chat("Android latest version");
	}

	@Test
	void androidIsConfirmedByANewsReportAfterWikipedia() {
		// Wikipedia's infobox says Android 17; the app searches the news sites for "Android 17" and a
		// 9to5Google report agrees. (In the real run Wikipedia used the last fetch and the app gave up.)
		List<String> queries = new java.util.ArrayList<>();
		List<String> fetched = new java.util.ArrayList<>();
		String answer = androidRun("Search engine: test\nQuery: q\nResults: 1\n\n1. Android 17 is now rolling out to Pixel phones\nURL: " + com.java.ai.cli.version.IndependentReportsTest.NINE_TO_FIVE,
				queries, fetched);
		assertTrue(answer.startsWith("Android 17 is the latest stable release according to independent reports"), answer + "\nqueries=" + queries + "\nfetched=" + fetched);
		assertTrue(answer.contains("wikipedia.org") && answer.contains("9to5google.com"), answer);
		String confirming = queries.stream().filter(query -> query.contains("site:")).findFirst().orElseThrow(() -> new AssertionError(queries.toString()));
		assertTrue(confirming.contains("\\\"Android 17\\\" stable release") && confirming.contains("site:9to5google.com"), confirming);
	}

	@Test
	void androidFallsBackToWikipediaWhenNoNewsReportIsFound() {
		List<String> queries = new java.util.ArrayList<>();
		List<String> fetched = new java.util.ArrayList<>();
		String answer = androidRun("Search engine: test\nQuery: q\nResults: 0\n\nNo results.", queries, fetched);
		assertTrue(answer.startsWith("Android 17 is the latest stable release according to Wikipedia's infobox (\"Latest release: Android 17, June 16, 2026\")"),
				answer + "\nqueries=" + queries + "\nfetched=" + fetched);
		assertTrue(answer.contains("single source"), answer);
		assertTrue(queries.stream().anyMatch(query -> query.contains("site:")), "a confirming search must be tried first: " + queries);
	}

	@Test
	void aBetaArticleDoesNotConfirmTheStableRelease() {
		// 2026-11-25 17:00, real pages: the news search returned an Android 17 Beta 4.1 article ("ready to
		// hit stable Android 17", June 1) and an Android 15 QPR2 page. Neither confirms stable Android 17, so
		// the answer is the labelled Wikipedia-only fallback, not "according to independent reports".
		List<String> queries = new java.util.ArrayList<>();
		List<String> fetched = new java.util.ArrayList<>();
		String answer = androidRun(com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("android-search-news.txt"), queries, fetched,
				args -> args.contains("android-17-beta-4-1") ? com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("android-authority-beta.txt")
						: args.contains("android-15-qpr2") ? com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("android-9to5-qpr2.txt") : null);
		assertTrue(answer.startsWith("Android 17 is the latest stable release according to Wikipedia's infobox"), answer + "\nfetched=" + fetched);
		assertTrue(answer.contains("https://en.wikipedia.org/wiki/Android_(operating_system)"), "the source link must keep its closing parenthesis: " + answer);
	}

	/** Replays "Android latest version" from 2026-11-25 18:51: both searches returned only "Android version history". */
	private static String android1851(boolean articleAddressWorks, List<String> queries, List<String> fetched) {
		String features = "https://www.android.com/articles/android-16-features";
		java.util.concurrent.atomic.AtomicInteger modelCalls = new java.util.concurrent.atomic.AtomicInteger();
		ChatModel model = scriptedModel(messages -> switch (modelCalls.getAndIncrement()) {
		case 0 -> new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("s1", "web_search", "{\"query\":\"android latest version\"}")));
		case 1 -> new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("f1", "web_fetch", "{\"url\":\"" + features + "\"}")));
		default -> new ModelResponse("Android 16 is the latest version.");
		});
		Tool search = tool("web_search", call -> {
			String args = call.argumentsJson();
			queries.add(args);
			if (args.contains("site:en.wikipedia.org")) {
				// As if the article had been renamed: the old address fails, the search finds the new title.
				return "Search engine: test\nQuery: q\nResults: 2\n\n1. Android - Wikipedia\nURL: https://en.wikipedia.org/wiki/Android_(disambiguation)\n\n"
						+ "2. Android (mobile operating system) - Wikipedia\nURL: https://en.wikipedia.org/wiki/Android_(mobile_operating_system)";
			}
			if (args.contains("site:")) {
				return "Search engine: test\nQuery: q\nResults: 0\n\nNo results.";
			}
			return com.java.ai.cli.version.StructuredVersionEvidenceTest
					.realPage(args.contains("official current source") ? "android-search-official-1851.txt" : "android-search-latest-1851.txt");
		});
		Tool fetch = tool("web_fetch", call -> {
			String args = call.argumentsJson();
			fetched.add(args);
			if (args.contains("Android_(operating_system)")) {
				if (!articleAddressWorks) {
					return "URL: https://en.wikipedia.org/wiki/Android_(operating_system)\nHTTP status: 404\nContent-Type: text/html\n\nNot found";
				}
				return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("android-wikipedia.txt");
			}
			if (args.contains("Android_(mobile_operating_system)")) {
				return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("android-wikipedia.txt").replace("wiki/Android_(operating_system)", "wiki/Android_(mobile_operating_system)");
			}
			if (args.contains("Android_version_history")) {
				return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("android-wikipedia-version-history.txt");
			}
			if (args.contains("android-16-features")) {
				return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("android-com-16-features.txt");
			}
			return "URL: https://example.com/\nHTTP status: 404\nContent-Type: text/html\n\nNot found";
		});
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		return agent.chat("Android latest version");
	}

	@Test
	void androidFetchesTheArticleNamedInItsProfile() {
		// 18:51 and 19:09 the searches never returned "Android (operating system)"; the app refused.
		List<String> queries = new java.util.ArrayList<>();
		List<String> fetched = new java.util.ArrayList<>();
		String answer = android1851(true, queries, fetched);
		assertTrue(answer.startsWith("Android 17 is the latest stable release according to Wikipedia's infobox"), answer + "\nqueries=" + queries + "\nfetched=" + fetched);
		assertTrue(fetched.stream().anyMatch(url -> url.contains("Android_(operating_system)")), fetched.toString());
		assertTrue(queries.stream().noneMatch(query -> query.contains("site:en.wikipedia.org")), "no search needed when the address works: " + queries);
		assertEquals(1, queries.stream().filter(query -> query.contains("\\\"Android 17\\\" stable release site:9to5google.com")).count(),
				"one confirming news search, not repeated: " + queries);
	}

	@Test
	void androidSearchesForTheArticleWhenItsAddressFails() {
		// A renamed article: the profile's address answers 404, a search finds it.
		List<String> queries = new java.util.ArrayList<>();
		List<String> fetched = new java.util.ArrayList<>();
		String answer = android1851(false, queries, fetched);
		assertTrue(queries.stream().anyMatch(query -> query.contains("site:en.wikipedia.org \\\"Android (operating system)\\\"")), queries.toString());
		assertTrue(answer.startsWith("Android 17 is the latest stable release according to Wikipedia's infobox"), answer + "\nqueries=" + queries + "\nfetched=" + fetched);
	}

	@Test
	void anOldReleaseDateGetsANoteAndARecentOneDoesNot() {
		com.java.ai.cli.version.VersionProfile android = com.java.ai.cli.version.VersionProfiles.detect("Android latest version").profile();
		assertEquals("", ReleaseDates.cadenceNote(android, "June 16, 2026", java.time.LocalDate.of(2026, 11, 25)), "5 months: no note");
		assertEquals("", ReleaseDates.cadenceNote(android, "June 16, 2026", java.time.LocalDate.of(2027, 7, 15)), "13 months exactly: still within the margin");
		String late = ReleaseDates.cadenceNote(android, "June 16, 2026", java.time.LocalDate.of(2027, 8, 20));
		assertTrue(late.startsWith(" That release is over a year old, longer than Android's usual yearly gap"), late);
		assertTrue(ReleaseDates.cadenceNote(android, "June 16, 2026", java.time.LocalDate.of(2029, 1, 1)).contains("2 years old"));
		assertEquals("", ReleaseDates.cadenceNote(com.java.ai.cli.version.VersionProfiles.detect("Python latest version").profile(), "October 1, 2020", java.time.LocalDate.of(2026, 11, 25)),
				"no cadence in the profile: no note");
		assertEquals("", ReleaseDates.cadenceNote(android, "sometime in 2026", java.time.LocalDate.of(2028, 1, 1)), "unreadable date: no note");
	}

	@Test
	void pythonIsReadFromTheDownloadsPageNotASingleReleasePage() {
		// 2026-11-25 19:18, real search results: release pages for 3.13.17, 3.14.0 and 3.15.0 came before
		// python.org/downloads/. The app fetched python-31317, the model fetched python-3150, and
		// "The stable release of Python 3.15.0" was accepted; python.org/downloads/ offered 3.15.2.
		List<String> fetched = new java.util.ArrayList<>();
		java.util.concurrent.atomic.AtomicInteger modelCalls = new java.util.concurrent.atomic.AtomicInteger();
		ChatModel model = scriptedModel(messages -> switch (modelCalls.getAndIncrement()) {
		case 0 -> new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("s1", "web_search", "{\"query\":\"Python latest version\"}")));
		case 1 -> new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("f1", "web_fetch", "{\"url\":\"https://www.python.org/downloads/release/python-3150/\"}")));
		default -> new ModelResponse("\"The stable release of Python 3.15.0\"");
		});
		Tool search = tool("web_search", call -> com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("python-search-1918.txt"));
		Tool fetch = tool("web_fetch", call -> {
			String args = call.argumentsJson();
			fetched.add(args);
			if (args.contains("python-31317")) {
				return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("python-release-31317.txt");
			}
			if (args.contains("python-3150")) {
				return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("python-release-3150.txt");
			}
			if (args.matches(".*python\\.org/downloads/?\\\".*")) {
				return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("python-downloads.txt");
			}
			return "URL: https://example.com/\nHTTP status: 404\nContent-Type: text/html\n\nNot found";
		});
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("Python latest version");
		assertTrue(answer.contains("Python 3.15.2") && !answer.contains("3.15.0"), answer + "\nfetched=" + fetched);
		// The model chose python-3150 itself; the application's own fetches skip single-release pages.
		assertFalse(fetched.stream().anyMatch(url -> url.contains("python-31317")), "the application fetched a single-release page: " + fetched);
	}

	@Test
	void onlyTheProductsOwnWikipediaArticleCounts() {
		com.java.ai.cli.version.VersionSubject android = com.java.ai.cli.version.VersionProfiles.detect("Android latest version");
		assertTrue(SourceRanking.isMainWikipediaArticle(android, "https://en.wikipedia.org/wiki/Android_(operating_system)"));
		assertFalse(SourceRanking.isMainWikipediaArticle(android, "https://en.wikipedia.org/wiki/Android"), "a disambiguation page (2026-11-25 19:09)");
		assertFalse(SourceRanking.isMainWikipediaArticle(android, "https://en.wikipedia.org/wiki/Android_(disambiguation)"));
		assertTrue(SourceRanking.isMainWikipediaArticle(android, "https://en.wikipedia.org/wiki/Android_(mobile_operating_system)"), "a renamed article");
		assertFalse(SourceRanking.isMainWikipediaArticle(com.java.ai.cli.version.VersionProfiles.detect("Python latest version"),
				"https://en.wikipedia.org/wiki/Python_(programming_language)"), "no article named for Python");
		assertFalse(SourceRanking.isMainWikipediaArticle(android, "https://en.wikipedia.org/wiki/Android_version_history"));
		assertFalse(SourceRanking.isMainWikipediaArticle(android, "https://en.wikipedia.org/wiki/List_of_Android_smartphones"));
		assertFalse(SourceRanking.isMainWikipediaArticle(android, "https://www.android.com/wiki/Android"));
	}

	@Test
	void aModelAnswerFromWikipediaAloneIsStillRefused() {
		// Only the application's labelled single-source answer may rest on Wikipedia alone.
		String wikiPage = com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("android-wikipedia.txt");
		List<Message> history = List.of(Message.tool(wikiPage));
		String refused = ResearchAnswerGuard.guard("Android latest version", "Android 17 is the latest version.", history);
		assertFalse(refused.startsWith("Android 17"), refused);
		String labelled = "Android 17 is the latest stable release according to Wikipedia's infobox (\"Latest release: Android 17, June 16, 2026\"). No second independent report confirming it was found, so this rests on a single source.";
		assertEquals(labelled, ResearchAnswerGuard.guard("Android latest version", labelled, history));
	}

	@Test
	void aDatedQuestionGetsWebToolsOnTheFirstCall() {
		// 2026-11-25: "web tools withheld until research is authorized"; availableTools=0, memory answer.
		List<Integer> offered = new java.util.ArrayList<>();
		ChatModel model = new ChatModel() {
			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				offered.add(tools.size());
				return new ModelResponse("Voyager 1 is about 13.05 billion kilometres from Earth.");
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("ollama-local", "qwen2.5-coder:3b", "http://localhost:11434");
			}
		};
		Tool search = tool("web_search", call -> "Search engine: test\nQuery: q\nResults: 0\n\nNo results.");
		Tool fetch = tool("web_fetch", call -> "URL: https://example.com/\nHTTP status: 404\n\nNot found");
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("How far away is Voyager 1 from Earth on November 18 2026");
		assertFalse(offered.isEmpty());
		assertTrue(offered.get(0) > 0, "web tools must be offered on the first call: " + offered);
		assertFalse(answer.contains("13.05 billion"), "an unverified memory answer must not pass: " + answer);
	}

	@Test
	void fifaFetchesFromTheRecoverySearchAfterAnUnsupportedAnswer() {
		// 2026-11-25 17:45 (real searches and list page): the model fetched a winners-list page from an
		// untrusted site; its answer failed the claim check; the app's second search found FIFA's final report,
		// CBS, BBC and NPR, but nothing from it was fetched, so the turn ended "couldn't verify".
		String report = "https://www.fifa.com/en/tournaments/mens/worldcup/canadamexicousa2026/articles/spain-argentina-final-report-highlights";
		String list = "https://www.sportpreferred.com/football/fifa/fifa-world-cup-winners-list-1930-2026/16624";
		java.util.concurrent.atomic.AtomicInteger modelCalls = new java.util.concurrent.atomic.AtomicInteger();
		ChatModel model = scriptedModel(messages -> switch (modelCalls.getAndIncrement()) {
			case 0 -> new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("s1", "web_search", "{\"query\":\"fifa worldcup winner 2026\"}")));
			case 1 -> new ModelResponse("", List.of(new com.java.ai.cli.model.ToolCall("f1", "web_fetch", "{\"url\":\"" + list + "\"}")));
			default -> new ModelResponse("Morocco won the 2026 FIFA World Cup.");
		});
		List<String> queries = new java.util.ArrayList<>();
		Tool search = tool("web_search", call -> {
			queries.add(call.argumentsJson());
			return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage(call.argumentsJson().contains("final result match report") ? "fifa-search-match-report.txt" : "fifa-search-winner.txt");
		});
		List<String> fetched = new java.util.ArrayList<>();
		Tool fetch = tool("web_fetch", call -> {
			String args = call.argumentsJson();
			fetched.add(args);
			if (args.contains("sportpreferred")) {
				return com.java.ai.cli.version.StructuredVersionEvidenceTest.realPage("fifa-sportpreferred-list.txt");
			}
			if (args.contains("spain-argentina-final-report")) {
				return "URL: " + report + "\nHTTP status: 200\nContent-Type: text/html\nTitle: Spain 1-0 Argentina | World Cup 2026 report and highlights\n\n"
						+ "Spain won the FIFA World Cup 26 with a 1-0 victory over Argentina in the final at New York New Jersey Stadium on 19 July 2026.";
			}
			return "URL: https://example.com/\nHTTP status: 404\nContent-Type: text/html\n\nNot found";
		});
		Agent agent = new Agent(model, new ToolRegistry(List.of(search, fetch)), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
				new PrivacyFilter());
		String answer = agent.chat("Fifa worldcup winner 2026");
		assertTrue(answer.startsWith("Spain won the 2026 FIFA World Cup"), answer + "\nqueries=" + queries + "\nfetched=" + fetched);
		assertTrue(fetched.stream().anyMatch(args -> args.contains("spain-argentina-final-report")), "FIFA's report from the second search must be fetched: " + fetched);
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
				+ "Windows 11 requires a 64-bit CPU and must meet system requirements before installation.\n\n" + SourceCitations.APP_SOURCES_HEADER
				+ "\n\nPages fetched and inspected (1):\n- Download Windows 11\n  URL: " + com.java.ai.cli.version.StructuredVersionEvidenceTest.WINDOWS_URL
				+ "\n\nDistinct search results returned (2):\n1 also listed above as fetched page(s)\nOther returned results not fetched:\n- How to get the Windows 11 2026 Update"
				+ "\n  URL: https://blogs.windows.com/windowsexperience/2026/09/29/how-to-get-windows-11-2026-update/";
		String guarded = ResearchAnswerGuard.guard("windows latest version", answer, List.of(Message.tool(com.java.ai.cli.version.StructuredVersionEvidenceTest.WINDOWS_PAGE)));
		assertTrue(guarded.contains("couldn't verify the requested latest/current version"), guarded);
	}

	@Test
	void verifiedAnswerKeepsItsSourceList() {
		String answer = "Python 3.15.2 is the latest current release.\n\n" + SourceCitations.APP_SOURCES_HEADER + "\n\nPages fetched and inspected (1):\n- Download Python\n  URL: "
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

	static ChatModel scriptedModel(Function<List<Message>, ModelResponse> script) {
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

	static Tool tool(String name, Function<ToolCall, String> body) {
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
