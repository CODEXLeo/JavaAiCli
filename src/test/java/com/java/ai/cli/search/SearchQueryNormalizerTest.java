package com.java.ai.cli.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class SearchQueryNormalizerTest {

	@Test
	void removesAnswerAndSearchInstructionsButPreservesSubjectAndFact() {
		assertEquals("netaji birthday", SearchQueryNormalizer.normalize("netaji birthday. exact correct answer. search web"));
	}

	@Test
	void rejectsResultsThatMentionPersonButNotBirthDate() {
		List<SearchResult> results = List.of(new SearchResult("Why Subhas Chandra Bose was called Netaji", "https://example.org/netaji-title", "The title Netaji was given by soldiers of the INA."),
				new SearchResult("Netaji Subhas Chandra Bose Jayanti", "https://en.wikipedia.org/wiki/Netaji_Jayanti",
						"Netaji Jayanti is the birth anniversary of " + "Subhas Chandra Bose, observed on 23 January."));
		List<SearchResult> filtered = SearchQueryNormalizer.filterForIntent("netaji birthday", results);
		assertEquals(1, filtered.size());
		assertTrue(filtered.getFirst().title().contains("Jayanti"));
		assertFalse(filtered.getFirst().url().contains("netaji-title"));
	}

	@Test
	void doesNotApplyBirthDateFilteringToUnrelatedQueries() {
		List<SearchResult> results = List.of(new SearchResult("Netaji title history", "https://example.org/title", "A biography."));
		assertEquals(results, SearchQueryNormalizer.filterForIntent("Netaji title", results));
	}

	@Test
	void rejectsResultsThatMatchOnlyOneWordOfTheRequestedPersonName() {
		List<SearchResult> results = List.of(new SearchResult("James 1 NIV", "https://www.biblegateway.com/passage/?search=James+1", "James, a servant of God."),
				new SearchResult("James Gosling biography", "https://example.org/james-gosling", "James Gosling was born on May 19, 1955."));
		List<SearchResult> filtered = SearchQueryNormalizer.filterForIntent("james gosling birthday", results);
		assertEquals(1, filtered.size());
		assertTrue(filtered.getFirst().title().contains("James Gosling"));
	}

	@Test
	void excludesInstagramBirthdayPostsFromBirthDateCandidates() {
		List<SearchResult> results = List.of(new SearchResult("Happy Birthday, James Gosling!", "https://www.instagram.com/reel/example/", "Happy Birthday, James Gosling! Published May 19, 2026."),
				new SearchResult("James Gosling biography", "https://example.org/james-gosling", "James Gosling was born on May 19, 1955."));
		List<SearchResult> filtered = SearchQueryNormalizer.filterForIntent("james gosling birthday", results);
		assertEquals(1, filtered.size());
		assertEquals("https://example.org/james-gosling", filtered.getFirst().url());
	}

	@Test
	void returnsNoBirthDateCandidatesWhenOnlySocialMediaResultsExist() {
		List<SearchResult> results = List.of(new SearchResult("Happy Birthday, James Gosling!", "https://www.instagram.com/reel/example/", "Happy Birthday, James Gosling!"),
				new SearchResult("James Gosling birthday post", "https://www.facebook.com/example/", "Celebrating James Gosling on May 19."));

		List<SearchResult> filtered = SearchQueryNormalizer.filterForIntent("james gosling birthday", results);

		assertTrue(filtered.isEmpty());
	}

	@Test
	void rejectsNetajiInstitutionResultWhenAskedForBoseBirthday() {
		List<SearchResult> results = List.of(new SearchResult("Welcome to Netaji Subhas Open University", "https://www.wbnsou.ac.in/index_web.shtml", "Netaji Subhas Open University welcomes students."),
				new SearchResult("Subhas Chandra Bose | Biography", "https://www.britannica.com/biography/Subhas-Chandra-Bose", "Subhas Chandra Bose was born on 23 January 1897."));
		List<SearchResult> filtered = SearchQueryNormalizer.filterForIntent("Netaji Subhas Chandra Bose birthday", results);
		assertEquals(1, filtered.size());
		assertTrue(filtered.getFirst().title().contains("Biography"));
		assertFalse(filtered.getFirst().url().contains("wbnsou"));
	}
}