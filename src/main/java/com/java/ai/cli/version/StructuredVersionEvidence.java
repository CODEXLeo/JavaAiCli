package com.java.ai.cli.version;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the current release from the <em>structure</em> of an official page
 * when the page never states it in a sentence.
 *
 * <p>
 * The sentence-based checks require wording such as "JDK 27 is the current
 * feature release". Real official pages usually communicate the same fact
 * through layout instead:
 * <ul>
 * <li><b>Current-versions list</b>: Oracle's JDK release-notes index has the
 * heading "Current Java SE Versions:" followed by "JDK 27 ... JDK 25 ... JDK 21
 * ..."; older lines are listed under "Java SE Versions in sustaining
 * support:".</li>
 * <li><b>Project-page heading</b>: spring.io/projects/spring-boot shows "Spring
 * Boot 4.2.0" as its heading; the "CURRENT GA" labels are drawn by JavaScript
 * and are not in the HTML.</li>
 * <li><b>Release-news list</b>: gcc.gnu.org lists "GCC 16.2 released
 * [2026-08-07]", "GCC 13.5 released [2026-09-11]", ... The newest
 * <em>date</em> can be a patch for an older line (13.5), so the highest
 * released <em>version</em> is used.</li>
 * <li><b>Current-release label</b>: microsoft.com/software-download/windows11
 * shows "(Current release: Windows 11 2026 Update l Version 26H2)".</li>
 * <li><b>Download button</b>: python.org/downloads shows "Download Python
 * 3.15.2" with no "latest" wording anywhere on the page.</li>
 * <li><b>ISO status</b>: iso.org marks the current edition of a standard
 * "Published" and superseded editions "Withdrawn". ISO/IEC 9899:2024 is
 * C23.</li>
 * </ul>
 *
 * <p>
 * Safety rules shared by every pattern: the page must be one of the product's
 * own sources (registered version source, or plausibly official for an
 * unregistered product), it must not be a single-release-line page, preview
 * versions are ignored, and the news rule needs at least two release entries so
 * that one old announcement can never count as "latest".
 * (D-54)
 */
public final class StructuredVersionEvidence {

	/** Where a version was found, for the answer text and for logs. */
	public record Finding(String version, String rule, String url) {
	}

