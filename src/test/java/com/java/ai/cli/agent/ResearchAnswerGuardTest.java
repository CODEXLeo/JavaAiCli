package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.model.Message;

class ResearchAnswerGuardTest {

	private static String researchPage(String name) {
		try (java.io.InputStream in = ResearchAnswerGuardTest.class.getResourceAsStream("/research-pages/" + name)) {
			return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
		} catch (java.io.IOException exception) {
			throw new java.io.UncheckedIOException(exception);
		}
	}

	/*
	 * 2026-11-25, real Britannica page: "(born January 23, 1897, Cuttack ... —died
	 * August 18, 1945?, ...)". The death date counted as a second birth date and the
	 * answer was "conflicting birth-date claims".
	 */
	@Test
	void aDeathDateInTheSameSentenceIsNotABirthDate() {
		String answer = ResearchAnswerGuard.guard("Netaji Subhash Chandra Bose birthday", "He was born in 1897.", List.of(Message.tool(researchPage("netaji-britannica.txt"))));
		assertTrue(answer.startsWith("The fetched source explicitly supports the birth date as **23 January 1897**"), answer);
	}

	@Test
	void aBirthDateMustFollowItsOwnMarker() {
		String text = "Subhas Chandra Bose (born January 23, 1897, Cuttack, Orissa [now Odisha], India—died August 18, 1945?, Taihoku City)";
		assertTrue(ResearchAnswerGuard.followsBirthMarker(text, text.indexOf("January 23")));
		assertFalse(ResearchAnswerGuard.followsBirthMarker(text, text.indexOf("August 18")));
		String placed = "James Gosling was born in Calgary, Alberta, on May 19, 1955.";
		assertTrue(ResearchAnswerGuard.followsBirthMarker(placed, placed.indexOf("May 19")));
		String quickFacts = "Born: January 23, 1897, Cuttack Died: August 18, 1945";
		assertFalse(ResearchAnswerGuard.followsBirthMarker(quickFacts, quickFacts.indexOf("August 18")));
	}

	@Test
	void aRealConflictNamesEachDateAndItsSource() {
		String a = "URL: https://www.britannica.com/biography/Example-Person\nHTTP status: 200\nTitle: Example Person | Britannica\n\nExample Person (born March 1, 1900) was a writer.";
		String b = "URL: https://en.wikipedia.org/wiki/Example_Person\nHTTP status: 200\nTitle: Example Person - Wikipedia\n\nExample Person (born March 2, 1900) was a writer.";
		String answer = ResearchAnswerGuard.guard("Example Person birthday", "", List.of(Message.tool(a), Message.tool(b)));
		assertTrue(answer.contains("1 March 1900 (https://www.britannica.com/biography/Example-Person)") && answer.contains("2 March 1900 (https://en.wikipedia.org/wiki/Example_Person)"),
				answer);
	}

	@Test
	void recognizesReputableBirthDateReferenceAndGovernmentSources() {
		assertTrue(ResearchAnswerGuard.isTrustedBirthDateSourceUrl("https://www.britannica.com/biography/Subhas-Chandra-Bose"));
		assertTrue(ResearchAnswerGuard.isTrustedBirthDateSourceUrl("https://culture.gov.in/netaji-subhas-chandra-bose"));
		assertFalse(ResearchAnswerGuard.isTrustedBirthDateSourceUrl("https://www.studocu.com/in/document/example/history-project"));
	}

	@Test
	void replacesUnrelatedAnswerWithExplicitlySupportedNetajiBirthDate() {
		String fetchedPage = """
				URL: https://www.britannica.com/biography/Subhas-Chandra-Bose
				HTTP status: 200
				Content-Type: text/html
				Title: Subhas Chandra Bose biography

				Subhas Chandra Bose, popularly known as Netaji, was born
				on 23 January 1897 in Cuttack.
				""";
		String original = "The title Netaji was given to Subhas Chandra Bose by INA soldiers." + "\n\nSources (generated from this turn's actual web-tool results)" + "\n\nPages fetched and inspected (1):"
				+ "\n- [Subhas Chandra Bose biography](https://example.org/netaji)";
		String guarded = ResearchAnswerGuard.guard("netaji birthday. exact correct answer. search web", original, List.of(Message.tool(fetchedPage)));
		assertTrue(guarded.startsWith("The fetched source explicitly supports the birth date " + "as **23 January 1897**."));
		assertTrue(guarded.contains("Sources (generated from this turn's actual web-tool results)"));
		assertFalse(guarded.startsWith("The title Netaji"));
	}

