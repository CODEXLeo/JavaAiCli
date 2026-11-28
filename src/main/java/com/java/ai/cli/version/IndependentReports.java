package com.java.ai.cli.version;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The latest stable version as stated by independent, established tech sites,
 * for products whose own pages do not say it. Android on 2026-11-24:
 * developer.android.com still showed Android 17 as "Beta" and the security
 * bulletins name no current version, while news sites reported Android 17
 * stable.
 *
 * <p>
 * One report is never enough. At least two different sites must name the same
 * version, and it must be the highest stable version any fetched site names, so
 * a single wrong or premature article cannot decide the answer. Beta, preview
 * and developer releases are not stable releases.
 */
public final class IndependentReports {

	/** Established tech-news and reference sites (registrable domains). */
	public static final Set<String> TRUSTED_DOMAINS = Set.of("androidauthority.com", "androidcentral.com", "androidpolice.com", "9to5google.com", "9to5mac.com", "theverge.com", "arstechnica.com",
			"engadget.com", "howtogeek.com", "xda-developers.com", "cnet.com", "zdnet.com", "macrumors.com", "tomshardware.com", "bleepingcomputer.com", "wikipedia.org");

	public record Finding(String version, List<String> urls) {
		public Finding {
			urls = List.copyOf(urls);
		}
	}

	private static final String VERSION = "v?(\\d+(?:\\.\\d+){0,3})\\b(?![.\\d])";
	private static final Pattern NOT_STABLE_AFTER = Pattern.compile("(?i)^.{0,40}?\\b(?:beta|preview|developer|dev\\s+build|canary|release\\s+candidate|rc\\d*|qpr|insider)\\b");
	/*
	 * "hit", "ahead of", "before", ...: a release still to come. 2026-11-25: an Android
	 * Authority beta article ("Google scrambles to get things ready to hit stable Android
	 * 17", June 1, before the release) was counted as confirming stable Android 17.
	 */
	private static final Pattern NOT_STABLE_BEFORE = Pattern.compile(
			"(?i)\\b(?:beta|preview|developer|upcoming|future|next|rumou?red|leaked|hit|hits|hitting|reach|reaches|reaching|ready|ahead\\s+of|before|until|awaiting|expected|expecting|coming|toward|towards|prepares?|preparing)\\W{1,3}(?:\\w+\\W+){0,2}$");
	/** A news article about a pre-release build reports that build, not the current stable release. */
	private static final Pattern PRE_RELEASE_TITLE = Pattern
			.compile("(?im)^Title:.*\\b(?:beta|preview|canary|qpr\\d*|release\\s+candidate|rc\\d+|developer\\s+build|coming\\s+soon|what\\s+to\\s+expect|rumou?rs?|leaks?)\\b");
	/*
	 * 2026-11-28: Android Authority's "Android 17 release date: The next major update
	 * is coming soon!" (February 2026, about Beta 1) was counted as confirming stable
	 * Android 17 from "here's when the stable Android 17 release will arrive".
	 */
	private static final Pattern FUTURE_AFTER = Pattern.compile("(?i)^\\W{0,3}(?:(?:release|update|build|version)\\s+)?(?:will|would|should|is\\s+(?:expected|due|coming|scheduled|set))\\b");
	private static final Pattern WHEN_BEFORE = Pattern.compile("(?i)\\bwhen\\b\\W+(?:\\w+\\W+){0,3}$");

	private IndependentReports() {
	}

	public static boolean isTrusted(String url) {
		return url != null && TRUSTED_DOMAINS.contains(VersionProfiles.registrableDomain(url));
	}

