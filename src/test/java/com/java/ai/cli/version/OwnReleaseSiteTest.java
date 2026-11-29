package com.java.ai.cli.version;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * D-78, the 2026-11-29 13:36 second held-out run (gpt-6-luna): "latest docker version" was answered "Docker 26.1.1" from
 * a forums.docker.com thread and "Docker 5.8.1" from github.com/docker/compose/releases, both through the D-70 rule.
 */
class OwnReleaseSiteTest {

	private static String found(String url, String body) {
		return StructuredVersionEvidence.find(VersionProfiles.detect("latest docker version"), url, "URL: " + url + "\nHTTP status: 200\n\n" + body)
				.map(StructuredVersionEvidence.Finding::version).orElse(null);
	}

	@Test
	void aForumIsNotTheProductsReleasePage() {
		assertNull(found("https://forums.docker.com/t/docker-engine-release-cadence-vs-semver-major-version-numbers/141131",
				"At the time of writing 26.1.1 is the latest release, and 26.1.0 Released: April 22, 2024"));
	}

	@Test
	void aSiblingProjectUnderTheSameOrganisationIsNotTheProduct() {
		assertNull(found("https://github.com/docker/compose/releases", "Releases v5.8.1 Latest Compare v5.8.0"));
	}

	@Test
	void theProductsOwnRepositoryAndDocsHostStillCount() {
		assertEquals("29.10.1", found("https://github.com/moby/moby/releases", "Releases v29.10.1 Latest Compare v29.10.0"));
		assertEquals("29.10.1", found("https://docs.docker.com/engine/release-notes/latest/", "29.10.1 is the latest release. 29.10.0 Released: Nov 16, 2026"));
	}

	@Test
	void ownReleaseSiteRules() {
		VersionProfile docker = VersionProfiles.require("docker");
		assertFalse(docker.isOwnReleaseSite("https://forums.docker.com/t/x"));
		assertFalse(docker.isOwnReleaseSite("https://github.com/docker/compose/releases"));
		assertTrue(docker.isOwnReleaseSite("https://docs.docker.com/engine/release-notes/latest/"));
		assertTrue(docker.isOwnReleaseSite("https://github.com/moby/moby/releases"));
		assertTrue(VersionProfiles.require("kotlin").isOwnReleaseSite("https://kotlinlang.org/docs/releases.html"));
		assertFalse(VersionProfiles.require("kotlin").isOwnReleaseSite("https://discuss.kotlinlang.org/t/kotlin-2-4-21"));
		assertTrue(VersionProfile.isCommunityHost("https://discuss.gradle.org/t/a"));
	}
}
