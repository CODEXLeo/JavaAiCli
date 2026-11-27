package com.java.ai.cli.version;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Everything the research pipeline knows about one product's version
 * questions. Instances are loaded from {@code version-profiles.json}; no
 * product knowledge lives in Java code except deliberately special evidence
 * formats (Maven metadata, "CURRENT GA" badges, Java feature-line pages).
 *
 * @param id                 stable identifier used by the few product-specific
 *                           extractors ("java", "spring-boot", ...)
 * @param displayName        human-readable name
 * @param subjectPattern     matches a mention of the product in a question;
 *                           matched case-insensitively against a normalized
 *                           question
 * @param extraSubjectWords  words that may accompany the product name in the
 *                           subject without changing it ("oracle" in "oracle
 *                           java", "os" in "android os")
 * @param answerVersion      extracts the version claimed in an answer; group 1
 *                           (or the first non-null group) is the version
 * @param evidenceProduct    regex fragment naming the product inside a page
 *                           clause ("(?:jdk|java(?:\\s+se)?)")
 * @param versionSources     host or host/path-prefix entries whose pages may
 *                           prove a version ("python.org/downloads")
 * @param docsHosts          additional official hosts for non-version questions
 * @param releaseUrlHints    URL substrings that mark release/download pages
 *                           (empty = any page on a version source)
 * @param rejectUrlHints     URL substrings that are never version evidence
 *                           (archives, API docs, early access)
 * @param scopedUrlPatterns  product-specific URLs that describe one release line
 *                           only, in addition to the generic rule
 * @param wikipediaArticle   title of the product's English Wikipedia article
 *                           whose infobox has a "Latest release" field
 *                           ("Android (operating system)"); null when none is
 *                           used
 * @param releaseCadenceMonths usual months between major releases (Android: 12);
 *                           an answer resting on an older release date says a
 *                           newer one may exist. Null: no such note
 * @param officialQuery      search that finds the product's official release
 *                           page when general searches do not ("site:gnu.org/
 *                           software/emacs Emacs"); null when none is needed
 */
public record VersionProfile(String id, String displayName, Pattern subjectPattern, Set<String> extraSubjectWords, Pattern answerVersion, String evidenceProduct, List<String> versionSources,
		List<String> docsHosts, List<String> releaseUrlHints, List<String> rejectUrlHints, List<Pattern> scopedUrlPatterns, String wikipediaArticle,
		Integer releaseCadenceMonths, String officialQuery) {

	public VersionProfile(String id, String displayName, Pattern subjectPattern, Set<String> extraSubjectWords, Pattern answerVersion, String evidenceProduct, List<String> versionSources,
			List<String> docsHosts, List<String> releaseUrlHints, List<String> rejectUrlHints, List<Pattern> scopedUrlPatterns) {
		this(id, displayName, subjectPattern, extraSubjectWords, answerVersion, evidenceProduct, versionSources, docsHosts, releaseUrlHints, rejectUrlHints, scopedUrlPatterns, null, null, null);
	}

	/** https://en.wikipedia.org/wiki/Android_(operating_system), or null when no article is named. */
	public String wikipediaArticleUrl() {
		return wikipediaArticle == null ? null : "https://en.wikipedia.org/wiki/" + wikipediaArticle.trim().replace(' ', '_');
	}

	public VersionProfile {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(subjectPattern, "subjectPattern");
		displayName = Objects.requireNonNullElse(displayName, id);
		extraSubjectWords = Set.copyOf(Objects.requireNonNullElse(extraSubjectWords, Set.of()));
		versionSources = List.copyOf(Objects.requireNonNullElse(versionSources, List.of()));
		docsHosts = List.copyOf(Objects.requireNonNullElse(docsHosts, List.of()));
		releaseUrlHints = List.copyOf(Objects.requireNonNullElse(releaseUrlHints, List.of()));
		rejectUrlHints = List.copyOf(Objects.requireNonNullElse(rejectUrlHints, List.of()));
		scopedUrlPatterns = List.copyOf(Objects.requireNonNullElse(scopedUrlPatterns, List.of()));
	}

	public boolean is(String profileId) {
		return id.equals(profileId);
	}

	/** True when the text mentions this product anywhere. */
	public boolean mentionedIn(String text) {
		return subjectPattern.matcher(VersionProfiles.normalizeQuestion(text)).find();
	}

	/**
	 * True for an HTTPS URL on one of this product's version sources (host, or
	 * host plus path prefix), excluding rejected URLs.
	 */
	public boolean isVersionSource(String url) {
		ParsedUrl parsed = ParsedUrl.of(url);
		if (parsed == null || !parsed.https()) {
			return false;
		}
		String lower = parsed.full();
		if (rejectUrlHints.stream().anyMatch(lower::contains)) {
			return false;
		}
		return versionSources.stream().anyMatch(entry -> parsed.matchesEntry(entry));
	}

	/**
	 * True for a URL on one of this product's own hosts that is explicitly not
	 * version evidence (an archive, API docs, Jetpack library versions on the
	 * Android site, the Windows 10 page on the Windows site).
	 */
	public boolean isRejected(String url) {
		ParsedUrl parsed = ParsedUrl.of(url);
		if (parsed == null) {
			return false;
		}
		boolean ownHost = officialHosts().stream().anyMatch(parsed::hostIs);
		return ownHost && rejectUrlHints.stream().anyMatch(parsed.full()::contains);
	}

	/** Version source that also looks like a release or download page. */
	public boolean isReleasePage(String url) {
		if (!isVersionSource(url)) {
			return false;
		}
		if (releaseUrlHints.isEmpty()) {
			return true;
		}
		String lower = Objects.requireNonNullElse(url, "").toLowerCase(Locale.ROOT);
		return releaseUrlHints.stream().anyMatch(lower::contains);
	}

	/** Every official host (version sources and documentation). */
	public Set<String> officialHosts() {
		java.util.LinkedHashSet<String> hosts = new java.util.LinkedHashSet<>();
		for (String entry : versionSources) {
			hosts.add(entry.split("/", 2)[0].toLowerCase(Locale.ROOT));
		}
		for (String entry : docsHosts) {
			hosts.add(entry.split("/", 2)[0].toLowerCase(Locale.ROOT));
		}
		return Set.copyOf(hosts);
	}

	/**
	 * True when the URL describes one release line only, either by the generic
	 * rule in {@link VersionProfiles#isVersionScopedUrl(String)} or by one of
	 * this product's own patterns.
	 */
	public boolean isVersionScoped(String url) {
		String value = Objects.requireNonNullElse(url, "").trim();
		if (VersionProfiles.isVersionScopedUrl(value)) {
			return true;
		}
		String lower = value.toLowerCase(Locale.ROOT);
		return scopedUrlPatterns.stream().anyMatch(pattern -> pattern.matcher(lower).find());
	}

	/** Version claimed in an answer, or null. */
	public String claimedVersion(String answer) {
		if (answerVersion == null) {
			return null;
		}
		Matcher matcher = answerVersion.matcher(Objects.requireNonNullElse(answer, ""));
		if (!matcher.find()) {
			return null;
		}
		for (int i = 1; i <= matcher.groupCount(); i++) {
			if (matcher.group(i) != null) {
				return matcher.group(i);
			}
		}
		return null;
	}

	/** Small URL helper shared by the version package. */
	record ParsedUrl(String host, String path, String full, boolean https) {

		static ParsedUrl of(String value) {
			try {
				URI uri = URI.create(Objects.requireNonNullElse(value, "").trim());
				String host = Objects.requireNonNullElse(uri.getHost(), "").toLowerCase(Locale.ROOT);
				if (host.isEmpty()) {
					return null;
				}
				if (host.startsWith("www.")) {
					host = host.substring(4);
				}
				String path = Objects.requireNonNullElse(uri.getPath(), "").toLowerCase(Locale.ROOT);
				return new ParsedUrl(host, path, Objects.requireNonNullElse(value, "").toLowerCase(Locale.ROOT), "https".equalsIgnoreCase(uri.getScheme()));
			} catch (RuntimeException exception) {
				return null;
			}
		}

		boolean hostIs(String domain) {
			return host.equals(domain) || host.endsWith("." + domain);
		}

		/** "host" or "host/path/prefix". */
		boolean matchesEntry(String entry) {
			String lower = entry.toLowerCase(Locale.ROOT);
			int slash = lower.indexOf('/');
			String domain = slash < 0 ? lower : lower.substring(0, slash);
			String prefix = slash < 0 ? "" : lower.substring(slash);
			return hostIs(domain) && (prefix.isEmpty() || path.startsWith(prefix));
		}
	}
}
