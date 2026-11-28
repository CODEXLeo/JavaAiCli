package com.java.ai.cli.version;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** D-67: Oracle's Java SE Support Roadmap names the LTS releases as a list. */
class LtsEvidenceListTest {

	private static final String ROADMAP = "https://www.oracle.com/java/technologies/java-se-support-roadmap.html";
	private static final VersionSubject JAVA = VersionProfiles.detect("latest LTS java version");

	@Test
	void theHighestListedLtsReleaseIsTheLatest() {
		String page = "For product releases after Java SE 8, Oracle will provide Long-Term-Support (LTS) on specific releases. Java SE 8, 11, 17, 21, and 25 are LTS releases. "
				+ "Oracle intends to make future LTS releases every two years meaning the next planned LTS release is Java 29 in September 2027.";
		assertEquals("25", LtsEvidence.find(JAVA, ROADMAP, page).orElseThrow().version());
	}

	@Test
	void aPlannedLtsAloneIsNotEvidence() {
		assertTrue(LtsEvidence.find(JAVA, ROADMAP, "The next planned LTS release is Java 29 in September 2027.").isEmpty());
	}

	@Test
	void twoItemListsWork() {
		assertEquals("21", LtsEvidence.find(JAVA, ROADMAP, "Java SE 17 and 21 are long-term support releases.").orElseThrow().version());
	}
}
