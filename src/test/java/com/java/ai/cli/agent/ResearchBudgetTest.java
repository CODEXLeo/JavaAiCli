
package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.model.ToolResult;

class ResearchBudgetTest {

	@Test
	void allowsInitialSearch() {
		ResearchBudget budget = new ResearchBudget("latest Java GA release");
		var decision = budget.reserve(search("latest Java GA release"));
		assertTrue(decision.allowed());
		assertEquals(1, budget.searchCount());
	}

	@Test
	void blocksEquivalentSearchQueries() {
		ResearchBudget budget = new ResearchBudget("latest Java GA release");
		assertTrue(budget.reserve(search("latest Java GA release")).allowed());
		var duplicate = budget.reserve(search("  LATEST   Java GA release  "));
		assertFalse(duplicate.allowed());
		assertTrue(duplicate.reason().contains("duplicate"));
		assertEquals(1, budget.searchCount());
	}

	@Test
	void allowsSecondSearchWhenFirstSearchReturnsZeroResults() {
		ResearchBudget budget = new ResearchBudget("latest Java GA release");
		var first = search("latest Java GA release");
		assertTrue(budget.reserve(first).allowed());
		budget.record("web_search", ToolResult.success(first.id(), "web_search", "Search engine: google\n" + "Query: latest Java GA release\n" + "Results: 0\n\n" + "No search results were found."));
		var second = budget.reserve(search("official Java release announcement"));
		assertTrue(second.allowed());
		assertEquals(2, budget.searchCount());
	}

	@Test
	void blocksSecondSearchWhenExistingEvidenceIsAdequate() {
		ResearchBudget budget = new ResearchBudget("Java");
		var first = search("Java");
		assertTrue(budget.reserve(first).allowed());
		budget.record("web_search", ToolResult.success(first.id(), "web_search", "Search engine: google\n" + "Query: Java\n" + "Results: 2\n\n" + "1. Java official release"));
		var second = budget.reserve(search("Java release current"));
		assertFalse(second.allowed());
		assertEquals(1, budget.searchCount());
	}

	@Test
	void allowsOnlyTwoDistinctFetches() {
		ResearchBudget budget = new ResearchBudget("Java release");
		assertTrue(budget.reserve(fetch("https://example.org/java")).allowed());
		assertTrue(budget.reserve(fetch("https://example.org/releases")).allowed());
		var third = budget.reserve(fetch("https://example.org/another"));
		assertFalse(third.allowed());
		assertEquals(2, budget.fetchCount());
	}

	@Test
	void normalizesFetchUrlsAndIgnoresTrackingParameters() {
		ResearchBudget budget = new ResearchBudget("Java");
		assertTrue(budget.reserve(fetch("https://example.org/java?utm_source=first")).allowed());
		var duplicate = budget.reserve(fetch("https://EXAMPLE.org/java?utm_source=second"));
		assertFalse(duplicate.allowed());
		assertEquals(1, budget.fetchCount());
	}

	@Test
	void recordsFetchedPageMetadata() {
		ResearchBudget budget = new ResearchBudget("Java release information");
		ToolCall call = fetch("https://example.org/java");
		assertTrue(budget.reserve(call).allowed());
		budget.record("web_fetch", ToolResult.success(call.id(), "web_fetch", """
				URL: https://example.org/java
				HTTP status: 200
				Title: Java release information
				Updated: 2026-09-15

				Official Java release information is published here.
				"""));
		assertEquals(1, budget.evidence().size());
		var evidence = budget.evidence().getFirst();
		assertEquals("Java release information", evidence.title());
		assertEquals(200, evidence.httpStatus());
		assertEquals("2026-09-15", evidence.publicationDate());
		assertFalse(evidence.stale());
		assertTrue(evidence.assessment().equals("relevant_candidate") || evidence.assessment().equals("weak_question_overlap"));
	}

	@Test
	void flagsDifferentJavaMajorVersionsAsPotentialConflict() {
		ResearchBudget budget = new ResearchBudget("latest Java release");
		ToolCall first = fetch("https://example.org/first");
		assertTrue(budget.reserve(first).allowed());
		budget.record("web_fetch", ToolResult.success(first.id(), "web_fetch", """
				URL: https://example.org/first
				HTTP status: 200
				Title: Java release information

				Java 26 is the current release.
				"""));
		ToolCall second = fetch("https://example.org/second");
		assertTrue(budget.reserve(second).allowed());
		budget.record("web_fetch", ToolResult.success(second.id(), "web_fetch", """
				URL: https://example.org/second
				HTTP status: 200
				Title: Java release information

				Java 27 is the current release.
				"""));
		assertTrue(budget.hasConflictingEvidence());
	}