	private static final Pattern CURRENT_LIST_HEADING = Pattern.compile("(?i)\\bcurrent\\s+(?:[\\p{L}\\p{N}.+#-]+\\s+){0,4}?(?:versions|releases)\\b\\s*:?");
	private static final Pattern LIST_END = Pattern
			.compile("(?i)\\b(?:sustaining|archived?|older|previous|unsupported|end[- ]of[- ]life|eol|not\\s+supported|no\\s+longer\\s+supported)\\b");
	private static final int LIST_WINDOW = 800;
	private static final Pattern CURRENT_RELEASE_LABEL = Pattern.compile("(?i)\\bcurrent\\s+release\\s*:\\s*([^()\\n]{1,120})");
	private static final Pattern LABELLED_VERSION = Pattern.compile("(?i)\\bversion\\s+(\\d{2}H[12]|\\d+(?:\\.\\d+){1,3})\\b");
	private static final Pattern PREVIEW_AFTER = Pattern.compile("(?i)^[\\s-]{0,3}(?:rc\\d*|beta|alpha|preview|snapshot|ea\\b|early[- ]access|release\\s+candidate|m\\d)");
	/**
	 * Marks a news archive page: it links forward to "More current news". Not
	 * "Older news" / "News archive": those are links a current page has to its
	 * archive (the gcc.gnu.org homepage ends with "Older news | More news?"), and
	 * matching them blocked the one page that states GCC 16.2.
	 */
	private static final Pattern NEWS_ARCHIVE = Pattern.compile("(?i)\\bmore\\s+current\\s+news\\b");
	private static final Pattern WINDOWS_CURRENT_TABLE = Pattern.compile("(?i)\\bWindows\\s+11\\s+current\\s+versions\\s+by\\s+servicing\\s+option\\b");
	private static final Pattern WINDOWS_TABLE_END = Pattern.compile("(?i)\\bLTSC\\b|Long-Term\\s+Servicing|\\bWindows\\s+11\\s+release\\s+history\\b");
	private static final Pattern WINDOWS_GA_ROW = Pattern.compile("(?i)(?<![\\w.])(\\d{2}H[12])[\\s|]+General\\s+Availability\\s+Channel\\b");
	private static final Pattern HALF_YEAR = Pattern.compile("(?i)(\\d{2})H([12])");
	private static final Pattern REDIRECTED_FROM = Pattern.compile("(?m)^Redirected-From:\\s*(\\S+)\\s*$");
	private static final Pattern LATEST_PATH = Pattern.compile("(?i)^https?://[^/?#]+(?:/[^?#]*)?/latest/?(?:[?#].*)?$");
	private static final Pattern TITLE_LINE = Pattern.compile("(?m)^Title:\\s*(.+)$");
	private static final Pattern ISO_C_EDITION_TITLE = Pattern.compile("(?i)^ISO/IEC\\s*9899\\s*:\\s*(\\d{4})(?!\\s*/)");
	/*
	 * Search APIs join the cells of ISO's "General information" table: "Status: PublishedPublication date: 2024-10Stage: ...". So the status word may end
	 * at a word boundary or where a capitalised word starts (case-sensitive, so "publishedx" still does not count). (D-65)
	 */
	private static final Pattern ISO_PUBLISHED = Pattern.compile("(?i:\\bstatus\\b\\W{0,5}published)(?:\\b|(?=[A-Z]))|(?i:\\bpublished\\s*\\(\\s*edition\\b)");
	private static final Pattern ISO_WITHDRAWN_STATUS = Pattern.compile("(?i:\\bstatus\\b\\W{0,5}withdrawn)(?:\\b|(?=[A-Z]))");
	/** ISO/IEC 9899 publication year to the name programmers use. */
	private static final Map<String, String> C_REVISIONS = Map.of("1990", "C90", "1999", "C99", "2011", "C11", "2018", "C17", "2024", "C23");

	private StructuredVersionEvidence() {
	}

	/**
	 * The version a single fetched page identifies through its structure, or
	 * empty.
	 *
	 * @param subject  what the question is about
	 * @param url      the fetched page's URL
	 * @param pageText the fetched tool output (header lines plus page text)
	 */
	public static Optional<Finding> find(VersionSubject subject, String url, String pageText) {
		if (subject == null || url == null || pageText == null || !isEligibleSource(subject, url)) {
			return Optional.empty();
		}
		if (subject.is("c")) {
			return isoCStandard(url, pageText);
		}
		Optional<Finding> stated = profileStatement(subject, url, pageText);
		if (stated.isPresent()) {
			return stated;
		}
		String product = productPattern(subject);
		if (product == null) {
			return Optional.empty();
		}
		if (subject.is("windows")) {
			Optional<Finding> table = windowsServicingTable(url, pageText);
			if (table.isPresent()) {
				return table;
			}
		}
		Optional<Finding> alias = latestAlias(product, url, pageText);
		if (alias.isPresent()) {
			return alias;
		}
		Optional<Finding> labelled = currentReleaseLabel(product, url, pageText);
		if (labelled.isPresent()) {
			return labelled;
		}
		Optional<Finding> listed = currentVersionsList(product, url, pageText);
		if (listed.isPresent()) {
			return listed;
		}
		Optional<Finding> heading = projectPageHeading(product, url, pageText);
		if (heading.isPresent()) {
			return heading;
		}
		Optional<Finding> button = downloadButton(product, url, pageText);
		if (button.isPresent()) {
			return button;
		}
		Optional<Finding> news = releaseNewsList(product, url, pageText);
		if (news.isPresent()) {
			return news;
		}
		Optional<Finding> history = releaseHistory(product, url, pageText);
		if (history.isPresent()) {
			return history;
		}
		/* Without the product's name beside it, the page itself must be one that can only be about this product. (D-78) */
		boolean ownPage = subject.isKnown() ? subject.profile().isOwnReleaseSite(url) : !VersionProfile.isCommunityHost(url);
		return ownPage ? labelledOrDatedRelease(url, pageText) : Optional.empty();
	}