	/** The highest stable version a trusted page states for the subject, or empty. */
	public static Optional<String> statedStable(VersionSubject subject, String url, String pageText) {
		if (!isTrusted(url) || pageText == null) {
			return Optional.empty();
		}
		String product = product(subject);
		if (product == null) {
			return Optional.empty();
		}
		List<Pattern> statements = List.of(
				// "The latest version of Android is Android 17", "Latest stable release: Android 17"
				Pattern.compile("(?i)\\b(?:latest|current|newest)\\s+(?:stable\\s+)?(?:(?:" + product + ")\\s+)?(?:version|release|update)(?:\\s+of\\s+(?:" + product
						+ "))?\\s*(?:is|:|-|\\u2014)\\s*(?:" + product + ")\\s+" + VERSION),
				// "Android 17 stable is officially here", "Android 17 is now rolling out"
				Pattern.compile("(?i)\\b(?:" + product + ")\\s+" + VERSION + "\\s+(?:\\(stable\\)\\s+|stable\\s+)?(?:is\\s+)?(?:now\\s+)?(?:officially\\s+)?(?:here|out|available|rolling\\s+out|released)\\b"),
				// "the stable Android 17 update"
				Pattern.compile("(?i)\\bstable\\s+(?:" + product + ")\\s+" + VERSION));
		/*
		 * On Wikipedia only the infobox's "Latest release" field counts. Its article text
		 * and reference list quote old headlines: "Android 4.1.2 rolling out for Nexus 7"
		 * (2012), cited on "Android version history", was read as the current release on
		 * 2026-11-25.
		 */
		if ("wikipedia.org".equals(VersionProfiles.registrableDomain(url))) {
			return wikipediaLatestRelease(subject, url, pageText).map(InfoboxRelease::version);
		}
		String best = null;
		if (PRE_RELEASE_TITLE.matcher(pageText).find()) {
			return Optional.empty();
		}
		for (Pattern statement : statements) {
			Matcher matcher = statement.matcher(pageText);
			while (matcher.find()) {
				String after = pageText.substring(matcher.end(1), Math.min(pageText.length(), matcher.end(1) + 60));
				String before = pageText.substring(Math.max(0, matcher.start() - 40), matcher.start());
				if (NOT_STABLE_AFTER.matcher(after).find() || NOT_STABLE_BEFORE.matcher(before).find() || FUTURE_AFTER.matcher(after).find() || WHEN_BEFORE.matcher(before).find()) {
					continue;
				}
				String version = matcher.group(1);
				if (best == null || StructuredVersionEvidence.compare(subject, version, best) > 0) {
					best = version;
				}
			}
		}
		return Optional.ofNullable(best);
	}

	/**
	 * The version at least two trusted sites agree on, when it is also the highest
	 * stable version any trusted site states. Pages: (URL, page text).
	 */
	public static Optional<Finding> agreement(VersionSubject subject, List<Map.Entry<String, String>> pages) {
		Map<String, String> bestByDomain = new LinkedHashMap<>();
		Map<String, String> urlByDomain = new LinkedHashMap<>();
		for (Map.Entry<String, String> page : pages) {
			Optional<String> stated = statedStable(subject, page.getKey(), page.getValue());
			if (stated.isEmpty()) {
				continue;
			}
			String domain = VersionProfiles.registrableDomain(page.getKey());
			String previous = bestByDomain.get(domain);
			if (previous == null || StructuredVersionEvidence.compare(subject, stated.get(), previous) > 0) {
				bestByDomain.put(domain, stated.get());
				urlByDomain.put(domain, page.getKey());
			}
		}
		String highest = null;
		for (String version : bestByDomain.values()) {
			if (highest == null || StructuredVersionEvidence.compare(subject, version, highest) > 0) {
				highest = version;
			}
		}
		if (highest == null) {
			return Optional.empty();
		}
		List<String> urls = new ArrayList<>();
		for (Map.Entry<String, String> entry : bestByDomain.entrySet()) {
			if (StructuredVersionEvidence.compare(subject, entry.getValue(), highest) == 0) {
				urls.add(urlByDomain.get(entry.getKey()));
			}
		}
		return urls.size() >= 2 ? Optional.of(new Finding(highest, urls)) : Optional.empty();
	}

