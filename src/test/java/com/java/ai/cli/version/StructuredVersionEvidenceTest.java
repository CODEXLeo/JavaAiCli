package com.java.ai.cli.version;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Page texts below reproduce what the official pages contained on 2026-11-23,
 * flattened to one line the way HtmlTextExtractor does.
 */
public class StructuredVersionEvidenceTest {

	public static final String JAVA_INDEX_URL = "https://www.oracle.com/java/technologies/javase/jdk-relnotes-index.html";
	public static final String JAVA_INDEX = page(JAVA_INDEX_URL, "JDK Release Notes",
			"JDK Release Notes JDK Release Notes Current Java SE Versions: JDK 27 Release notes JDK 25 Release notes JDK 21 Release notes JDK 17 Release notes "
					+ "JDK 11 Release notes JDK 8 Release Notes Java SE Versions in sustaining support: JDK 26 Release notes JDK 24 Release notes JDK 23 Release notes");

	public static final String SPRING_URL = "https://spring.io/projects/spring-boot/";
	public static final String SPRING_PAGE = page(SPRING_URL, "Spring Boot",
			"Spring Boot makes it easy to create stand-alone, production-grade Spring based Applications that you can just run. Spring Boot 4.2.0 Overview Learn "
					+ "Talks Ahead Of Time and Native in Spring Boot 3.0 Mind the Gap: Jumping from Spring Boot 2.x to 3.x");

	public static final String GCC_URL = "https://gcc.gnu.org/";
	public static final String GCC_PAGE = page(GCC_URL, "GCC, the GNU Compiler Collection - GNU Project",
			"GCC, the GNU Compiler Collection News GCC 13.5 released [2026-09-11] GCC 16.2 released [2026-08-07] GCC 14.4 released [2026-06-26] "
					+ "GCC 15.3 released [2026-06-12] GCC 16.1 released [2026-04-30] GCC 15.2 released [2025-08-08] Supported Releases GCC 16.2 Status: 2026-08-07 "
					+ "(regression fixes & docs only). Development: GCC 17.0 Status: 2026-11-16 (general bugfixing).");

	public static final String ISO_URL = "https://www.iso.org/standard/82075.html";
	public static final String ISO_PAGE = page(ISO_URL, "ISO/IEC 9899:2024 - Information technology — Programming languages — C",
			"ISO/IEC 9899:2024 Information technology — Programming languages — C Status : Published (Edition 5, 2024) Publication date : 2024-10 "
					+ "International Standard published [60.60]");

	public static final String WINDOWS_URL = "https://www.microsoft.com/en-in/software-download/windows11?msockid=013a8ce08be36efd1c8494fa8ab56f18";
	public static final String WINDOWS_PAGE = page(WINDOWS_URL, "Download Windows 11",
			"Download Windows 11 (Current release: Windows 11 2026 Update l Version 26H2) Windows 11 Installation Assistant Create Windows 11 Installation Media "
					+ "Download Windows 11 Disk Image (ISO) for x64 devices Select the product language");

	public static final String PYTHON_URL = "https://www.python.org/downloads/";
	public static final String PYTHON_PAGE = page(PYTHON_URL, "Download Python | Python.org",
			"Download the latest source release Download Python 3.15.2 Download Python 3.15.2 Download Python 3.15.2 Or get the standalone installer for Python 3.15.2 "
					+ "Want to help test development versions of Python 3.16? Active Python releases Python version Maintenance status First released End of support "
					+ "Release schedule 3.16 pre-release Download 2027-10-06 (planned) 2032-10 PEP 826 3.15 bugfix Download 2026-10-09 2031-10 PEP 790");

	@Test
	void windowsCurrentReleaseLabelGivesTheVersionNotTheYear() {
		VersionSubject windows = VersionProfiles.detect("windows latest version");
		var found = StructuredVersionEvidence.find(windows, WINDOWS_URL, WINDOWS_PAGE).orElseThrow();
		assertEquals("26H2", found.version());
		assertEquals("Windows 11 version 26H2", StructuredVersionEvidence.displayName(windows, found.version()));
	}