	@Test
	void doesNotFlagHistoricalVersionsOnOnePageAsAConflict() {
		ResearchBudget budget = new ResearchBudget("Java release history");
		ToolCall call = fetch("https://example.org/releases");
		assertTrue(budget.reserve(call).allowed());
		budget.record("web_fetch", ToolResult.success(call.id(), "web_fetch", """
				URL: https://example.org/releases
				HTTP status: 200
				Title: Java release history

				Java 25 was the current release last year.
				Java 26 is now the current release.
				The archive also documents Java 24 and Java 23.
				"""));
		assertFalse(budget.hasConflictingEvidence());
	}

	@Test
	void blocksRepeatedFetchEvenWhenFragmentDiffers() {
		ResearchBudget budget = new ResearchBudget("Java");
		assertTrue(budget.reserve(fetch("https://example.org/java#first")).allowed());
		assertFalse(budget.reserve(fetch("https://example.org/java#second")).allowed());
	}

	private ToolCall search(String query) {
		String escaped = query.replace("\\", "\\\\").replace("\"", "\\\"");
		return new ToolCall("search-" + query.hashCode(), "web_search", "{\"query\":\"" + escaped + "\"}");
	}

	private ToolCall fetch(String url) {
		String escaped = url.replace("\\", "\\\\").replace("\"", "\\\"");
		return new ToolCall("fetch-" + url.hashCode(), "web_fetch", "{\"url\":\"" + escaped + "\"}");
	}

	@Test
	void permitsExactlyOneRetryOfSameQueryAfterFailure() {
		ResearchBudget budget = new ResearchBudget("official Ollama tool calling");
		ToolCall first = search("official Ollama tool calling");
		assertTrue(budget.reserve(first).allowed());
		budget.record(first, ToolResult.failure(first.id(), "web_search", "Google anti-automation page; Bing returned zero results."));
		ToolCall retry = search("official Ollama tool calling");
		var retryDecision = budget.reserve(retry);
		assertTrue(retryDecision.allowed());
		assertTrue(retryDecision.reason().contains("retry after previous failed search"));
		assertEquals(2, budget.searchCount());
		budget.record(retry, ToolResult.failure(retry.id(), "web_search", "Google anti-automation page; Bing returned zero results."));
		var thirdAttempt = budget.reserve(search("official Ollama tool calling"));
		assertFalse(thirdAttempt.allowed());
		assertTrue(thirdAttempt.reason().contains("duplicate"));
		assertEquals(2, budget.searchCount());
	}

	@Test
	void doesNotPermitSameQueryRetryWhenFirstSearchSucceededWithResults() {
		ResearchBudget budget = new ResearchBudget("official Ollama tool calling");
		ToolCall first = search("official Ollama tool calling");
		assertTrue(budget.reserve(first).allowed());
		budget.record(first, ToolResult.success(first.id(), "web_search", """
				Search engine: google
				Query: official Ollama tool calling
				Results: 1

				1. Official Ollama tool calling documentation
				URL: https://docs.ollama.com/capabilities/tool-calling
				"""));
		var duplicate = budget.reserve(search("official Ollama tool calling"));
		assertFalse(duplicate.allowed());
		assertTrue(duplicate.reason().contains("duplicate"));
		assertEquals(1, budget.searchCount());
	}

	@Test
	void explicitlyInsufficientFetchedEvidenceAllowsOneDistinctFollowUpSearch() {
		ResearchBudget budget = new ResearchBudget("latest Java version");
		ToolCall first = search("Java official downloads");
		assertTrue(budget.reserve(first).allowed());
		budget.record(first, ToolResult.success(first.id(), "web_search",
				"Search engine: test\n" + "Query: Java official downloads\n" + "Results: 1\n\n" + "1. Java Downloads\n" + "URL: https://www.oracle.com/java/technologies/downloads/"));
		ToolCall fetch = fetch("https://www.oracle.com/java/technologies/downloads/");
		assertTrue(budget.reserve(fetch).allowed());
		budget.record(fetch, ToolResult.success(fetch.id(), "web_fetch",
				"URL: https://www.oracle.com/java/technologies/downloads/\n" + "HTTP status: 200\n" + "Title: Java Downloads | Oracle\n\n" + "Download the Java Development Kit."));
		assertTrue(budget.followUpSearchAllowed(), "A page that does not establish the requested version " + "should allow one targeted follow-up.");
		budget.markLastSearchAsInsufficient();
		assertTrue(budget.followUpSearchAllowed());
		assertTrue(budget.reserve(search("Java JDK latest stable release official release notes")).allowed());
		assertEquals(2, budget.searchCount());
		assertFalse(budget.followUpSearchAllowed(), "The per-turn search budget remains capped at two searches.");
	}
}