	/** The highest version found across several pages, or empty. */
	public static Optional<Finding> best(VersionSubject subject, List<Map.Entry<String, String>> urlAndPageText) {
		Finding best = null;
		for (Map.Entry<String, String> page : urlAndPageText) {
			Optional<Finding> found = find(subject, page.getKey(), page.getValue());
			if (found.isPresent() && (best == null || compare(subject, found.get().version(), best.version()) > 0)) {
				best = found.get();
			}
		}
		return Optional.ofNullable(best);
	}

	/** True when two version strings name the same release ("v16.2" = "16.2", "C17" = "C18"). */
	public static boolean sameVersion(VersionSubject subject, String left, String right) {
		if (left == null || right == null) {
			return false;
		}
		if (subject != null && subject.is("c")) {
			return cYear(left) != null && cYear(left).equals(cYear(right));
		}
		return normalize(left).equals(normalize(right));
	}

	/** How the version should be written in an answer ("Java 27", "C23 (ISO/IEC 9899:2024)", "gcc 16.2"). */
	public static String displayName(VersionSubject subject, String version) {
		if (subject.is("c")) {
			return version + " (ISO/IEC 9899:" + cYear(version) + ")";
		}
		if (subject.is("windows") && version.matches("(?i)\\d{2}H[12]")) {
			return "Windows 11 version " + version.toUpperCase(Locale.ROOT);
		}
		String name = subject.isKnown() ? subject.profile().answerName() : subject.productName();
		return name + " " + version;
	}

	/**
	 * The product's own sentences for its current release, from its profile ("JDK 27 is the current feature
	 * release", "4.1.0 CURRENT GA"). The highest version any statement names on the page wins.
	 */
	private static Optional<Finding> profileStatement(VersionSubject subject, String url, String pageText) {
		if (!subject.isKnown()) {
			return Optional.empty();
		}
		String text = body(pageText);
		Finding best = null;
		for (VersionProfile.Statement statement : subject.profile().statements()) {
			for (String version : versions(statement.pattern(), text)) {
				if (best == null || compareNumeric(version, best.version()) > 0) {
					best = new Finding(version, statement.label(), url);
				}
			}
		}
		return Optional.ofNullable(best);
	}

	/**
	 * The newest long-term-support release the official pages name, at most {@code latest}; null when the
	 * product has no LTS statement or no page names one.
	 */
	public static String latestLts(VersionSubject subject, String latest, List<Map.Entry<String, String>> urlAndPageText) {
		if (!subject.isKnown() || subject.profile().ltsStatement() == null) {
			return null;
		}
		String best = null;
		for (Map.Entry<String, String> page : urlAndPageText) {
			if (!isEligibleSource(subject, page.getKey())) {
				continue;
			}
			for (String version : versions(subject.profile().ltsStatement(), body(page.getValue()))) {
				if ((latest == null || compareNumeric(version, latest) <= 0) && (best == null || compareNumeric(version, best) > 0)) {
					best = version;
				}
			}
		}
		return best;
	}

	// ----------------------------------------------------------------- rules

	static boolean isEligibleSource(VersionSubject subject, String url) {
		if (VersionProfiles.isSeriesPageUrl(url, subject)) {
			return false;
		}
		if (subject.isKnown()) {
			return subject.profile().isVersionSource(url) && !subject.profile().isVersionScoped(url);
		}
		return VersionProfiles.isPlausiblyOfficial(url, subject) && !VersionProfiles.isVersionScopedUrl(url);
	}

	private static String productPattern(VersionSubject subject) {
		if (subject.isKnown()) {
			return subject.profile().evidenceProduct();
		}
		List<String> tokens = subject.productTokens();
		if (tokens.isEmpty()) {
			return null;
		}
		return tokens.stream().map(Pattern::quote).collect(java.util.stream.Collectors.joining("\\s*"));
	}