	private static String product(VersionSubject subject) {
		if (subject == null) {
			return null;
		}
		if (subject.isKnown()) {
			return subject.profile().evidenceProduct();
		}
		List<String> tokens = subject.productTokens();
		return tokens.isEmpty() ? null : tokens.stream().map(Pattern::quote).collect(java.util.stream.Collectors.joining("\\s*"));
	}

	/** "androidauthority.com, 9to5google.com" for an answer. */
	public static String domains(Finding finding) {
		return String.join(", ", finding.urls().stream().map(VersionProfiles::registrableDomain).map(domain -> domain.toLowerCase(Locale.ROOT)).distinct().toList());
	}


	/** A version stated in a Wikipedia article's infobox, with the date shown beside it ("June 16, 2026", or empty). */
	public record InfoboxRelease(String version, String date, String url) {
	}

	/**
	 * The "Latest release" line of a Wikipedia article's infobox, as the app's text
	 * extraction renders it: "Latest release Android 17 / June 16, 2026 ; 5 months
	 * ago" (captured 2026-11-25 from en.wikipedia.org/wiki/Android_(operating_system)).
	 * The prose on that page ("The latest version, released on June 16, 2026, is
	 * Android 17") matched none of the news patterns, so Wikipedia never counted as
	 * a source before. Only wikipedia.org, only the "Latest release" field (not
	 * "Latest preview"), and only when the product name is in it.
	 */
	public static Optional<InfoboxRelease> wikipediaLatestRelease(VersionSubject subject, String url, String pageText) {
		if (url == null || pageText == null || !"wikipedia.org".equals(VersionProfiles.registrableDomain(url))) {
			return Optional.empty();
		}
		String product = product(subject);
		if (product == null) {
			return Optional.empty();
		}
		Matcher infobox = Pattern.compile("(?i)\\bLatest\\s+release\\s+(?:" + product + ")\\s+" + VERSION + "\\s*/\\s*([A-Z][a-z]+\\s+\\d{1,2},\\s+\\d{4})?").matcher(pageText);
		if (!infobox.find()) {
			return Optional.empty();
		}
		return Optional.of(new InfoboxRelease(infobox.group(1), infobox.group(2) == null ? "" : infobox.group(2).replaceAll("\\s+", " "), url));
	}

	/** The highest version any single trusted page states, and that page: what a confirming search looks for. */
	public static Optional<Map.Entry<String, String>> strongestStatement(VersionSubject subject, List<Map.Entry<String, String>> pages) {
		String best = null;
		String bestUrl = null;
		for (Map.Entry<String, String> page : pages) {
			Optional<String> stated = statedStable(subject, page.getKey(), page.getValue());
			if (stated.isPresent() && (best == null || StructuredVersionEvidence.compare(subject, stated.get(), best) > 0)) {
				best = stated.get();
				bestUrl = page.getKey();
			}
		}
		return best == null ? Optional.empty() : Optional.of(Map.entry(best, bestUrl));
	}

	/**
	 * Trusted news sites to search for a confirming report, as site: filters (Tavily
	 * turns them into include_domains). Wikipedia is excluded: it is the source being
	 * confirmed. Without these, "Android latest version stable release rolling out"
	 * returned blogs and version-list sites that are not trusted.
	 */
	public static List<String> newsSites(VersionSubject subject) {
		String name = subject == null ? "" : (subject.isKnown() ? subject.profile().id() : subject.productName()).toLowerCase(Locale.ROOT);
		if (name.contains("android") || name.contains("pixel") || name.contains("wear os")) {
			return List.of("9to5google.com", "androidauthority.com", "androidpolice.com", "androidcentral.com", "theverge.com", "xda-developers.com");
		}
		if (name.matches(".*\\b(?:ios|ipados|macos|watchos|tvos|visionos|iphone|ipad|mac)\\b.*")) {
			return List.of("9to5mac.com", "macrumors.com", "theverge.com", "arstechnica.com", "engadget.com");
		}
		return List.of("theverge.com", "arstechnica.com", "engadget.com", "zdnet.com", "bleepingcomputer.com", "tomshardware.com", "howtogeek.com");
	}
}
