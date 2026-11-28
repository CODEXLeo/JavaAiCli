package com.java.ai.cli.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Current-version results are filtered and ranked by the product's profile
 * (version-profiles.json: rejectUrlHints, releaseUrlHints, resultScores), not by
 * per-product code.
 */
class ProfileResultRankingTest {

	private static SearchManager manager(List<SearchResult> results) {
		SearchEngine engine = new SearchEngine() {

			@Override
			public String name() {
				return "test";
			}

			@Override
			public SearchResponse search(SearchRequest request) {
				return new SearchResponse("test", request.query(), results);
			}
		};
		return new SearchManager(List.of(engine), "test", 5);
	}

	@Test
	void javaReleasePageOutranksAThirdPartyArticleAndArchivesAreDropped() {
		List<SearchResult> results = List.of(new SearchResult("Java 27 is out: what's new in the latest release", "https://blog.example.com/java-27-latest-release", "The latest Java release, JDK 27."),
				new SearchResult("Java Archive Downloads - Java SE 8", "https://www.oracle.com/java/technologies/javase/javase8-archive-downloads.html/archive", "Latest Java SE 8 archive"),
				new SearchResult("JDK 27 GA Release", "https://jdk.java.net/27/", "JDK 27 is the current feature release, latest stable release."));
		List<SearchResult> ranked = manager(results).searchWithFallback("test", new SearchRequest("latest java version", 5)).results();
		assertEquals("https://jdk.java.net/27/", ranked.getFirst().url(), ranked.toString());
		assertFalse(ranked.stream().anyMatch(r -> r.url().contains("/archive")), ranked.toString());
	}

	@Test
	void pythonDownloadsPageRanksFirst() {
		List<SearchResult> results = List.of(new SearchResult("Python latest version explained", "https://news.example.com/python-latest", "Python 3.15 latest stable release is out."),
				new SearchResult("Download Python", "https://www.python.org/downloads/", "The latest Python 3 release: Python 3.15.0, stable release."));
		assertEquals("https://www.python.org/downloads/", manager(results).searchWithFallback("test", new SearchRequest("latest python version", 5)).results().getFirst().url());
	}
}
