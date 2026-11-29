package com.java.ai.cli.version;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whose version a number is. "Gradle 9 embeds the latest stable release of the Kotlin 2.2.x runtime and uses Kotlin
 * language version 2.2" names Gradle, says "latest stable release" and has 2.2 a few words later, and both the answer
 * builder and the final check accepted Gradle 2.2. A version written right after another name, optionally with
 * "language", "runtime", "plugin" or "version" in between, is that name's version. (D-74)
 */
public final class VersionOwner {

	/* "<Name> [language|runtime|plugin|compiler|api] [version|v] " immediately before the version. */
	private static final Pattern OWNER_BEFORE = Pattern
			.compile("([\\p{Lu}][\\p{L}\\p{N}.+#-]*)\\s+(?:(?:language|runtime|plugin|compiler|api|sdk)\\s+)?(?:version\\s+|v)?$");
	/* Capitalised words that are not names: sentence starts, labels and verbs. */
	private static final Set<String> NOT_NAMES = Set.of("the", "a", "an", "version", "release", "released", "latest", "current", "stable", "newest", "get", "download", "install",
			"installing", "update", "upgrade", "patch", "build", "lts", "ga", "is", "now", "new", "edition", "recommended", "supported", "available", "announcing", "introducing",
			"use", "using", "with", "of", "to", "and", "or", "at", "in", "on", "for", "from", "since", "after", "before", "v", "major", "minor", "feature", "general", "availability");

	private VersionOwner() {
	}

	/**
	 * True when the version that starts at {@code versionStart} in {@code text} is written right after a name that is
	 * not the subject's ("Kotlin 2.2" in a question about Gradle).
	 */
	public static boolean belongsToAnotherName(String text, int versionStart, VersionSubject subject) {
		if (text == null || subject == null || versionStart <= 0 || versionStart > text.length()) {
			return false;
		}
		String before = text.substring(Math.max(0, versionStart - 60), versionStart);
		Matcher owner = OWNER_BEFORE.matcher(before);
		if (!owner.find()) {
			return false;
		}
		String name = owner.group(1).replaceAll("[.,;:]+$", "");
		String lower = name.toLowerCase(Locale.ROOT);
		if (NOT_NAMES.contains(lower)) {
			return false;
		}
		return !isSubjectName(name, subject);
	}

	private static boolean isSubjectName(String name, VersionSubject subject) {
		String lower = name.toLowerCase(Locale.ROOT);
		if (subject.isKnown()) {
			VersionProfile profile = subject.profile();
			return profile.mentionedIn(name) || profile.extraSubjectWords().contains(lower) || profile.id().equals(lower)
					|| Objects.requireNonNullElse(profile.displayName(), "").toLowerCase(Locale.ROOT).contains(lower);
		}
		for (String token : subject.productTokens()) {
			if (token.equalsIgnoreCase(name) || lower.startsWith(token.toLowerCase(Locale.ROOT))) {
				return true;
			}
		}
		return false;
	}
}