	@Test
	void refusesToInventDateWhenFetchedPageDoesNotSupportOne() {
		String fetchedPage = """
				URL: https://example.org/netaji
				HTTP status: 200
				Content-Type: text/html
				Title: Why Bose was called Netaji

				The title Netaji was given to Subhas Chandra Bose by
				soldiers of the Indian National Army.
				""";
		String guarded = ResearchAnswerGuard.guard("netaji birthday search web", "He was born on 23 January 1897.", List.of(Message.tool(fetchedPage)));
		assertTrue(guarded.contains("couldn't verify the requested birth date"));
		assertFalse(guarded.contains("23 January 1897"));
	}

	@Test
	void acceptsExplicitJamesGoslingBirthDateDespiteNearbyUpdateDate() {
		String fetchedPage = """
				URL: https://www.computerhistory.org/profile/james-gosling/
				HTTP status: 200
				Content-Type: text/html
				Title: James Gosling biography

				James Gosling was born on May 19, 1955.
				This biography was updated in March 2027.
				""";
		String guarded = ResearchAnswerGuard.guard("james gosling birthday", "James Gosling was born in March 2027.", List.of(Message.tool(fetchedPage)));
		assertTrue(guarded.contains("**19 May 1955**"));
		assertFalse(guarded.contains("March 2027"));
	}

	@Test
	void rejectsBirthdayGreetingAndPublicationDateFromInstagram() {
		String fetchedPage = """
				URL: https://www.instagram.com/reel/example/
				HTTP status: 200
				Content-Type: text/html
				Title: Happy Birthday, James Gosling!

				Happy Birthday, James Gosling! We owe much to you
				for inventing Java in 1991.
				Published May 19, 2026.
				""";
		String guarded = ResearchAnswerGuard.guard("James Gosling birthday", "The fetched source states the birth date as 19 May 2026.", List.of(Message.tool(fetchedPage)));
		assertTrue(guarded.contains("couldn't verify the requested birth date"));
		assertFalse(guarded.contains("19 May 2026"));
	}

	@Test
	void rejectsBirthdayGreetingEvenWhenPersonNameAndDateAppearNearby() {
		String fetchedPage = """
				URL: https://example.org/social-post
				HTTP status: 200
				Content-Type: text/html
				Title: Happy birthday James Gosling

				Happy Birthday, James Gosling! Thank you for Java.
				The post was published on May 19, 2026.
				""";
		String guarded = ResearchAnswerGuard.guard("james gosling birthday", "James Gosling's birthday is May 19, 2026.", List.of(Message.tool(fetchedPage)));
		assertTrue(guarded.contains("couldn't verify the requested birth date"));
		assertFalse(guarded.contains("19 May 2026"));
	}

	@Test
	void requiresAllNameTokensInTheBirthPassage() {
		String fetchedPage = """
				URL: https://example.org/james-gosling
				HTTP status: 200
				Content-Type: text/html
				Title: James Gosling biography

				James Gosling worked at Sun Microsystems.
				Another person was born on January 22, 1941.
				""";
		String guarded = ResearchAnswerGuard.guard("james gosling birthday", "January 22, 1941.", List.of(Message.tool(fetchedPage)));
		assertTrue(guarded.contains("couldn't verify the requested birth date"));
	}