	@Test
	void pythonDownloadButtonGivesTheCurrentRelease() {
		VersionSubject python = VersionProfiles.detect("python latest version");
		assertEquals("3.15.2", StructuredVersionEvidence.find(python, PYTHON_URL, PYTHON_PAGE).orElseThrow().version(), "3.16 is a pre-release and is not on a download button");
		String releaseUrl = "https://www.python.org/downloads/release/python-3141/";
		String releasePage = page(releaseUrl, "Python Release Python 3.14.1", "Python 3.14.1 Release date: Dec. 2, 2025 Download Python 3.14.1");
		assertTrue(StructuredVersionEvidence.find(python, releaseUrl, releasePage).isEmpty(), "a single-release page's button does not mean newest");
	}

	@Test
	void javaCurrentVersionsListGivesTheHighestCurrentFeatureRelease() {
		var found = StructuredVersionEvidence.find(VersionProfiles.detect("java latest version"), JAVA_INDEX_URL, JAVA_INDEX);
		assertEquals("27", found.orElseThrow().version(), "sustaining-support JDK 26 must not count, and 27 beats 25");
	}

	@Test
	void springProjectPageHeadingGivesTheCurrentVersion() {
		VersionSubject spring = VersionProfiles.detect("spring boot latest version");
		assertEquals("4.2.0", StructuredVersionEvidence.find(spring, SPRING_URL, SPRING_PAGE).orElseThrow().version());
		String blog = page("https://spring.io/blog/2026/06/10/spring-boot-4", "Blog", "Spring Boot 4.0.0 available now");
		assertTrue(StructuredVersionEvidence.find(spring, "https://spring.io/blog/2026/06/10/spring-boot-4", blog).isEmpty(), "heading rule is for project pages only");
	}

	@Test
	void releaseNewsUsesHighestVersionNotNewestDate() {
		VersionSubject gcc = VersionProfiles.detect("gcc latest version");
		assertFalse(gcc.isKnown());
		assertEquals("16.2", StructuredVersionEvidence.find(gcc, GCC_URL, GCC_PAGE).orElseThrow().version(), "13.5 is newest by date but is an old line; 17.0 is development");
	}

	@Test
	void singleOldAnnouncementIsNeverTreatedAsLatest() {
		VersionSubject gcc = VersionProfiles.detect("gcc latest version");
		String oldPost = page("https://gcc.gnu.org/news/gcc-12.html", "GCC 12", "GCC 12.1 released [2022-05-06]. Major new features ...");
		assertTrue(StructuredVersionEvidence.find(gcc, "https://gcc.gnu.org/news/gcc-12.html", oldPost).isEmpty());
	}

	@Test
	void releaseNewsOnAThirdPartySiteIsIgnored() {
		VersionSubject gcc = VersionProfiles.detect("gcc latest version");
		String blog = page("https://someblog.example/compilers", "Compilers", "GCC 16.2 released. GCC 99.0 released.");
		assertTrue(StructuredVersionEvidence.find(gcc, "https://someblog.example/compilers", blog).isEmpty());
	}

	@Test
	void previewVersionsAreIgnored() {
		VersionSubject gcc = VersionProfiles.detect("gcc latest version");
		String news = page(GCC_URL, "GCC", "GCC 17.0-rc1 released. GCC 16.2 released. GCC 16.1 released.");
		assertEquals("16.2", StructuredVersionEvidence.find(gcc, GCC_URL, news).orElseThrow().version());
	}

	@Test
	void isoPublishedEditionIsTheCurrentCStandard() {
		VersionSubject c = VersionProfiles.detect("C latest version");
		var found = StructuredVersionEvidence.find(c, ISO_URL, ISO_PAGE).orElseThrow();
		assertEquals("C23", found.version());
		assertEquals("C23 (ISO/IEC 9899:2024)", StructuredVersionEvidence.displayName(c, found.version()));
		String withdrawn = page("https://www.iso.org/standard/74528.html", "ISO/IEC 9899:2018", "ISO/IEC 9899:2018 Status : Withdrawn Publication date : 2018-06");
		assertTrue(StructuredVersionEvidence.find(c, "https://www.iso.org/standard/74528.html", withdrawn).isEmpty());
		assertTrue(StructuredVersionEvidence.sameVersion(c, "C17", "C18"));
	}

