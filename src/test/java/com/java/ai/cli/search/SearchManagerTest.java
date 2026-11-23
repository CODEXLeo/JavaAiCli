package com.java.ai.cli.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.exception.SearchException;

class SearchManagerTest {

	@Test
	void defaultEngineShouldBeUsed() {
		SearchEngine engine = new FakeSearchEngine("google", request -> List.of(new SearchResult("Java documentation", "https://docs.oracle.com/", "Official Java documentation")));
		SearchManager manager = new SearchManager(List.of(engine), "google", 5);
		SearchResponse response = manager.search("java");
		assertEquals("google", response.engine());
		assertEquals("java", response.query());
	}

	@Test
	void explicitEngineShouldBeUsed() {
		SearchEngine google = new FakeSearchEngine("google", request -> List.of());
		SearchEngine bing = new FakeSearchEngine("bing", request -> List.of(new SearchResult("Java documentation", "https://docs.oracle.com/", "Official Java documentation")));
		SearchManager manager = new SearchManager(List.of(google, bing), "google", 5);
		SearchResponse response = manager.search("bing", "java");
		assertEquals("bing", response.engine());
	}

	@Test
	void unknownEngineShouldFail() {
		SearchManager manager = new SearchManager(List.of(new FakeSearchEngine("google", request -> List.of())), "google", 5);
		SearchException exception = assertThrows(SearchException.class, () -> manager.search("unknown", "java"));
		assertEquals("Unknown search engine: unknown", exception.getMessage());
	}

	@Test
	void googleFailureShouldFallBackToBing() {
		AtomicInteger googleCalls = new AtomicInteger();
		AtomicInteger bingCalls = new AtomicInteger();
		SearchEngine google = new SearchEngine() {

			@Override
			public String name() {
				return "google";
			}

			@Override
			public SearchResponse search(SearchRequest request) {
				googleCalls.incrementAndGet();
				throw new SearchException("Google is blocked");
			}
		};
		SearchEngine bing = new FakeSearchEngine("bing", request -> {
			bingCalls.incrementAndGet();
			return List.of(new SearchResult("Java SE 25 Release Notes", "https://docs.oracle.com/en/java/javase/25/release-notes/", "Release notes for Java SE 25"));
		});
		SearchManager manager = new SearchManager(List.of(google, bing), "google", 5);
		SearchResponse response = manager.searchWithFallback("google", new SearchRequest("Java 25 release notes", 5));
		assertEquals(1, googleCalls.get());
		assertEquals(1, bingCalls.get());
		assertEquals("bing", response.engine());
		assertFalse(response.isEmpty());
		assertEquals("Java SE 25 Release Notes", response.results().getFirst().title());
	}

	@Test
	void irrelevantGoogleResultsShouldTriggerBingFallback() {
		AtomicInteger bingCalls = new AtomicInteger();
		SearchEngine google = new FakeSearchEngine("google", request -> List.of(new SearchResult("Java Tutorial", "https://www.w3schools.com/java/", "General Java programming tutorial"),
				new SearchResult("Download Java", "https://www.java.com/download/", "Download Java software")));
		SearchEngine bing = new FakeSearchEngine("bing", request -> {
			bingCalls.incrementAndGet();
			return List.of(new SearchResult("Java SE 25 Release Notes", "https://docs.oracle.com/en/java/javase/25/release-notes/", "Java SE 25 release notes and changes"));
		});
		SearchManager manager = new SearchManager(List.of(google, bing), "google", 5);
		SearchResponse response = manager.searchWithFallback("google", new SearchRequest("Java 25 release notes", 5));
		assertEquals(1, bingCalls.get());
		assertEquals("bing", response.engine());
		assertFalse(response.isEmpty());
		assertTrue(response.results().getFirst().title().contains("Release Notes"));
	}

