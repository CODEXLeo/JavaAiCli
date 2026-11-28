package com.java.ai.cli.agent;

import com.java.ai.cli.version.GenericVersionEvidenceExtractor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class GenericVersionEvidenceExtractorTest {

	@Test
	void extractsVersionWhenVersionHasMultipleNumericComponents() {
		String source = "Java JDK latest stable release is 27.0.1.";
		assertEquals("27.0.1", GenericVersionEvidenceExtractor.extract("What is the latest stable Java JDK release?", source));
	}

	@Test
	void acceptsJdkReleaseStatementForAJavaVersionQuestion() {
		String source = "JDK 27 is the latest stable release. JDK 25 is the latest LTS release.";
		assertEquals("27", GenericVersionEvidenceExtractor.extract("What is the latest stable Java version?", source));
	}

	@Test
	void doesNotBorrowLatestReleaseClaimFromAnAdjacentProductSentence() {
		String source = "Spring Boot current stable release is 4.0.0. " + "Java JDK latest stable release is 27.0.1.";
		assertEquals("27.0.1", GenericVersionEvidenceExtractor.extract("What is the latest stable Java JDK release?", source));
	}

	@Test
	void doesNotTreatAnUnrelatedVersionAsTheLatestJavaRelease() {
		String source = "Spring Boot current stable release is 4.0.0.";

		assertNull(GenericVersionEvidenceExtractor.extract("What is the latest stable Java JDK release?", source));
	}
}