	@Test
	void bestPicksTheHighestAcrossPages() {
		VersionSubject java = VersionProfiles.detect("java latest version");
		String older = page("https://www.oracle.com/java/technologies/downloads/", "Downloads", "Current Java releases: JDK 25 downloads JDK 21 downloads");
		var best = StructuredVersionEvidence.best(java, List.of(Map.entry("https://www.oracle.com/java/technologies/downloads/", older), Map.entry(JAVA_INDEX_URL, JAVA_INDEX)));
		assertEquals("27", best.orElseThrow().version());
	}

	@Test
	void singleReleaseLinePagesAreNotEligible() {
		VersionSubject java = VersionProfiles.detect("java latest version");
		String url = "https://www.oracle.com/java/technologies/javase/21-0-13-0-2-relnotes.html";
		String page = page(url, "JDK 21", "Current JDK 21 releases: JDK 21.0.13 JDK 21.0.12");
		assertTrue(StructuredVersionEvidence.find(java, url, page).isEmpty());
	}

	@Test
	void androidAndWindowsWrongPagesAreRejected() {
		VersionProfile android = VersionProfiles.require("android");
		assertTrue(android.isRejected("https://developer.android.com/jetpack/androidx/versions/all-channel"), "Jetpack library versions are not Android OS versions");
		assertTrue(android.isReleasePage("https://developer.android.com/about/versions"));
		VersionProfile windows = VersionProfiles.require("windows");
		assertTrue(windows.isRejected("https://learn.microsoft.com/en-us/windows/release-health/release-information"), "that page is Windows 10");
		assertFalse(windows.isRejected("https://learn.microsoft.com/en-us/windows/release-health/windows11-release-information"));
		assertTrue(windows.isReleasePage("https://learn.microsoft.com/en-us/windows/release-health/windows11-release-information"));
	}

	public static String page(String url, String title, String body) {
		return "URL: " + url + "\nHTTP status: 200\nContent-Type: text/html\nTitle: " + title + "\n\n" + body;
	}

	// ----------------------------------------------- pages as your app fetched them

	/**
	 * Full web_fetch output saved by FetchProbe on 2026-11-24 (your app's own
	 * WebClient, user agent and HTML extractor), in src/test/resources/version-pages.
	 */
	public static String realPage(String name) {
		try (java.io.InputStream in = StructuredVersionEvidenceTest.class.getResourceAsStream("/version-pages/" + name)) {
			if (in == null) {
				throw new IllegalStateException("missing test resource version-pages/" + name);
			}
			return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
		} catch (java.io.IOException exception) {
			throw new java.io.UncheckedIOException(exception);
		}
	}

	@Test
	void goIsReadFromTheDatedReleaseHistory() {
		// "go1.27.4 (released 2026-11-10)" is the newest dated entry; 1.27.0 is only the major release.
		var found = StructuredVersionEvidence.find(VersionProfiles.detect("go latest version"), "https://go.dev/doc/devel/release", realPage("go-release-history.txt"));
		assertTrue(found.isPresent(), "no match on the real go.dev page");
		assertEquals("1.27.4", found.get().version());
	}

	@Test
	void cIsReadFromTheRealIsoPages() {
		// Real iso.org pages (fetched 2026-11-25 with the app's user agent, text from the app's extractor).
		// 82075: "Status : Published" and "Published (Edition 5, 2024)". 74528: "Status : Withdrawn"
		// and "New version available: ISO/IEC 9899:2024".
		VersionSubject c = VersionProfiles.detect("C latest version");
		var current = StructuredVersionEvidence.find(c, "https://www.iso.org/standard/82075.html", realPage("iso-c-2024.txt"));
		assertTrue(current.isPresent(), "no match on the real ISO/IEC 9899:2024 page");
		assertEquals("C23", current.get().version());
		assertTrue(StructuredVersionEvidence.find(c, "https://www.iso.org/standard/74528.html", realPage("iso-c-2018.txt")).isEmpty(), "the withdrawn 2018 edition was accepted");
	}

