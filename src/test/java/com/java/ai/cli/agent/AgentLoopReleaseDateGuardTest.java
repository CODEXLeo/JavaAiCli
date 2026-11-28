package com.java.ai.cli.agent;

import com.java.ai.cli.agent.evidence.ClaimVerifier;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AgentLoopReleaseDateGuardTest {

	@Test
	void rejectsAnUpdateDeadlinePresentedAsAReleaseDate() {
		String answer = "JDK 27 was released in March 2027.";
		String fetchedPage = "JDK 27 is the latest release. " + "Updates for this release continue through March 2027.";
		assertTrue(ClaimVerifier.hasUnsupportedReleaseDateClaim(answer, fetchedPage));
	}

	@Test
	void acceptsReleaseDateOnlyWhenTheFetchedClauseSupportsIt() {
		String answer = "JDK 27 was released on September 15, 2026.";

		String fetchedPage = "JDK 27 was released on September 15, 2026, " + "and is the latest release.";

		assertFalse(ClaimVerifier.hasUnsupportedReleaseDateClaim(answer, fetchedPage));
	}
}