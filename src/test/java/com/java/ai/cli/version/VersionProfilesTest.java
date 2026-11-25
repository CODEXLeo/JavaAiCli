package com.java.ai.cli.version;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Subject detection and generic rules of the version-profile registry.
 */
class VersionProfilesTest {

	@Test
	void bundledRegistryLoadsWithUniqueIdsAndSelfDetectingProfiles() {
		List<VersionProfile> profiles = VersionProfiles.all();
		assertTrue(profiles.size() >= 15, "profiles: " + profiles.size());
		Set<String> ids = new HashSet<>();
		for (VersionProfile profile : profiles) {
			assertTrue(ids.add(profile.id()), "duplicate id " + profile.id());
			assertFalse(profile.versionSources().isEmpty(), profile.id() + " needs at least one version source");
			assertNotNull(profile.evidenceProduct(), profile.id() + " needs evidenceProduct");
		}
		for (String id : List.of("java", "spring-boot", "python", "android", "windows", "node", "ollama")) {
			assertTrue(VersionProfiles.byId(id).isPresent(), "missing " + id);
		}
	}

	@Test
	void detectsTheSubjectNotTheFirstProductMentioned() {
		Map<String, String> expected = Map.ofEntries(
				// Previously misclassified by first-match order.
				Map.entry("spring boot latest version for java 21", "spring-boot"), Map.entry("pandas latest version python", "GENERIC:pandas"),
				Map.entry("windows terminal latest version", "GENERIC:windows terminal"), Map.entry("kubernetes node version", "GENERIC:kubernetes node"),
				Map.entry("docker desktop latest version", "GENERIC:docker desktop"), Map.entry("latest c++ version", "GENERIC:c++"),
				// Ordinary phrasings.
				Map.entry("java latest version", "java"), Map.entry("latest java version", "java"), Map.entry("what is the latest version of python", "python"),
				Map.entry("latest jdk", "java"), Map.entry("springboot latest version", "spring-boot"), Map.entry("C latest version", "c"),
				Map.entry("latest version of node.js", "node"), Map.entry("Java 21 latest update", "java"), Map.entry("oracle java latest version", "java"),
				Map.entry("latest LTS java version", "java"), Map.entry("what's the current windows 11 version", "windows"), Map.entry("which python version is the latest", "python"),
				Map.entry("is java 25 the latest?", "java"), Map.entry("rust latest stable release", "rust"), Map.entry("golang latest version", "go"),
				Map.entry("current JDK feature release notes", "java"));
		expected.forEach((question, want) -> {
			VersionSubject subject = VersionProfiles.detect(question);
			String got = subject.isKnown() ? subject.profile().id() : "GENERIC:" + subject.productName();
			assertEquals(want, got, question);
		});
	}

	@Test
	void mentionedFollowsTheSubjectForDocumentationHosts() {
		assertEquals("ollama", VersionProfiles.mentioned("ollama tool calling documentation official").orElseThrow().id());
		assertEquals("spring-boot", VersionProfiles.mentioned("spring boot with java 21 configuration docs").orElseThrow().id());
		assertTrue(VersionProfiles.mentioned("pandas latest version python").isEmpty(), "pandas is not Python");
	}

	@Test
	void versionScopedUrls() {
		assertTrue(VersionProfiles.isVersionScopedUrl("https://jdk.java.net/24/"));
		assertTrue(VersionProfiles.isVersionScopedUrl("https://docs.python.org/3/whatsnew/3.13.html"));
		assertTrue(VersionProfiles.isVersionScopedUrl("https://nodejs.org/en/blog/release/v22.1.0"));
		assertTrue(VersionProfiles.isVersionScopedUrl("https://www.oracle.com/java/technologies/javase/24all-relnotes.html"));
		assertTrue(VersionProfiles.isVersionScopedUrl("https://docs.gradle.org/8.10/release-notes.html"));
		assertFalse(VersionProfiles.isVersionScopedUrl("https://spring.io/blog/2026/10/01/spring-boot-4-1"), "blog date segments are not versions");
		assertFalse(VersionProfiles.isVersionScopedUrl("https://docs.gradle.org/current/release-notes.html"));
		assertFalse(VersionProfiles.isVersionScopedUrl("https://www.python.org/downloads/"));
	}

