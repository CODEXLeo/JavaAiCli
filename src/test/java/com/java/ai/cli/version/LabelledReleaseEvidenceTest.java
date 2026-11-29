package com.java.ai.cli.version;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * D-70: official release pages that label or date a version without the product name next to it. The page texts
 * are cut from the 2026-11-29 held-out run (ollama-cloud), in which all five were refused.
 */
class LabelledReleaseEvidenceTest {

	private static String found(String question, String url, String body) {
		return StructuredVersionEvidence.find(VersionProfiles.detect(question), url, "URL: " + url + "\nHTTP status: 200\n\n" + body).map(StructuredVersionEvidence.Finding::version)
				.orElse(null);
	}

	@Test
	void kubernetesLatestReleaseLabelPerLineHighestWins() {
		assertEquals("1.37.2", found("current kubernetes version", "https://kubernetes.io/releases/",
				"Release History 1.37 Latest Release: 1.37.2 (released: 2026-10-13 ) End of Life: 2027-10-28 Patch Releases: 1.37.1 , 1.37.2 "
						+ "Complete 1.37 Schedule and Changelog View release details 1.36 Latest Release: 1.36.6 (released: 2026-10-13 ) End of Life: 2027-06-28"));
	}

	@Test
	void nodeLtsLabelBeatsAlphaLabel() {
		assertEquals("26.13.1", found("latest node.js version", "https://nodejs.org/en/about/previous-releases",
				"About Node.js Node.js Releases v26.13.1 Latest LTS v27.0.0-alpha.0.2.0 Latest Alpha Copyright OpenJS Foundation"));
	}

	@Test
	void kotlinDatedHistoryNotTheReleaseLineOrAnExampleSentence() {
		String page = "if we discover a security vulnerability and the latest Kotlin release is Kotlin 2.4.20, we release a bug fix version for Kotlin 2.4.20 only. "
				+ "Kotlin release line Release date End of support Latest release 2.4 June 3, 2026 December 3, 2027 2.4.21 "
				+ "Release history Build info Build highlights 2.4.21 Released: October 8, 2026 Release on GitHub A bug fix release. "
				+ "2.4.20 Released: September 7, 2026 Release on GitHub A tooling release. 2.5.20 : Planned for March 2027";
		assertEquals("2.4.21", found("Kotlin latest version", "https://kotlinlang.org/docs/releases.html", page));
	}

	@Test
	void mavenCurrentNotThePreviewOrTheJdkRequirement() {
		String page = "Apache Maven Current Maven 3.10.2 Previous Stable Maven 3.9.16 Preview Maven 4.0.0-rc-7 Maven Daemon Current Maven Daemon 1.0.6 "
				+ "Preview Maven Daemon 2.0.0-rc-3 Apache Maven 3.10.2 is the latest release. Maven 3.10+ requires JDK 8 or above";
		assertEquals("3.10.2", found("latest stable maven version", "https://maven.apache.org/download.cgi", page));
	}

	@Test
	void githubReleasesLatestBadgeNotTheReleaseCandidate() {
		assertEquals("9.9.3", found("What is the latest Gradle release?", "https://github.com/gradle/gradle/releases",
				"Releases Tags On this page 9.9.3 9.9.2 8.14.8 9.9.1 9.9.0 9.9.0 RC1 Releases 9.9.3 9.9.3 Latest Latest Compare"));
	}

	@Test
	void nothingWithoutALabelOrADate() {
		assertEquals(null, found("Kotlin latest version", "https://kotlinlang.org/docs/releases.html", "Kotlin 2.4.21 adds context parameters. Kotlin 2.4.20 added UUID."));
	}

	@Test
	void aReleaseLineOrATwoPartNumberIsNeverEnough() {
		assertEquals(null, found("Kotlin latest version", "https://kotlinlang.org/docs/releases.html", "Latest release 2.4 June 3, 2026. Latest: 2.5"));
	}

	@Test
	void previewLabelsAndPreviewVersionsAreSkipped() {
		assertEquals(null, found("latest node.js version", "https://nodejs.org/en/download",
				"v28.0.0 Latest Nightly v27.1.0-rc.1 Latest v27.0.0 Planned Latest beta 26.0.0"));
	}

	@Test
	void anArchivePageIsNotEvidence() {
		assertEquals(null, found("Kotlin latest version", "https://kotlinlang.org/news.html", "More current news 1.3.70 is the latest release. 1.3.61 Released: Dec 1, 2019"));
	}

	@Test
	void aPageThatIsNotAVersionSourceIsNotRead() {
		assertTrue(StructuredVersionEvidence.find(VersionProfiles.detect("current kubernetes version"), "https://www.zdnet.com/article/k8s",
				"URL: https://www.zdnet.com/article/k8s\nHTTP status: 200\n\nLatest Release: 1.99.0 (released: 2026-11-01)").isEmpty());
	}
}