	@Test
	void failsClosedForUnverifiedBirthdayWhenNoSourceWasFetched() {
		String answer = "James Gosling was born on January 22, 1941.";
		String guarded = ResearchAnswerGuard.guard("James Gosling birthday", answer, List.of());
		assertTrue(guarded.contains("no reputable source was successfully fetched"));
		assertFalse(guarded.contains("January 22, 1941"));
	}

	@Test
	void honorsExplicitNoBrowseInstructionForBirthdayQuestions() {
		String answer = "He was born on January 22, 1941.";
		String guarded = ResearchAnswerGuard.guard("James Gosling birthday. Do not browse the web; answer from memory.", answer, List.of());
		assertEquals(answer, guarded);
	}

	@Test
	void acceptsJavaVersionOnlyWithExplicitStableGaEvidence() {
		String fetchedPage = """
				URL: https://www.oracle.com/java/technologies/downloads/
				HTTP status: 200
				Content-Type: text/html
				Title: Java Downloads | Oracle

				JDK 25 is the latest stable release and is generally available.
				JDK 26 Early Access is available for testing.
				""";
		String answer = "The latest stable Java release is JDK 25.\n" + "Source: https://www.oracle.com/java/technologies/downloads/";
		String guarded = ResearchAnswerGuard.guard("Java latest version", answer, List.of(Message.tool(fetchedPage)));
		assertEquals(answer, guarded);
	}

	@Test
	void rejectsJavaVersionListedWithoutStableOrGaEvidence() {
		String fetchedPage = """
				URL: https://www.oracle.com/java/technologies/downloads/
				HTTP status: 200
				Content-Type: text/html
				Title: Java Downloads | Oracle

				JDK 27 is listed on this downloads page.
				JDK 27 Early Access builds are available.
				""";

		String answer = "The latest version of Java is JDK 27.";
		String guarded = ResearchAnswerGuard.guard("Java latest version", answer, List.of(Message.tool(fetchedPage)));
		assertTrue(guarded.contains("couldn't verify the requested latest/current version"));
		assertFalse(guarded.contains("JDK 27"));
	}

	@Test
	void rejectsJavaEarlyAccessClaimAsLatestStableRelease() {
		String fetchedPage = """
				URL: https://www.oracle.com/java/technologies/downloads/
				HTTP status: 200
				Content-Type: text/html
				Title: Java Downloads | Oracle

				JDK 27 Early Access is the latest early access build.
				""";
		String guarded = ResearchAnswerGuard.guard("Java latest stable version", "The latest stable Java version is JDK 27.", List.of(Message.tool(fetchedPage)));
		assertTrue(guarded.contains("couldn't verify the requested latest/current version"));
		assertFalse(guarded.contains("JDK 27"));
	}

	@Test
	void rejectsWindowsInstallationInstructionsAsAnAnswerToLatestVersion() {
		String fetchedPage = """
				URL: https://www.microsoft.com/en-in/software-download/windows11
				HTTP status: 200
				Content-Type: text/html
				Title: Download Windows 11

				Download Windows 11. Check the installation requirements.
				Create installation media or download an ISO.
				""";

		String answer = """
				To install Windows 11, check your PC requirements.
				Download the ISO, create installation media, and run setup.
				""";
		String guarded = ResearchAnswerGuard.guard("Windows latest version", answer, List.of(Message.tool(fetchedPage)));
		assertTrue(guarded.contains("couldn't verify the requested latest/current version"));
		assertFalse(guarded.startsWith("To install Windows 11"));
	}

	@Test
	void rejectsAndroidPreviewWhenAskedForLatestStableVersion() {
		String fetchedPage = """
				URL: https://developer.android.com/latest-updates
				HTTP status: 200
				Content-Type: text/html
				Title: Android latest updates

				Android 17 Developer Preview is available for testing.
				""";
		String guarded = ResearchAnswerGuard.guard("Android latest stable version", "The latest stable version of Android is Android 17.", List.of(Message.tool(fetchedPage)));
		assertTrue(guarded.contains("couldn't verify the requested latest/current version"));
		assertFalse(guarded.contains("Android 17"));
	}