	@Test
	void plausiblyOfficialSourcesForUnregisteredProducts() {
		VersionSubject pandas = VersionProfiles.detect("pandas latest version");
		assertTrue(VersionProfiles.isPlausiblyOfficial("https://pandas.pydata.org/", pandas));
		assertTrue(VersionProfiles.isPlausiblyOfficial("https://pypi.org/project/pandas/", pandas));
		assertTrue(VersionProfiles.isPlausiblyOfficial("https://github.com/pandas-dev/pandas/releases", pandas));
		assertFalse(VersionProfiles.isPlausiblyOfficial("https://medium.com/x/pandas-latest", pandas));
		assertFalse(VersionProfiles.isPlausiblyOfficial("http://pandas.pydata.org/", pandas), "HTTPS only");

		VersionSubject terminal = VersionProfiles.detect("windows terminal latest version");
		assertTrue(VersionProfiles.isPlausiblyOfficial("https://github.com/microsoft/terminal/releases", terminal));
		assertFalse(VersionProfiles.isPlausiblyOfficial("https://www.techblog.example/windows", terminal));
	}

	@Test
	void registeredProfilesUseTheirOwnSources() {
		VersionProfile java = VersionProfiles.require("java");
		assertTrue(java.isVersionSource("https://www.oracle.com/java/technologies/downloads/"));
		assertFalse(java.isVersionSource("https://www.oracle.com/java/technologies/downloads/archive/"), "archives are rejected");
		assertFalse(java.isVersionSource("https://example.com/java"));
		VersionProfile python = VersionProfiles.require("python");
		assertTrue(python.isVersionSource("https://www.python.org/downloads/"));
		assertFalse(python.isVersionSource("https://www.python.org/about/"), "path prefix /downloads is required");
		VersionProfile spring = VersionProfiles.require("spring-boot");
		assertFalse(spring.isVersionSource("https://start.spring.io/"));
		assertTrue(spring.isVersionSource("https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot/maven-metadata.xml"));
	}

	@Test
	void registrableDomains() {
		assertEquals("rust-lang.org", VersionProfiles.registrableDomain("https://blog.rust-lang.org/2026/x"));
		assertEquals("example.co.uk", VersionProfiles.registrableDomain("https://news.example.co.uk/a"));
		assertEquals("example.org", VersionProfiles.registrableDomain("https://example.org/a"));
	}

	@Test
	void customRegistryCanBeParsed() {
		List<VersionProfile> parsed = VersionProfiles.parse("""
				{"profiles":[{"id":"postgres","name":"PostgreSQL","subject":"\\\\b(?:postgres|postgresql)\\\\b",
				  "answerVersion":"\\\\bPostgreSQL\\\\s+(\\\\d+(?:\\\\.\\\\d+)?)\\\\b","evidenceProduct":"postgres(?:ql)?",
				  "versionSources":["postgresql.org"]}]}
				""");
		assertEquals(1, parsed.size());
		assertEquals("18.1", parsed.getFirst().claimedVersion("PostgreSQL 18.1 is current."));
		assertTrue(parsed.getFirst().isVersionSource("https://www.postgresql.org/support/versioning/"));
	}

	@org.junit.jupiter.api.Test
	void seriesPagesOfUnregisteredProducts() {
		VersionSubject gcc = VersionProfiles.detect("gcc latest version");
		org.junit.jupiter.api.Assertions.assertTrue(VersionProfiles.isSeriesPageUrl("https://gcc.gnu.org/gcc-16/", gcc));
		org.junit.jupiter.api.Assertions.assertTrue(VersionProfiles.isSeriesPageUrl("https://gcc.gnu.org/gcc-15/changes.html", gcc));
		org.junit.jupiter.api.Assertions.assertFalse(VersionProfiles.isSeriesPageUrl("https://gcc.gnu.org/releases.html", gcc));
		org.junit.jupiter.api.Assertions.assertFalse(VersionProfiles.isSeriesPageUrl("https://gcc.gnu.org/", gcc));
		// A dated announcement slug is not a series page.
		org.junit.jupiter.api.Assertions.assertFalse(VersionProfiles.isSeriesPageUrl("https://example.org/news/2026/08/07/gcc-16.2/", gcc));
		// Registered products declare their own scoped URLs; "windows-11" is a product page.
		org.junit.jupiter.api.Assertions.assertFalse(VersionProfiles.isSeriesPageUrl("https://www.microsoft.com/en-us/windows/windows-11", VersionProfiles.detect("windows latest version")));
	}
}