	@Test
	void cIsNotReadFromOtherStandardsThatCiteIt() {
		// 2026-11-25 12:05: the C++ standard's page (status Published) cites ISO/IEC 9899:2018 and was
		// answered as "C17 is the latest". Only a page whose title is the C standard counts.
		VersionSubject c = VersionProfiles.detect("C latest version");
		String cpp = page("https://www.iso.org/standard/83626.html", "ISO/IEC 14882:2024 - Programming languages — C++",
				"ISO/IEC 14882:2024 Programming languages — C++ Status : Published (Edition 7, 2024) Normative references: ISO/IEC 9899:2018, Programming languages — C");
		assertTrue(StructuredVersionEvidence.find(c, "https://www.iso.org/standard/83626.html", cpp).isEmpty(), "the C++ standard was read as C");
		String amendment = page("https://www.iso.org/standard/23909.html", "ISO/IEC 9899:1990/Amd 1:1995 - Programming languages — C — Amendment 1: C Integrity",
				"ISO/IEC 9899:1990/Amd 1:1995 Status : Published");
		assertTrue(StructuredVersionEvidence.find(c, "https://www.iso.org/standard/23909.html", amendment).isEmpty(), "an amendment was read as an edition");
	}

	@Test
	void rustIsReadFromTheAnnouncementList() {
		// 1.100.0 must beat 1.99.1: compared numerically, not as text.
		var found = StructuredVersionEvidence.find(VersionProfiles.detect("rust latest version"), "https://blog.rust-lang.org/releases/", realPage("rust-releases.txt"));
		assertTrue(found.isPresent(), "no match on the real blog.rust-lang.org page");
		assertEquals("1.100.0", found.get().version());
	}

	@Test
	void gccHomepageIsEvidenceDespiteItsOlderNewsLink() {
		// Real gcc.gnu.org text (2026-11-24): "GCC 13.5 released [2026-09-11] GCC 16.2 released
		// [2026-08-07] ..." and, at the end, "Older news | More news?".
		var found = StructuredVersionEvidence.find(VersionProfiles.detect("gcc latest version"), "https://gcc.gnu.org/", realPage("gcc-homepage.txt"));
		assertTrue(found.isPresent(), "the current homepage was treated as an archive");
		assertEquals("16.2", found.get().version());
	}

	@Test
	void gccNewsArchiveIsNotEvidence() {
		// gcc.gnu.org/news.html is the archive: newest entry GCC 15.1 (2025). It must not answer.
		var found = StructuredVersionEvidence.find(VersionProfiles.detect("gcc latest version"), "https://gcc.gnu.org/news.html", realPage("gcc-news-archive.txt"));
		assertFalse(found.isPresent(), "archive page answered: " + found);
	}