	@Test
	void acceptsPythonLatestReleaseWhenOfficialDownloadsEvidenceSupportsIt() {
		String fetchedPage = """
				URL: https://www.python.org/downloads/
				HTTP status: 200
				Content-Type: text/html
				Title: Download Python | Python.org

				Latest Python 3 Release - Python 3.15.1.
				""";
		String answer = "The latest Python release identified by the official " + "downloads page is Python 3.15.1.";
		String guarded = ResearchAnswerGuard.guard("Python latest version", answer, List.of(Message.tool(fetchedPage)));
		assertEquals(answer, guarded);
	}

	@Test
	void failsClosedWhenVersionResearchHasNoFetchedEvidence() {
		String guarded = ResearchAnswerGuard.guard("Java latest version", "The latest version is JDK 27.", List.of());
		assertTrue(guarded.contains("couldn't verify the requested latest/current version"));
		assertFalse(guarded.contains("JDK 27"));
	}

	@Test
	void leavesUnrelatedAnswersUnchanged() {
		assertEquals("A regular answer.", ResearchAnswerGuard.guard("What is Java?", "A regular answer.", List.of()));
		assertEquals("A regular answer.", ResearchAnswerGuard.guard("Who gave Bose the title Netaji?", "A regular answer.", List.of(Message.tool("Search engine: bing\nResults: 1"))));
	}

	@Test
	void acceptsStructuredBornFieldOnAReputableBiographyPage() {
		String fetchedPage = """
				URL: https://www.britannica.com/biography/Subhas-Chandra-Bose
				HTTP status: 200
				Content-Type: text/html
				Title: Subhas Chandra Bose | Biography, Death, & Legacy

				Born: 23 January 1897
				""";
		String guarded = ResearchAnswerGuard.guard("Netaji Subhas Chandra Bose birthday", "I couldn't verify the requested birth date.", List.of(Message.tool(fetchedPage)));
		assertTrue(guarded.contains("**23 January 1897**"));
	}

	@Test
	void rejectsDirectBirthClaimFromGenericHistoricalDateArchive() {
		String fetchedPage = """
				URL: https://takemeback.to/19-May-1956
				HTTP status: 200
				Content-Type: text/html
				Title: May 19, 1956, What happened that day? | TakeMeBack.to

				James Gosling was born on May 19, 1956.
				""";
		String guarded = ResearchAnswerGuard.guard("James Gosling birthday", "James Gosling was born on May 19, 1956.", List.of(Message.tool(fetchedPage)));
		assertTrue(guarded.contains("couldn't verify the requested birth date"));
		assertFalse(guarded.contains("**19 May 1956**"));
	}

	@Test
	void acceptsSpringBootReleaseFromCanonicalMavenMetadata() {
		String fetchedPage = """
				URL: https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot/maven-metadata.xml
				HTTP status: 200
				Content-Type: application/xml
				Title: Maven metadata for org.springframework.boot:spring-boot

				<metadata><groupId>org.springframework.boot</groupId><artifactId>spring-boot</artifactId><versioning><latest>4.2.0-SNAPSHOT</latest><release>4.1.2</release></versioning></metadata>
				""";

		String answer = "Maven Central metadata identifies Spring Boot 4.1.2 as the latest non-snapshot release.\n"
				+ "Source: https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot/maven-metadata.xml";
		assertEquals(answer, ResearchAnswerGuard.guard("Spring Boot latest version", answer, List.of(Message.tool(fetchedPage))));
	}

	@Test
	void acceptsJdkCurrentFeatureReleaseWording() {
		String fetchedPage = """
				URL: https://jdk.java.net/
				HTTP status: 200
				Content-Type: text/html
				Title: JDK Builds

				JDK 27 is the current feature release.
				""";
		String answer = "The official Java source identifies JDK 27 as the latest release.\n" + "Source: https://jdk.java.net/";
		assertEquals(answer, ResearchAnswerGuard.guard("Java latest version", answer, List.of(Message.tool(fetchedPage))));
	}
}