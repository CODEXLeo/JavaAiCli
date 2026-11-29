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
 * @param officialQueries    searches that find the product's official release
 *                           page when general searches do not ("site:gnu.org/
 *                           software/emacs Emacs"), tried in order; empty when
 *                           none is needed
 * @param statements         sentences an official page uses to name the current
 *                           release ("JDK 27 is the current feature release");
 *                           group 1 is the version. Tried before the structural
 *                           rules, on official, unscoped pages only
 * @param ltsStatement       how an official page names the latest long-term
 *                           support release (group 1); null when the product has
 *                           no LTS line
 * @param answerName         the name answers use with a version ("JDK" for Java);
 *                           the display name when null
 * @param discoveryQueries   searches that find the product's release pages, tried
 *                           in order when an earlier search found no evidence;
 *                           empty to use the generic discovery searches
 * @param resultScores       ranking adjustments for this product's search
 *                           results (prefer release pages, demote archives)
 * @param fetchScores        adjustments to the order in which this product's
 *                           result URLs are fetched (url conditions only)
 * @param scopedFetchWeight  extra fetch-order adjustment for a page about one
 *                           release line only (negative: fetch overviews first)
 */
public record VersionProfile(String id, String displayName, Pattern subjectPattern, Set<String> extraSubjectWords, Pattern answerVersion, String evidenceProduct, List<String> versionSources,
		List<String> docsHosts, List<String> releaseUrlHints, List<String> rejectUrlHints, List<Pattern> scopedUrlPatterns, String wikipediaArticle,
		Integer releaseCadenceMonths, List<String> officialQueries, List<Statement> statements, Pattern ltsStatement, String answerName, List<String> discoveryQueries,
		List<ResultScore> resultScores, List<ResultScore> fetchScores, int scopedFetchWeight) {

	/** An official sentence naming the current release; group 1 of {@code pattern} is the version. */
	public record Statement(Pattern pattern, String label) {
	}

	/**
	 * A ranking adjustment for a search result. It applies when every given
	 * condition holds: {@code url} occurs in the lower-cased URL, {@code text} occurs
	 * in the normalized title or snippet, {@code title} matches the normalized title.
	 */
	public record ResultScore(String url, String text, Pattern title, double weight) {

		public boolean matches(String lowerUrl, String normalizedTitle, String normalizedSnippet) {
			return (url == null || lowerUrl.contains(url)) && (text == null || normalizedTitle.contains(text) || normalizedSnippet.contains(text))
					&& (title == null || title.matcher(normalizedTitle).find());
		}
	}

	/** The first official search, or null when the profile names none. */
	public String officialQuery() {
		return officialQueries.isEmpty() ? null : officialQueries.getFirst();
	}

	/** The official search for a 1-based search number (the last one repeats). */
	public String officialQuery(int searchNumber) {
		return officialQueries.isEmpty() ? null : officialQueries.get(Math.min(Math.max(searchNumber, 1), officialQueries.size()) - 1);
	}

	/** The fetch-order adjustment for a result URL. */
	public double fetchScore(String url) {
		String lower = Objects.requireNonNullElse(url, "").toLowerCase(java.util.Locale.ROOT);
		double score = fetchScores.stream().filter(rule -> rule.matches(lower, "", "")).mapToDouble(ResultScore::weight).sum();
		return isVersionScoped(url) ? score + scopedFetchWeight : score;
	}

	/** The sum of the weights of the adjustments that apply to a result. */
	public double resultScore(String lowerUrl, String normalizedTitle, String normalizedSnippet) {
		return resultScores.stream().filter(rule -> rule.matches(lowerUrl, normalizedTitle, normalizedSnippet)).mapToDouble(ResultScore::weight).sum();
	}

	public VersionProfile(String id, String displayName, Pattern subjectPattern, Set<String> extraSubjectWords, Pattern answerVersion, String evidenceProduct, List<String> versionSources,
			List<String> docsHosts, List<String> releaseUrlHints, List<String> rejectUrlHints, List<Pattern> scopedUrlPatterns) {
		this(id, displayName, subjectPattern, extraSubjectWords, answerVersion, evidenceProduct, versionSources, docsHosts, releaseUrlHints, rejectUrlHints, scopedUrlPatterns, null, null, List.of(),
				List.of(), null, null, List.of(), List.of(), List.of(), 0);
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
		statements = List.copyOf(Objects.requireNonNullElse(statements, List.of()));
		officialQueries = List.copyOf(Objects.requireNonNullElse(officialQueries, List.of()));
		fetchScores = List.copyOf(Objects.requireNonNullElse(fetchScores, List.of()));
		resultScores = List.copyOf(Objects.requireNonNullElse(resultScores, List.of()));
		discoveryQueries = List.copyOf(Objects.requireNonNullElse(discoveryQueries, List.of()));
		answerName = answerName == null || answerName.isBlank() ? displayName : answerName;
	}

	/** The discovery search for a 1-based stage, or null when the profile names none. */
	public String discoveryQuery(int stage) {
		return discoveryQueries.isEmpty() ? null : discoveryQueries.get(Math.min(Math.max(stage, 1), discoveryQueries.size()) - 1);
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

	private static final java.util.Set<String> COMMUNITY_LABELS = java.util.Set.of("forum", "forums", "discuss", "discourse", "community", "answers", "help", "support",
			"stackoverflow", "groups", "lists", "mail", "mailman", "blog-comments");

	/** A host such as forums.docker.com or discuss.gradle.org: what users write, not what the product publishes. (D-78) */
	public static boolean isCommunityHost(String url) {
		ParsedUrl parsed = ParsedUrl.of(url);
		if (parsed == null) {
			return false;
		}
		for (String label : parsed.host().split("\\.")) {
			if (COMMUNITY_LABELS.contains(label)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * True for a page that can only be about this product: on a version source's exact host (not any subdomain of it),
	 * on one of its docs hosts, or in a GitHub repository the profile names (owner and repository, not a whole
	 * organisation), and never on a community host. A version written without the product's name beside it is evidence
	 * only on such a page: "docker.com" also covers forums.docker.com, and "github.com/docker/" also covers docker/compose,
	 * a different product with its own version (5.8.1). (D-78)
	 */
	public boolean isOwnReleaseSite(String url) {
		ParsedUrl parsed = ParsedUrl.of(url);
		if (parsed == null || !parsed.https() || isCommunityHost(url) || rejectUrlHints.stream().anyMatch(parsed.full()::contains)) {
			return false;
		}
		if (docsHosts.stream().anyMatch(host -> parsed.host().equals(host.toLowerCase(Locale.ROOT)))) {
			return true;
		}
		for (String entry : versionSources) {
			String lower = entry.toLowerCase(Locale.ROOT);
			int slash = lower.indexOf('/');
			String domain = slash < 0 ? lower : lower.substring(0, slash);
			String prefix = slash < 0 ? "" : lower.substring(slash);
			if (!parsed.host().equals(domain) || !parsed.path().startsWith(prefix)) {
				continue;
			}
			if (domain.equals("github.com") && prefix.replaceAll("^/|/$", "").split("/").length < 2) {
				continue; // an organisation, not a repository
			}
			return true;
		}
		return false;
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
		if (VersionProfiles.isVersionScopedUrl(value) || VersionProfiles.isSeriesPageUrl(value, new VersionSubject(this, displayName))) {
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
