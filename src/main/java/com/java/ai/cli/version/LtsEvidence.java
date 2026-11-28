package com.java.ai.cli.version;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "Latest LTS" is a different question from "latest". Oracle's downloads page
 * says both, in two sentences:
 *
 * <pre>
 * JDK 27 is the latest release of the Java SE Platform.
 * JDK 25 is the latest Long-Term Support (LTS) release of the Java SE Platform.
 * </pre>
 *
 * Before this class the app treated "latest java LTS version" as a plain
 * current-version question: the answer check only asked "is the claimed version
 * the newest release on the page?", so the model's "the latest LTS is JDK 27"
 * passed. An LTS answer is now accepted only when it equals the version a
 * trusted page explicitly calls its latest LTS / long-term support release.
 * The newest release overall is never used as a stand-in for the LTS.
 */
public final class LtsEvidence {

	/** "lts", "LTS", "long term support", "long-term-support". */
	private static final Pattern LTS_QUESTION = Pattern.compile("(?i)\\bLTS\\b|\\blong[- ]term[- ]support\\b");

	/**
	 * "JDK 25 is the latest Long-Term Support (LTS) release", "24.11 (LTS) is the
	 * current LTS version", "22.04 is the newest long term support release".
	 */
	private static final Pattern LTS_STATEMENT = Pattern.compile(
			"(?is)(?<![\\d.])(\\d+(?:\\.\\d+)*)\\s+(?:\\(\\s*LTS\\s*\\)\\s+)?is\\s+(?:the\\s+|our\\s+)?(?:latest|current|newest|most\\s+recent)\\s+"
					+ "(?:long[- ]term[- ]support|LTS)(?:\\s*\\(\\s*LTS\\s*\\))?\\s+(?:release|version)\\b");

	/**
	 * A list of the LTS releases, as Oracle's Java SE Support Roadmap states it: "Java
	 * SE 8, 11, 17, 21, and 25 are LTS releases." The highest listed version is the
	 * latest LTS. A planned release ("the next planned LTS release is Java 29") is a
	 * different sentence and does not match. (D-67)
	 */
	private static final Pattern LTS_LIST = Pattern.compile("(?is)(?<![\\d.])(\\d+(?:\\.\\d+)*(?:\\s*,\\s*(?:and\\s+)?\\d+(?:\\.\\d+)*)+|\\d+(?:\\.\\d+)*\\s+and\\s+\\d+(?:\\.\\d+)*)"
			+ "\\s+are\\s+(?:the\\s+)?(?:LTS|long[- ]term[- ]support)\\s+(?:releases|versions)\\b");
	private static final Pattern LIST_VERSION = Pattern.compile("(?<![\\d.])\\d+(?:\\.\\d+)*");

	/** One page's statement: the version and where it was read. */
	public record Finding(String version, String url) {
	}

	private LtsEvidence() {
	}

	/** True when the question asks for the long-term-support release. */
	public static boolean isLtsQuestion(String question) {
		return question != null && LTS_QUESTION.matcher(question).find();
	}

	/**
	 * The latest-LTS version stated on one page, or empty. The page must be a
	 * trusted, non-version-scoped source for the subject (the same rule the
	 * structured "latest" evidence uses).
	 */
	public static Optional<Finding> find(VersionSubject subject, String url, String pageText) {
		if (subject == null || url == null || pageText == null || !StructuredVersionEvidence.isEligibleSource(subject, url)) {
			return Optional.empty();
		}
		String best = null;
		Matcher matcher = LTS_STATEMENT.matcher(pageText);
		while (matcher.find()) {
			String version = matcher.group(1);
			if (best == null || StructuredVersionEvidence.compare(subject, version, best) > 0) {
				best = version;
			}
		}
		Matcher list = LTS_LIST.matcher(pageText);
		while (list.find()) {
			Matcher listed = LIST_VERSION.matcher(list.group(1));
			while (listed.find()) {
				String version = listed.group();
				if (best == null || StructuredVersionEvidence.compare(subject, version, best) > 0) {
					best = version;
				}
			}
		}
		return best == null ? Optional.empty() : Optional.of(new Finding(best, url));
	}

	/** The highest latest-LTS statement across several fetched pages, or empty. */
	public static Optional<Finding> best(VersionSubject subject, List<Map.Entry<String, String>> urlAndPageText) {
		Finding best = null;
		for (Map.Entry<String, String> page : urlAndPageText) {
			Optional<Finding> found = find(subject, page.getKey(), page.getValue());
			if (found.isPresent() && (best == null || StructuredVersionEvidence.compare(subject, found.get().version(), best.version()) > 0)) {
				best = found.get();
			}
		}
		return Optional.ofNullable(best);
	}

	/** "JDK 25" for Java, otherwise the usual display name ("Node.js 24"). */
	public static String displayName(VersionSubject subject, String version) {
		if (subject.is("java")) {
			return "JDK " + version;
		}
		return StructuredVersionEvidence.displayName(subject, version);
	}
}