	/**
	 * learn.microsoft.com Windows 11 release information, flattened the way the
	 * app's HtmlTextExtractor flattens a table (every tag becomes a space). Row
	 * values from the page on 2026-11-24.
	 */
	public static final String WINDOWS_RELEASE_INFO_URL = "https://learn.microsoft.com/en-us/windows/release-health/windows11-release-information";
	public static final String WINDOWS_RELEASE_INFO = page(WINDOWS_RELEASE_INFO_URL, "Windows 11 - release information | Microsoft Learn",
			"Windows 11 release information In this article Windows 11 has an annual feature update cadence. Feature updates are released in the second half of the calendar year. "
					+ "Note Windows 11, version 26H1 is scoped to support new devices that started coming to market in early 2026 and is not designed as a feature update for existing devices. "
					+ "Windows 11 current versions by servicing option (All dates are listed in ISO 8601 format: YYYY-MM-DD) Servicing channels "
					+ "Version Servicing option Availability date End of updates: Home, Pro, Pro Education, and Pro for Workstations End of updates: Enterprise, Education, IoT Enterprise, and Enterprise multi-session Latest update Latest revision date Latest build "
					+ "26H2 General Availability Channel 2026-09-29 2028-10-10 2029-10-09 2026-11 D 2026-11-19 26300.10075 "
					+ "26H1 General Availability Channel 2026-02-10 2028-03-14 2029-03-13 2026-11 D 2026-11-19 28000.3620 "
					+ "25H2 General Availability Channel 2025-09-30 2027-10-12 2028-10-10 2026-11 D 2026-11-19 26200.10075 "
					+ "24H2 General Availability Channel 2024-10-01 End of updates 2027-10-12 2026-11 B 2026-11-10 26100.9974 "
					+ "Enterprise and IoT Enterprise LTSC editions Version Servicing option Availability date "
					+ "24H2 Long-Term Servicing Channel (LTSC) 2024-10-01 2029-10-09 2034-10-10 Windows 11 release history");

	@Test
	void windowsIsReadFromTheCurrentVersionsTable() {
		var found = StructuredVersionEvidence.find(VersionProfiles.detect("windows latest version"), WINDOWS_RELEASE_INFO_URL, WINDOWS_RELEASE_INFO);
		assertTrue(found.isPresent(), "no match on the release-information table");
		assertEquals("26H2", found.get().version());
		// Half-years compare as year then half, not as text or as zero.
		assertTrue(StructuredVersionEvidence.compare(VersionProfiles.detect("windows latest version"), "26H2", "26H1") > 0);
		assertTrue(StructuredVersionEvidence.compare(VersionProfiles.detect("windows latest version"), "25H2", "26H1") < 0);
	}

	@Test
	void gccReleaseTableGivesTheHighestVersionNotTheNewestRow() {
		// gcc.gnu.org/releases.html (2026-11-24) as a flattened table: sorted by date, so the
		// first row is the 13.5 maintenance release; the newest version is 16.2.
		String page = page("https://gcc.gnu.org/releases.html", "GCC Releases - GNU Project",
				"GCC Timeline The table is sorted by date. Please refer to our development plan for an alternative view of the release history. Release Release date "
						+ "GCC 13.5 September 11, 2026 GCC 16.2 August 7, 2026 GCC 14.4 June 26, 2026 GCC 15.3 June 12, 2026 GCC 16.1 April 30, 2026 GCC 15.2 August 8, 2025");
		var found = StructuredVersionEvidence.find(VersionProfiles.detect("GCC latest version"), "https://gcc.gnu.org/releases.html", page);
		assertTrue(found.isPresent(), "no match on the release table");
		assertEquals("16.2", found.get().version());
	}

	@Test
	void officialLatestLinkLeadsToTheLatestAnnouncement() {
		String landing = "https://blog.rust-lang.org/2026/11/12/Rust-1.100.0/";
		String page = "URL: " + landing + "\nRedirected-From: https://blog.rust-lang.org/releases/latest/\nHTTP status: 200\nContent-Type: text/html\nTitle: Announcing Rust 1.100.0 | Rust Blog\n\n"
				+ "Announcing Rust 1.100.0 Nov. 12, 2026 The Rust Release Team The Rust team is happy to announce a new version of Rust, 1.100.0.";
		var found = StructuredVersionEvidence.find(VersionProfiles.detect("Rust latest version"), landing, page);
		assertTrue(found.isPresent(), "no match on the page the latest link leads to");
		assertEquals("1.100.0", found.get().version());
		// The same page reached directly is a single announcement and proves nothing about "latest".
		String direct = page.replace("Redirected-From: https://blog.rust-lang.org/releases/latest/\n", "");
		assertFalse(StructuredVersionEvidence.find(VersionProfiles.detect("Rust latest version"), landing, direct).isPresent());
	}
}