	@Test
	void unrelatedResultsShouldBeFilteredOut() {
		SearchEngine bing = new FakeSearchEngine("bing", request -> List.of(new SearchResult("Cooking recipes", "https://example.com/recipes", "Ideas for dinner")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("Java 25 release notes", 5));
		assertEquals("bing", response.engine());
		assertTrue(response.isEmpty());
	}

	@Test
	void javaVersionFallbackTargetsReleaseNotesRatherThanGenericDownloads() {
		AtomicReference<String> fallbackQuery = new AtomicReference<>();
		SearchEngine google = new SearchEngine() {

			@Override
			public String name() {
				return "google";
			}

			@Override
			public SearchResponse search(SearchRequest request) {
				throw new SearchException("Google is blocked");
			}
		};
		SearchEngine bing = new FakeSearchEngine("bing", request -> {
			fallbackQuery.set(request.query());
			return List.of(new SearchResult("Java SE 27 Release Notes", "https://docs.oracle.com/en/java/javase/27/release-notes/", "JDK 27 is the current feature release."));
		});
		SearchManager manager = new SearchManager(List.of(google, bing), "google", 5);
		SearchResponse response = manager.searchWithFallback("google", new SearchRequest("latest Java version", 5));
		assertTrue(fallbackQuery.get().contains("release notes"));
		assertFalse(fallbackQuery.get().contains("downloads"));
		assertEquals(1, response.results().size());
	}

	@Test
	void currentJavaVersionSearchRejectsArchiveAndApiDocsAndRanksReleaseNotesFirst() {
		SearchEngine bing = new FakeSearchEngine("bing",
				request -> List.of(new SearchResult("Java SE Downloads Archive", "https://www.oracle.com/java/technologies/downloads/archive/", "Archived Java releases and previous JDK versions"),
						new SearchResult("Java SE API Documentation", "https://docs.oracle.com/en/java/javase/25/docs/api/index.html", "Java SE API reference documentation"),
						new SearchResult("Java Downloads | Oracle", "https://www.oracle.com/java/technologies/downloads/", "Download the current Java SE Development Kit release"),
						new SearchResult("Java SE 27 Release Notes", "https://docs.oracle.com/en/java/javase/27/release-notes/", "JDK 27 is the current feature release; Java SE 27 release notes")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("latest Java version Oracle", 5));
		// Archive and API docs are rejected; the Oracle downloads landing page is kept
		// as a fetch candidate (it states the current and LTS JDK), ranked after the
		// release notes.
		assertEquals(2, response.results().size());
		assertEquals("Java SE 27 Release Notes", response.results().getFirst().title());
		assertEquals("Java Downloads | Oracle", response.results().get(1).title());
	}

	@Test
	void currentPythonVersionSearchRejectsThirdPartyPagesAndKeepsOfficialDownloads() {
		SearchEngine bing = new FakeSearchEngine("bing", request -> List.of(new SearchResult("Latest Python version", "https://example.com/python-latest", "Download the latest Python release"),
				new SearchResult("Download Python | Python.org", "https://www.python.org/downloads/", "Download the latest stable Python release for Windows, macOS, and Linux.")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("latest python version", 5));
		assertEquals(1, response.results().size());
		assertEquals("Download Python | Python.org", response.results().getFirst().title());
	}

	@Test
	void springbootWithoutSpaceShouldMatchOfficialSpringBootReleaseResults() {
		SearchEngine bing = new FakeSearchEngine("bing", request -> List.of(
				new SearchResult("Spring Boot 4.1 Release Highlights", "https://spring.io/blog/2026/10/01/spring-boot-4-1", "Spring Boot 4.1 release highlights and current stable release information.")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("latest springboot version", 5));
		assertEquals(1, response.results().size(), "Compound spelling should match the canonical Spring Boot title.");
		assertEquals("Spring Boot 4.1 Release Highlights", response.results().getFirst().title());
	}

	@Test
	void fifaTypoIsNormalizedAndChampionSynonymMatchesWinnerQuery() {
		AtomicReference<String> providerQuery = new AtomicReference<>();
		SearchEngine bing = new FakeSearchEngine("bing", request -> {
			providerQuery.set(request.query());
			return List.of(new SearchResult("Spain crowned champions at FIFA World Cup 2026", "https://www.fifa.com/en/tournaments/mens/worldcup/canadamexicousa2026/articles/final-report",
					"Spain beat Argentina in the 2026 FIFA World Cup final."));
		});
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("fifas 2026 winner", 5));
		assertEquals("FIFA World Cup 2026 winner", providerQuery.get());
		assertEquals("fifas 2026 winner", response.query(), "Keep the user's original query in the response.");
		assertEquals(1, response.results().size());
	}

	@Test
	void currentSpringBootQueryKeepsProjectPageButRejectsInitializr() {
		SearchEngine bing = new FakeSearchEngine("bing", request -> List.of(new SearchResult("Spring Boot", "https://spring.io/projects/spring-boot/", "Spring Boot 4.1.1 Overview"),
				new SearchResult("Spring Initializr", "https://start.spring.io/", "Create a Spring Boot project"),
				new SearchResult("Spring Boot 4.1 Release Highlights", "https://spring.io/blog/2026/10/01/spring-boot-4-1", "Spring Boot 4.1 release highlights and current stable release information.")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("springboot latest version", 5));
		// The project page marks the newest line "CURRENT GA", so it is a valid
		// candidate to fetch; Initializr is still rejected.
		assertEquals(2, response.results().size());
		assertTrue(response.results().stream().noneMatch(result -> result.url().contains("start.spring.io")));
		assertTrue(response.results().stream().anyMatch(result -> result.url().equals("https://spring.io/projects/spring-boot/")));
	}

	@Test
	void springBootQueryMentioningJavaIsNotFilteredWithJavaRules() {
		// Before: "java" in the query selected the Java filter, which rejects every
		// non-Oracle/OpenJDK host, so all Spring results were discarded.
		SearchEngine bing = new FakeSearchEngine("bing", request -> List.of(new SearchResult("Spring Boot", "https://spring.io/projects/spring-boot/", "Spring Boot 4.1.0 CURRENT GA"),
				new SearchResult("Java Downloads | Oracle", "https://www.oracle.com/java/technologies/downloads/", "Download the current JDK")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("spring boot latest version for java 21", 5));
		assertTrue(response.results().stream().anyMatch(result -> result.url().startsWith("https://spring.io/projects/spring-boot")), String.valueOf(response.results()));
		assertTrue(response.results().stream().noneMatch(result -> result.url().contains("oracle.com")), String.valueOf(response.results()));
	}

	@Test
	void genericOllamaHomepageShouldNotCountAsToolCallingDocumentationEvidence() {
		SearchEngine bing = new FakeSearchEngine("bing", request -> List.of(new SearchResult("Ollama documentation - Ollama", "https://docs.ollama.com/index",
				"Local models Download Ollama and run a model " + "on your computer. Browse the model " + "library for coding, vision, embeddings, " + "and more.")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("Ollama tool calling documentation", 5));
		assertTrue(response.isEmpty(), "A generic documentation homepage must not be treated " + "as evidence for tool calling");
	}

	@Test
	void specificOllamaToolCallingResultShouldPassRelevanceFilter() {
		SearchEngine bing = new FakeSearchEngine("bing",
				request -> List.of(new SearchResult("Ollama tool calling", "https://docs.ollama.com/capabilities/tool-calling", "Learn how to use tools with Ollama models.")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("Ollama tool calling documentation", 5));
		assertEquals(1, response.results().size());
		assertEquals("Ollama tool calling", response.results().getFirst().title());
	}

	@Test
	void fallbackShouldNotChangeDefaultEngine() {
		SearchEngine google = new FakeSearchEngine("google", request -> List.of());
		SearchEngine bing = new FakeSearchEngine("bing", request -> List.of(new SearchResult("Java 25 Release Notes", "https://docs.oracle.com/en/java/javase/25/release-notes/", "Java 25 release notes")));
		SearchManager manager = new SearchManager(List.of(google, bing), "google", 5);
		manager.searchWithFallback("google", new SearchRequest("Java 25 release notes", 5));
		assertEquals("google", manager.defaultEngine());
	}

	@Test
	void unknownDefaultEngineShouldFail() {
		assertThrows(SearchException.class, () -> new SearchManager(List.of(new FakeSearchEngine("google", request -> List.of())), "unknown", 5));
	}

	@Test
	void searxngShouldBeUsedWhenGoogleFailsAndBingResultsAreIrrelevant() {
		AtomicInteger googleCalls = new AtomicInteger();
		AtomicInteger bingCalls = new AtomicInteger();
		AtomicInteger searxngCalls = new AtomicInteger();
		SearchEngine google = new SearchEngine() {

			@Override
			public String name() {
				return "google";
			}

			@Override
			public SearchResponse search(SearchRequest request) {
				googleCalls.incrementAndGet();
				throw new SearchException("Google is blocked");
			}
		};
		SearchEngine bing = new FakeSearchEngine("bing", request -> {
			bingCalls.incrementAndGet();
			return List.of(new SearchResult("Cooking recipes", "https://example.com/recipes", "Ideas for dinner"));
		});
		SearchEngine searxng = new FakeSearchEngine("searxng", request -> {
			searxngCalls.incrementAndGet();
			return List.of(new SearchResult("Ollama tool calling", "https://docs.ollama.com/capabilities/tool-calling", "Learn how to use tools with Ollama models."));
		});
		SearchManager manager = new SearchManager(List.of(google, bing, searxng), "google", 5);
		SearchResponse response = manager.searchWithFallback("google", new SearchRequest("official Ollama tool calling documentation", 5));
		assertEquals(1, googleCalls.get());
		assertEquals(1, bingCalls.get());
		assertEquals(1, searxngCalls.get());
		assertEquals("searxng", response.engine());
		assertEquals(1, response.results().size());
		assertEquals("https://docs.ollama.com/capabilities/tool-calling", response.results().getFirst().url());
	}

	@Test
	void fallbackFailureShouldExplainWhyRawResultsWereRejected() {
		SearchEngine google = new SearchEngine() {

			@Override
			public String name() {
				return "google";
			}

			@Override
			public SearchResponse search(SearchRequest request) {
				throw new SearchException("Google is blocked");
			}
		};
		SearchEngine bing = new FakeSearchEngine("bing", request -> List.of(new SearchResult("Ollama documentation", "https://docs.ollama.com/", "General information about Ollama models.")));
		SearchEngine searxng = new SearchEngine() {

			@Override
			public String name() {
				return "searxng";
			}

			@Override
			public SearchResponse search(SearchRequest request) {
				throw new SearchException("SearXNG is unavailable");
			}
		};
		SearchManager manager = new SearchManager(List.of(google, bing, searxng), "google", 5);
		SearchException exception = assertThrows(SearchException.class, () -> manager.searchWithFallback("google", new SearchRequest("Ollama quantum tool orchestration mode", 5)));
		assertTrue(exception.getMessage().contains("1 raw result(s)"));
		assertTrue(exception.getMessage().contains("Bing relevance diagnostics"));
		assertTrue(exception.getMessage().contains("missingTokens"));
		assertTrue(exception.getMessage().contains("quantum"));
		assertTrue(exception.getMessage().contains("token coverage below 50%"));
		assertTrue(exception.getMessage().contains("SearXNG fallback also failed"));
	}

	@Test
	void explicitBingSearchShouldNotFallBackToSearxng() {
		AtomicInteger searxngCalls = new AtomicInteger();
		SearchEngine bing = new FakeSearchEngine("bing", request -> List.of(new SearchResult("Cooking recipes", "https://example.com/recipes", "Ideas for dinner")));
		SearchEngine searxng = new FakeSearchEngine("searxng", request -> {
			searxngCalls.incrementAndGet();
			return List.of(new SearchResult("Ollama tool calling", "https://docs.ollama.com/capabilities/tool-calling", "Learn how to use tools with Ollama models."));
		});
		SearchManager manager = new SearchManager(List.of(bing, searxng), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("Ollama tool calling documentation", 5));
		assertTrue(response.isEmpty());
		assertEquals(0, searxngCalls.get());
	}

	@Test
	void keepsOracleJavaDownloadsLandingPageAsFetchCandidate() {
		SearchEngine bing = new FakeSearchEngine("bing",
				request -> List.of(new SearchResult("Java Downloads | Oracle", "https://www.oracle.com/java/technologies/downloads/", "Download Java and choose an available package.")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("Java latest version", 5));
		// A candidate, not proof: the fetched page must still state the current JDK.
		assertEquals(1, response.results().size(), "Oracle's downloads landing page states the current JDK and must not be discarded at search time.");
	}

	@Test
	void acceptsOfficialJdkFeatureReleasePageAsASearchCandidate() {
		SearchEngine bing = new FakeSearchEngine("bing", request -> List.of(new SearchResult("JDK 27", "https://jdk.java.net/27/", "JDK 27 is the current feature release.")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("Java latest version", 5));
		assertEquals(1, response.results().size());
		assertEquals("JDK 27", response.results().getFirst().title());
	}

	@Test
	void genericCurrentVersionSearchRejectsUnrelatedResultsForWindows() {
		SearchEngine bing = new FakeSearchEngine("bing", request -> List.of(new SearchResult("A2A Protocol", "https://a2a-protocol.org/", "Protocol news and 2026 updates."),
				new SearchResult("Windows 11 release health", "https://learn.microsoft.com/en-us/windows/release-health/", "Windows 11 version 25H2 is the current release information page.")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("latest Windows OS version 2026", 5));
		assertEquals(1, response.results().size());
		assertEquals("Windows 11 release health", response.results().getFirst().title());
	}

	@Test
	void genericCurrentVersionSearchRecognizesSingleLetterCStandard() {
		SearchEngine bing = new FakeSearchEngine("bing", request -> List.of(new SearchResult("A2A Protocol", "https://a2a-protocol.org/", "A2A Protocol updates."),
				new SearchResult("C23 standard", "https://en.cppreference.com/w/c/23", "C23 is the latest published C language standard revision.")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("latest C version", 5));
		assertEquals(1, response.results().size());
		assertEquals("C23 standard", response.results().getFirst().title());
	}

	@Test
	void shortCLanguageVersionQueryAddsAuthoritativeStandardSearchTerms() {
		AtomicReference<String> providerQuery = new AtomicReference<>();
		SearchEngine bing = new FakeSearchEngine("bing", request -> {
			providerQuery.set(request.query());
			return List.of(new SearchResult("C23 standard", "https://en.cppreference.com/w/c/23", "C23 is the latest published C language standard revision."));
		});
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("latest C version", 5));
		// Short, unambiguous rewrite: a long suffix made engines return unrelated pages.
		assertTrue(providerQuery.get().contains("C programming language"), providerQuery.get());
		assertTrue(providerQuery.get().contains("ISO standard"), providerQuery.get());
		assertTrue(providerQuery.get().length() < 70, providerQuery.get());
		assertEquals("latest C version", response.query(), "The public response should preserve the original user query.");
		assertEquals(1, response.results().size());
	}

	@Test
	void genericCurrentVersionSearchRejectsPythonPageForCLanguageQuestion() {
		SearchEngine bing = new FakeSearchEngine("bing",
				request -> List.of(new SearchResult("Download Python | Python.org", "https://www.python.org/downloads/", "Latest Python 3 release Python 3.15.0.")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("latest C version", 5));
		assertTrue(response.isEmpty(), "A Python release page must not pass as a C language-standard result.");
	}

	@Test
	void researchInstructionFillerDoesNotPoisonEntityRelevance() {
		SearchEngine bing = new FakeSearchEngine("bing", request -> List.of(new SearchResult("Qwen - Alibaba Cloud", "https://qwen.ai/", "Qwen models are developed by Alibaba's Qwen team.")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("sure deep search web and find out who created qwen", 5));
		assertEquals(1, response.results().size());
		assertEquals("Qwen - Alibaba Cloud", response.results().getFirst().title());
	}

	@Test
	void searchAgainInstructionMustNotBecomeARequiredTopicToken() {
		SearchEngine bing = new FakeSearchEngine("bing",
				request -> List.of(new SearchResult("2026 FIFA World Cup winner", "https://www.fifa.com/", "Results and winner information for the 2026 FIFA World Cup.")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.searchWithFallback("bing", new SearchRequest("2026 FIFA World Cup winner. search again", 5));
		assertEquals(1, response.results().size());
		assertEquals("2026 FIFA World Cup winner", response.results().getFirst().title());
	}

	private interface ResultSupplier {

		List<SearchResult> get(SearchRequest request);
	}

	@Test
	void searchOperatorsAndDomainFragmentsMustNotPoisonRelevanceFiltering() {
		SearchEngine bing = new FakeSearchEngine("bing",
				request -> List.of(new SearchResult("Java Downloads | Oracle", "https://www.oracle.com/java/technologies/downloads/", "Download the current Java SE Development Kit release.")));
		SearchManager manager = new SearchManager(List.of(bing), "bing", 5);
		SearchResponse response = manager.search("bing", "site:oracle.com/java/technologies/downloads Java SE current release JDK");
		assertEquals(1, response.results().size());
		assertEquals("Java Downloads | Oracle", response.results().getFirst().title());
	}

	private static final class FakeSearchEngine implements SearchEngine {

		private final String name;
		private final ResultSupplier supplier;

		private FakeSearchEngine(String name, ResultSupplier supplier) {
			this.name = name;
			this.supplier = supplier;
		}

		@Override
		public String name() {
			return name;
		}

		@Override
		public SearchResponse search(SearchRequest request) {
			return new SearchResponse(name, request.query(), supplier.get(request));
		}
	}
}