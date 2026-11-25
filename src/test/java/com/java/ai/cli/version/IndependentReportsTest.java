package com.java.ai.cli.version;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** Two trusted sites must agree on the highest stable version; betas and unknown sites do not count. */
public class IndependentReportsTest {

	private static final VersionSubject ANDROID = VersionProfiles.detect("Android latest version");
	public static final String AUTHORITY = "https://www.androidauthority.com/android-17-stable-rollout-features-3675016/";
	public static final String NINE_TO_FIVE = "https://9to5google.com/2026/06/10/android-17-stable-pixel/";
	public static final String AUTHORITY_PAGE = "Android 17 stable is officially here, starting with Google Pixels. Google has begun rolling out the update.";
	public static final String NINE_TO_FIVE_PAGE = "Android 17 is now rolling out to Pixel phones as a stable update, months after Android 17 Beta 1.";

	@Test
	void twoTrustedSitesAgreeing() {
		var found = IndependentReports.agreement(ANDROID, List.of(Map.entry(AUTHORITY, AUTHORITY_PAGE), Map.entry(NINE_TO_FIVE, NINE_TO_FIVE_PAGE)));
		assertTrue(found.isPresent());
		assertEquals("17", found.get().version());
		assertEquals(List.of(AUTHORITY, NINE_TO_FIVE), found.get().urls());
	}

	@Test
	void oneSiteIsNotEnough() {
		assertFalse(IndependentReports.agreement(ANDROID, List.of(Map.entry(AUTHORITY, AUTHORITY_PAGE))).isPresent());
		// Two articles on the same site are still one site.
		assertFalse(IndependentReports.agreement(ANDROID, List.of(Map.entry(AUTHORITY, AUTHORITY_PAGE), Map.entry("https://www.androidauthority.com/other/", AUTHORITY_PAGE))).isPresent());
	}

	@Test
	void betasUnknownSitesAndHigherClaimsBlockTheAnswer() {
		assertTrue(IndependentReports.statedStable(ANDROID, AUTHORITY, "Android 18 Beta 2 is now available for Pixel phones.").isEmpty(), "a beta is not stable");
		assertTrue(IndependentReports.statedStable(ANDROID, "https://devicefixes.com/blog/android-latest-version", AUTHORITY_PAGE).isEmpty(), "not a trusted site");
		// One trusted site claims a higher stable version: no agreement on the highest, so no answer.
		var conflicting = IndependentReports.agreement(ANDROID, List.of(Map.entry(AUTHORITY, AUTHORITY_PAGE), Map.entry(NINE_TO_FIVE, NINE_TO_FIVE_PAGE),
				Map.entry("https://www.theverge.com/x", "Android 18 is now rolling out to everyone.")));
		assertFalse(conflicting.isPresent(), "18 from one site vs 17 from two: fail closed");
	}

	@Test
	void latestVersionSentences() {
		assertEquals("17", IndependentReports.statedStable(ANDROID, "https://www.howtogeek.com/345250/whats-the-latest-version-of-android", "The latest version of Android is Android 17, released in June.").orElseThrow());
	}

	@Test
	void wikipediaInfoboxCountsAsOneSource() {
		// Real page, captured 2026-11-25: "Latest release Android 17 / June 16, 2026 ; 5 months ago".
		String wiki = "https://en.wikipedia.org/wiki/Android_(operating_system)";
		String page = StructuredVersionEvidenceTest.realPage("android-wikipedia.txt");
		var release = IndependentReports.wikipediaLatestRelease(ANDROID, wiki, page);
		assertTrue(release.isPresent(), "infobox not read");
		assertEquals("17", release.get().version());
		assertEquals("June 16, 2026", release.get().date());
		assertEquals(java.util.Optional.of("17"), IndependentReports.statedStable(ANDROID, wiki, page));
		// One source alone is not agreement; a news report stating the same version is.
		assertFalse(IndependentReports.agreement(ANDROID, List.of(Map.entry(wiki, page))).isPresent());
		var found = IndependentReports.agreement(ANDROID, List.of(Map.entry(wiki, page), Map.entry(NINE_TO_FIVE, NINE_TO_FIVE_PAGE)));
		assertTrue(found.isPresent());
		assertEquals("17", found.get().version());
		// Only Wikipedia's infobox: the same line on another site is not read.
		assertTrue(IndependentReports.wikipediaLatestRelease(ANDROID, "https://devicefixes.com/x", page).isEmpty());
		assertTrue(IndependentReports.wikipediaLatestRelease(ANDROID, wiki, "Latest preview Android 18 Beta 2 / October 1, 2026").isEmpty());
	}

	@Test
	void newsSitesForAConfirmingSearch() {
		assertTrue(IndependentReports.newsSites(ANDROID).contains("9to5google.com"));
		assertFalse(IndependentReports.newsSites(ANDROID).contains("wikipedia.org"), "Wikipedia is the source being confirmed");
		assertTrue(IndependentReports.newsSites(ANDROID).stream().allMatch(IndependentReports.TRUSTED_DOMAINS::contains));
	}

	@Test
	void preReleaseArticlesAndFutureWordingDoNotConfirm() {
		// Real Android Authority beta article (2026-11-25 capture): "ready to hit stable Android 17".
		assertTrue(IndependentReports.statedStable(ANDROID, "https://www.androidauthority.com/android-17-beta-4-1-3673266/", StructuredVersionEvidenceTest.realPage("android-authority-beta.txt"))
				.isEmpty());
		assertTrue(IndependentReports.statedStable(ANDROID, AUTHORITY, "Google scrambles to get things ready to hit stable Android 17 next month.").isEmpty());
		assertTrue(IndependentReports.statedStable(ANDROID, AUTHORITY, "Everything we know ahead of the stable Android 17 release.").isEmpty());
		// A real stable report still counts.
		assertEquals(java.util.Optional.of("17"), IndependentReports.statedStable(ANDROID, AUTHORITY, AUTHORITY_PAGE));
	}

	@Test
	void wikipediaCitationsOfOldHeadlinesDoNotCount() {
		// Real "Android version history" page (2026-11-25): its references cite "Android 4.1.2 rolling out for
		// Nexus 7" (2012), which was read as Wikipedia stating Android 4.1.2. It has no main "Latest release" field.
		assertTrue(IndependentReports.statedStable(ANDROID, "https://en.wikipedia.org/wiki/Android_version_history",
				StructuredVersionEvidenceTest.realPage("android-wikipedia-version-history.txt")).isEmpty());
		// The main article's infobox still counts.
		assertEquals(java.util.Optional.of("17"), IndependentReports.statedStable(ANDROID, "https://en.wikipedia.org/wiki/Android_(operating_system)",
				StructuredVersionEvidenceTest.realPage("android-wikipedia.txt")));
	}
}