	/** "(Current release: Windows 11 2026 Update l Version 26H2)" -> 26H2. */
	private static Optional<Finding> currentReleaseLabel(String product, String url, String text) {
		Matcher label = CURRENT_RELEASE_LABEL.matcher(text);
		while (label.find()) {
			String value = label.group(1);
			if (!Pattern.compile("(?i)\\b(?:" + product + ")\\b").matcher(value).find()) {
				continue;
			}
			Matcher version = LABELLED_VERSION.matcher(value);
			if (version.find()) {
				return Optional.of(new Finding(version.group(1), "labelled \"Current release\" on the official page", url));
			}
			/* No "Version X": accept a dotted version right after the product name, never a bare year. */
			Matcher dotted = Pattern.compile("(?i)\\b(?:" + product + ")\\s+v?(\\d+(?:\\.\\d+){1,3})(?![.\\dA-Za-z])").matcher(value);
			if (dotted.find()) {
				return Optional.of(new Finding(dotted.group(1), "labelled \"Current release\" on the official page", url));
			}
		}
		return Optional.empty();
	}

	/**
	 * "Download Python 3.15.2" on the product's download landing page -> 3.15.2.
	 * Only landing pages (".../downloads/", ".../downloads/windows/"); a page for
	 * one release (".../downloads/release/python-3141/") also has a download button
	 * but says nothing about being the newest.
	 */
	private static Optional<Finding> downloadButton(String product, String url, String text) {
		VersionProfile.ParsedUrl parsed = VersionProfile.ParsedUrl.of(url);
		if (parsed == null || !parsed.path().matches("(?:/[a-z]{2}(?:-[a-z]{2})?)?/downloads?(?:/[a-z-]+)?/?") || parsed.path().contains("release")
				|| parsed.path().contains("archive")) {
			return Optional.empty();
		}
		Pattern button = Pattern.compile("(?i)\\bdownload\\s+(?:" + product + ")\\s+v?(\\d+(?:\\.\\d+){1,3})(?![.\\dA-Za-z])");
		List<String> versions = versions(button, body(text));
		if (versions.isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(new Finding(max(versions), "offered by the download button on the official download page", url));
	}

	/** "Current Java SE Versions: JDK 27 ... JDK 25 ..." -> 27. */
	private static Optional<Finding> currentVersionsList(String product, String url, String text) {
		Pattern version = Pattern.compile("(?i)\\b(?:" + product + ")\\s*v?(\\d+(?:\\.\\d+){0,3})\\b");
		Matcher heading = CURRENT_LIST_HEADING.matcher(text);
		while (heading.find()) {
			int end = Math.min(text.length(), heading.end() + LIST_WINDOW);
			String segment = text.substring(heading.end(), end);
			Matcher stop = LIST_END.matcher(segment);
			if (stop.find()) {
				segment = segment.substring(0, stop.start());
			}
			List<String> versions = versions(version, segment);
			/* A list: at least two different versions under the heading. */
			if (versions.stream().distinct().count() >= 2) {
				return Optional.of(new Finding(max(versions), "listed first among the current versions on the official release page", url));
			}
		}
		return Optional.empty();
	}

	/** spring.io/projects/spring-boot heading "Spring Boot 4.2.0" -> 4.2.0. */
	private static Optional<Finding> projectPageHeading(String product, String url, String text) {
		VersionProfile.ParsedUrl parsed = VersionProfile.ParsedUrl.of(url);
		if (parsed == null || !parsed.path().matches("/projects/[^/]+/?")) {
			return Optional.empty();
		}
		Matcher matcher = Pattern.compile("(?i)\\b(?:" + product + ")\\s+(\\d+\\.\\d+\\.\\d+)\\b(?![.\\d])").matcher(body(text));
		if (matcher.find() && !isPreview(body(text), matcher.end())) {
			return Optional.of(new Finding(matcher.group(1), "shown as the version in the heading of the official project page", url));
		}
		return Optional.empty();
	}

	/** "GCC 16.2 released ... GCC 13.5 released ..." -> 16.2 (highest version, not newest date). */
	/**
	 * Release news, in either form:
	 * <ul>
	 * <li>"GCC 16.2 released [2026-08-..]", "Product X.Y is now available"</li>
	 * <li>"Announcing Rust 1.100.0"</li>
	 * </ul>
	 * An archive page is never used: gcc.gnu.org/news.html starts with a "More
	 * current news" link and its newest entry is GCC 15.1 from 2025, so it made
	 * an old release look current.
	 * (D-55)
	 */
	private static Optional<Finding> releaseNewsList(String product, String url, String text) {
		if (NEWS_ARCHIVE.matcher(text).find()) {
			return Optional.empty();
		}
		Pattern released = Pattern.compile("(?i)\\b(?:" + product + ")\\s+v?(\\d+(?:\\.\\d+){1,3})\\b(?![.\\d])"
				+ "(?:\\s+(?:has\\s+been\\s+|is\\s+(?:now\\s+)?|was\\s+)?released\\b|\\s+is\\s+(?:now\\s+)?(?:out|available)\\b)");
		Pattern announcing = Pattern.compile("(?i)\\bAnnouncing\\s+(?:" + product + ")\\s+v?(\\d+(?:\\.\\d+){1,3})\\b(?![.\\d])");
		List<String> versions = new ArrayList<>();
		for (Pattern pattern : List.of(released, announcing)) {
			Matcher matcher = pattern.matcher(text);
			while (matcher.find()) {
				int afterVersion = matcher.start(1) + matcher.group(1).length();
				if (!isPreview(text, afterVersion)) {
					versions.add(matcher.group(1));
				}
			}
		}
		/*
		 * One announcement is not a release list; it may be years old. Count distinct
		 * versions: a single post names its version in the title and again in the text.
		 */
		if (versions.stream().distinct().count() < 2) {
			return Optional.empty();
		}
		return Optional.of(new Finding(max(versions), "the highest version announced as released in the official release news", url));
	}

	/**
	 * A release-history page with dated entries, for example go.dev/doc/devel/release:
	 * "go1.27.4 (released 2026-11-10) includes security fixes ...". The highest
	 * dated version is the newest release, patch releases included. Needs at
	 * least two entries, like the news list.
	 */
	private static Optional<Finding> releaseHistory(String product, String url, String text) {
		Pattern dated = Pattern.compile("(?i)(?<![\\w.])(?:" + product + ")\\s*v?(\\d+\\.\\d+(?:\\.\\d+){0,2})(?![.\\w-])\\s*\\(\\s*released\\s+\\d{4}-\\d{2}-\\d{2}\\s*\\)");
		/*
		 * A release table: "GCC 16.2 August 7, 2026 GCC 14.4 June 26, 2026" on
		 * gcc.gnu.org/releases.html. Sorted by date, so the first row (GCC 13.5, a
		 * maintenance release) is not the newest version; the highest version is.
		 */
		Pattern table = Pattern.compile("(?i)(?<![\\w.])(?:" + product + ")\\s+v?(\\d+\\.\\d+(?:\\.\\d+){0,2})(?![.\\w-])\\s*[|]?\\s*"
				+ "(?:(?:January|February|March|April|May|June|July|August|September|October|November|December)\\s+\\d{1,2},\\s+\\d{4}|\\d{4}-\\d{2}-\\d{2})");
		/*
		 * gnu.org/software/emacs: "Emacs 31.1 Released Aug 24, 2026 ... Emacs 30.2
		 * Released Aug 14, 2025", newest first, abbreviated month names.
		 */
		Pattern releasedOn = Pattern.compile("(?i)(?<![\\w.])(?:" + product + ")\\s+v?(\\d+\\.\\d+(?:\\.\\d+){0,2})(?![.\\w-])\\s+Released\\s+"
				+ "(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*\\.?\\s+\\d{1,2},\\s+\\d{4}");
		List<String> versions = new ArrayList<>();
		for (Pattern pattern : List.of(dated, table, releasedOn)) {
			Matcher matcher = pattern.matcher(text);
			while (matcher.find()) {
				versions.add(matcher.group(1));
			}
		}
		if (versions.stream().distinct().count() < 2) {
			return Optional.empty();
		}
		return Optional.of(new Finding(max(versions), "the highest dated release in the official release history", url));
	}

	/*
	 * A version the page itself labels as the latest or current one, or dates as released, WITHOUT the product name next to
	 * it. On the product's own release page the product goes without saying: kubernetes.io/releases shows "1.37 Latest
	 * Release: 1.37.2 (released: 2026-10-13)", nodejs.org "v26.13.1 Latest LTS", kotlinlang.org "2.4.21 Released: October 8,
	 * 2026", github.com/gradle/gradle/releases "9.9.3 Latest", maven.apache.org "Apache Maven 3.10.2 is the latest release".
	 * Every earlier rule needs "<product> <version>" and missed all of them, so the loose sentence extractor answered
	 * instead and read the wrong numbers (Kubernetes 1.37, Maven 2.0, Node.js 8). (D-70)
	 *
	 * Only a three-part version (x.y.z) counts: a release line ("2.4"), a requirement ("JDK 8") or a year is never one.
	 * Preview versions ("27.0.0-alpha", "9.9.0 RC1") and preview labels ("Latest Alpha") are skipped. The highest
	 * candidate wins, so an example sentence naming an older release ("if the latest release is 2.4.20") cannot beat
	 * the dated entry for 2.4.21. The page must already be an eligible official source (find() checks that first), and
	 * this rule runs last, so it never overrides one of the rules above. News archives are skipped, as in the news rule.
	 */
	private static final String FULL_VERSION = "(?<![\\w.])v?(\\d+\\.\\d+\\.\\d+)(?![.\\w-])";
	private static final String PREVIEW_WORD = "(?:alpha|beta|preview|rc\\d*|nightly|snapshot|canary|eap|early[- ]access|dev(?:elopment)?|pre-?release|release\\s+candidate|planned|upcoming|next)";
	private static final Pattern LABEL_THEN_VERSION = Pattern.compile("(?i)\\b(?:latest|current)(?:\\s+(?:stable|lts|release|version|patch))*\\b\\s*[:\\u00b7-]?\\s*"
			+ "((?:[\\p{L}][\\p{L}.+#-]*\\s+){0,3}?)" + FULL_VERSION);
	private static final Pattern VERSION_THEN_LABEL = Pattern.compile("(?i)" + FULL_VERSION + "\\s+(?:is\\s+(?:the\\s+)?)?(?:latest|current)\\b(?!\\s+" + PREVIEW_WORD + "\\b)");
	private static final Pattern VERSION_THEN_RELEASED_ON = Pattern.compile("(?i)" + FULL_VERSION + "\\s*\\(?\\s*released\\s*:?\\s*"
			+ "(?:(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*\\.?\\s+\\d{1,2},?\\s+\\d{4}|\\d{4}-\\d{2}-\\d{2})");
	private static final Pattern PREVIEW_IN_LABEL = Pattern.compile("(?i)\\b" + PREVIEW_WORD + "\\b");
	/* "2.5.20 : Planned for March 2027", "v27.0.0 Upcoming": not released yet. */
	private static final Pattern NOT_YET_AFTER = Pattern.compile("(?i)^\\s*[:(-]?\\s*(?:planned|upcoming|scheduled|expected|coming)\\b");

	private static boolean unreleased(String text, int versionEnd) {
		return isPreview(text, versionEnd) || NOT_YET_AFTER.matcher(text.substring(versionEnd, Math.min(text.length(), versionEnd + 30))).find();
	}

	private static Optional<Finding> labelledOrDatedRelease(String url, String pageText) {
		/* An archive describes the past: gcc.gnu.org/news.html calls GCC 3.6.2 "the latest" in a 2004 item. */
		if (NEWS_ARCHIVE.matcher(pageText).find()) {
			return Optional.empty();
		}
		String text = body(pageText);
		String best = null;
		String rule = null;
		Matcher before = LABEL_THEN_VERSION.matcher(text);
		while (before.find()) {
			if (!PREVIEW_IN_LABEL.matcher(before.group(1)).find() && !unreleased(text, before.end(2)) && (best == null || compareNumeric(before.group(2), best) > 0)) {
				best = before.group(2);
				rule = "labelled as the latest release on the official release page";
			}
		}
		for (Pattern pattern : List.of(VERSION_THEN_LABEL, VERSION_THEN_RELEASED_ON)) {
			Matcher matcher = pattern.matcher(text);
			while (matcher.find()) {
				if (!unreleased(text, matcher.end(1)) && (best == null || compareNumeric(matcher.group(1), best) > 0)) {
					best = matcher.group(1);
					rule = pattern == VERSION_THEN_LABEL ? "labelled as the latest release on the official release page"
							: "the highest dated release on the official release page";
				}
			}
		}
		return best == null ? Optional.empty() : Optional.of(new Finding(best, rule, url));
	}

	/**
	 * learn.microsoft.com/.../windows11-release-information: the table under "Windows 11 current
	 * versions by servicing option" has one row per version, for example "26H2 | General
	 * Availability Channel | 2026-09-29 | ...". The newest General Availability version is the
	 * answer (26H2 beats 26H1, which is a release for new devices only). The LTSC table that
	 * follows is excluded. (D-56)
	 */
	private static Optional<Finding> windowsServicingTable(String url, String text) {
		Matcher heading = WINDOWS_CURRENT_TABLE.matcher(text);
		if (!heading.find()) {
			return Optional.empty();
		}
		String table = text.substring(heading.end(), Math.min(text.length(), heading.end() + 4000));
		Matcher end = WINDOWS_TABLE_END.matcher(table);
		if (end.find()) {
			table = table.substring(0, end.start());
		}
		List<String> versions = new ArrayList<>();
		Matcher row = WINDOWS_GA_ROW.matcher(table);
		while (row.find()) {
			versions.add(row.group(1).toUpperCase(Locale.ROOT));
		}
		if (versions.size() < 2) {
			return Optional.empty();
		}
		String best = versions.getFirst();
		for (String candidate : versions) {
			if (compareHalfYear(candidate, best) > 0) {
				best = candidate;
			}
		}
		return Optional.of(new Finding(best, "the newest General Availability Channel version in Microsoft's \"current versions\" table", url));
	}

	/** "26H2" > "26H1" > "25H2"; null when either is not in that form. */
	private static Integer compareHalfYearOrNull(String left, String right) {
		Matcher a = HALF_YEAR.matcher(Objects.requireNonNullElse(left, "").trim());
		Matcher b = HALF_YEAR.matcher(Objects.requireNonNullElse(right, "").trim());
		if (!a.matches() || !b.matches()) {
			return null;
		}
		int x = Integer.parseInt(a.group(1)) * 10 + Integer.parseInt(a.group(2));
		int y = Integer.parseInt(b.group(1)) * 10 + Integer.parseInt(b.group(2));
		return Integer.compare(x, y);
	}

	private static int compareHalfYear(String left, String right) {
		Integer result = compareHalfYearOrNull(left, right);
		return result == null ? 0 : result;
	}

	/**
	 * The product's own "latest" link: blog.rust-lang.org/releases/latest/ leads to
	 * the newest announcement ("Announcing Rust 1.100.0"). web_fetch reports where
	 * it started with a Redirected-From line; when that path ends in /latest and
	 * stays on the same site, the version the landing page announces is the latest.
	 */
	private static Optional<Finding> latestAlias(String product, String url, String text) {
		Matcher from = REDIRECTED_FROM.matcher(text);
		if (!from.find()) {
			return Optional.empty();
		}
		VersionProfile.ParsedUrl origin = VersionProfile.ParsedUrl.of(from.group(1).trim());
		VersionProfile.ParsedUrl landing = VersionProfile.ParsedUrl.of(url);
		if (origin == null || landing == null || !LATEST_PATH.matcher(from.group(1).trim()).find()
				|| !VersionProfiles.registrableDomain(from.group(1).trim()).equals(VersionProfiles.registrableDomain(url))) {
			return Optional.empty();
		}
		// The title, or else the start of the page, names the announced release.
		Matcher title = TITLE_LINE.matcher(text);
		String head = (title.find() ? title.group(1) + " " : "") + text.substring(Math.min(text.length(), Math.max(0, text.indexOf("\n\n"))), Math.min(text.length(), Math.max(0, text.indexOf("\n\n")) + 400));
		Matcher version = Pattern.compile("(?i)\\b(?:" + product + ")\\s+v?(\\d+\\.\\d+(?:\\.\\d+){0,2})\\b(?![.\\d])").matcher(head);
		if (!version.find() || isPreview(head, version.end(1))) {
			return Optional.empty();
		}
		return Optional.of(new Finding(version.group(1), "the official \"latest\" link (" + from.group(1).trim() + ") leads to its announcement", url));
	}

	/** iso.org: "ISO/IEC 9899:2024", Status: Published -> C23. */
	private static Optional<Finding> isoCStandard(String url, String text) {
		VersionProfile.ParsedUrl parsed = VersionProfile.ParsedUrl.of(url);
		if (parsed == null || !parsed.hostIs("iso.org")) {
			return Optional.empty();
		}
		/*
		 * The page must BE the C standard: its title has to start with "ISO/IEC 9899:YYYY". Amendments and corrigenda ("ISO/IEC 9899:1990/Amd 1:1995") are
		 * not editions and are rejected too. (D-57)
		 */
		Matcher title = TITLE_LINE.matcher(text);
		if (!title.find()) {
			return Optional.empty();
		}
		Matcher standard = ISO_C_EDITION_TITLE.matcher(title.group(1).strip());
		if (!standard.find() || !ISO_PUBLISHED.matcher(text).find() || ISO_WITHDRAWN_STATUS.matcher(text).find()) {
			return Optional.empty();
		}
		String revision = C_REVISIONS.get(standard.group(1));
		if (revision == null) {
			return Optional.empty();
		}
		return Optional.of(new Finding(revision, "ISO lists ISO/IEC 9899:" + standard.group(1) + " with status Published (superseded editions are marked Withdrawn)", url));
	}

	// --------------------------------------------------------------- helpers

	/** Page text after the tool output's header lines. */
	private static String body(String toolOutput) {
		int blank = toolOutput.indexOf("\n\n");
		return blank < 0 ? toolOutput : toolOutput.substring(blank + 2);
	}

	private static boolean isPreview(String text, int index) {
		return PREVIEW_AFTER.matcher(text.substring(Math.min(index, text.length()), Math.min(text.length(), index + 25))).find();
	}

	private static List<String> versions(Pattern pattern, String text) {
		List<String> result = new ArrayList<>();
		Matcher matcher = pattern.matcher(text);
		while (matcher.find()) {
			if (!isPreview(text, matcher.end(1))) {
				result.add(matcher.group(1));
			}
		}
		return result;
	}

	private static String max(List<String> versions) {
		String best = versions.getFirst();
		for (String candidate : versions) {
			if (compareNumeric(candidate, best) > 0) {
				best = candidate;
			}
		}
		return best;
	}

	static int compare(VersionSubject subject, String left, String right) {
		Integer halfYear = compareHalfYearOrNull(left, right);
		if (halfYear != null) {
			return halfYear;
		}
		if (subject.is("c")) {
			return Objects.requireNonNullElse(cYear(left), "0").compareTo(Objects.requireNonNullElse(cYear(right), "0"));
		}
		return compareNumeric(left, right);
	}

	static int compareNumeric(String left, String right) {
		String[] a = normalize(left).split("\\.");
		String[] b = normalize(right).split("\\.");
		for (int i = 0; i < Math.max(a.length, b.length); i++) {
			long x = i < a.length && a[i].matches("\\d{1,9}") ? Long.parseLong(a[i]) : 0;
			long y = i < b.length && b[i].matches("\\d{1,9}") ? Long.parseLong(b[i]) : 0;
			if (x != y) {
				return Long.compare(x, y);
			}
		}
		return 0;
	}

	private static String normalize(String version) {
		return Objects.requireNonNullElse(version, "").trim().toLowerCase(Locale.ROOT).replaceFirst("^v(?=\\d)", "");
	}

	/** "C23" / "C 23" / "c18" -> ISO publication year; C18 is the same standard as C17. */
	private static String cYear(String version) {
		String key = Objects.requireNonNullElse(version, "").toUpperCase(Locale.ROOT).replaceAll("\\s+", "");
		if (key.equals("C18")) {
			key = "C17";
		}
		for (Map.Entry<String, String> entry : C_REVISIONS.entrySet()) {
			if (entry.getValue().equals(key)) {
				return entry.getKey();
			}
		}
		return null;
	}
}
