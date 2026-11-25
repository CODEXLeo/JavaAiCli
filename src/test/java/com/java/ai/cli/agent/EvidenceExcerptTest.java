package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class EvidenceExcerptTest {

	private static final String VOYAGER = "How far away is Voyager 1 from Earth on November 18 2026";

	private static String page(String name) throws IOException {
		try (InputStream in = EvidenceExcerptTest.class.getResourceAsStream("/research-pages/" + name)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	/*
	 * The real NASA release, captured 2026-11-25. Its answer starts at character
	 * 9,272, after the site menu; the first 4,200 or 3,000 characters held none of it.
	 */
	@Test
	void theAnswerBehindASiteMenuIsKept() throws IOException {
		String nasa = page("voyager-nasa-light-day.txt");
		assertTrue(nasa.indexOf("16.1 billion miles") > 4200, "fixture: the answer lies past the old cut");
		for (int limit : new int[] { 3000, 4200 }) {
			String excerpt = EvidenceExcerpt.of(VOYAGER, nasa, limit);
			assertTrue(excerpt.length() <= limit, "length " + excerpt.length() + " > " + limit);
			assertTrue(excerpt.startsWith("URL: https://www.nasa.gov/news-release/nasas-voyager-1-makes-history-reaching-one-light-day-from-earth/"), excerpt);
			assertTrue(excerpt.contains("HTTP status: 200"), excerpt);
			assertTrue(excerpt.contains("16.1 billion miles (25.9 billion kilometers)"), excerpt);
			assertTrue(excerpt.contains("reached one light-day from Earth on Nov. 18, 2026"), excerpt);
			assertTrue(excerpt.contains("at 2:16 a.m. PST (5:16 a.m. EST) Nov. 18."), "split inside a sentence: " + excerpt);
			assertTrue(!excerpt.contains("Georgia’s Pecan Belt"), "menu text was kept: " + excerpt);
		}
	}

	@Test
	void aShortPageIsReturnedUnchanged() {
		String page = "URL: https://example.org/\nHTTP status: 200\n\nShort page.";
		assertEquals(page, EvidenceExcerpt.of(VOYAGER, page, 4200));
	}

	@Test
	void distanceQuestionsLookForUnits() {
		Set<String> words = EvidenceExcerpt.keywords(VOYAGER);
		assertTrue(words.containsAll(List.of("voyager", "earth", "november", "nov", "18", "2026", "miles", "kilometers")), words.toString());
		assertTrue(!words.contains("how") && !words.contains("far"), words.toString());
	}
}
