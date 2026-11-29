package com.java.ai.cli.agent;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.java.ai.cli.version.VersionProfile;
import com.java.ai.cli.version.VersionProfiles;

/**
 * Corrects a misspelled product name in a current-version question: "latset jva verison" becomes "latest java
 * version" (the intent words are fixed first by {@link IntentTypoCorrector}).
 *
 * <p>
 * Why: the misspelling reached the search query unchanged, and the relevance filter then required the token "jva" in
 * every result. It rejected javaalmanac.io, oracle.com and jdk.java.net for missing it and kept the one page that had
 * it, the homepage of JVA Consulting Engineers. {@code VersionProfiles.misspelledProfile} (D-59) already recognised
 * longer misspelt names such as "pyhton" as the subject, but only for the subject: the question text, and so every
 * search query built from it, kept the misspelling. Rewriting the word once here fixes both. Names under five letters
 * (Java, Node, Rust), which D-59 leaves out, are covered here because their English neighbours are protected. (D-72)
 *
 * <p>
 * A word is rewritten only when all of these hold:
 * <ul>
 * <li>the message is a current-version question;</li>
 * <li>no registered product is named in it literally (so "latest node version" is never touched);</li>
 * <li>the word has three or more letters, is one edit (insertion, deletion, substitution, adjacent transposition; two
 * for names of nine or more letters) from exactly one registered product name of four or more letters, and starts with
 * the same letter;</li>
 * <li>the word is not an English word one edit from a product name ("rest" is not "rust", "none" is not "node");</li>
 * <li>after the rewrite the product is recognised.</li>
 * </ul>
 * Product names come from version-profiles.json, so a new profile is covered without a code change; its English
 * neighbours belong in {@link #PROTECTED}.
 */
public final class ProductTypoCorrector {

	/* English words one edit from a product name, with the product's first letter. Never rewritten. */
	private static final Set<String> PROTECTED = Set.of(
			// rust
			"rest", "ruse", "rush", "runt", "rusk", "rusty", "rut", "rusts",
			// node
			"none", "nose", "note", "nude", "nods", "nodal", "nod",
			// gradle
			"grade", "graded", "grader", "grades",
			// windows
			"window", "widows", "winnows",
			// docker
			"docket", "dicker", "decker", "docked", "dockers",
			// spring, boot
			"sprint", "sprang", "sprung", "string", "springy", "boat", "bout", "book", "boom", "boon", "boor", "booth", "bolt", "bot", "boob", "boots",
			// maven, emacs, kotlin, python, java, ollama, android, kubernetes: no common English neighbour
			"mavens");
	private static final Pattern WORD = Pattern.compile("\\p{L}+");
	private static final int MIN_WORD = 3;
	private static final int MIN_NAME = 4;

	private ProductTypoCorrector() {
	}

	/** The question with one misspelled product name corrected, or the same instance when nothing qualifies. */
	public static String correct(String input) {
		if (input == null || input.isBlank() || !ResearchAnswerGuard.isCurrentVersionQuestion(input) || namesProductLiterally(input)) {
			return input;
		}
		Matcher matcher = WORD.matcher(input);
		while (matcher.find()) {
			String word = matcher.group();
			String name = nearestName(word.toLowerCase(Locale.ROOT));
			if (name == null) {
				continue;
			}
			String replacement = Character.isUpperCase(word.charAt(0)) ? Character.toUpperCase(name.charAt(0)) + name.substring(1) : name;
			String corrected = input.substring(0, matcher.start()) + replacement + input.substring(matcher.end());
			if (namesProductLiterally(corrected)) {
				return corrected;
			}
		}
		return input;
	}

	private static boolean namesProductLiterally(String text) {
		return VersionProfiles.all().stream().anyMatch(profile -> profile.mentionedIn(text));
	}

	static String nearestName(String word) {
		if (word.length() < MIN_WORD || PROTECTED.contains(word)) {
			return null;
		}
		Set<String> names = names();
		if (names.contains(word)) {
			return null;
		}
		String found = null;
		for (String name : names) {
			int allowed = name.length() >= 9 ? 2 : 1; // as in VersionProfiles.misspelledProfile (D-59)
			if (name.charAt(0) != word.charAt(0) || Math.abs(name.length() - word.length()) > allowed) {
				continue;
			}
			int distance = IntentTypoCorrector.damerauLevenshtein(word, name);
			if (distance == 0 || distance > allowed) {
				continue;
			}
			if (found != null && !found.equals(name)) {
				return null; // ambiguous
			}
			found = name;
		}
		return found;
	}

	/** Every word of four or more letters in a registered product's id or display name ("spring", "boot", "maven", ...). */
	static Set<String> names() {
		Set<String> names = new LinkedHashSet<>();
		for (VersionProfile profile : VersionProfiles.all()) {
			for (String part : (profile.id() + " " + profile.displayName()).toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) {
				if (part.length() >= MIN_NAME && !part.equals("apache")) {
					names.add(part);
				}
			}
		}
		return names;
	}
}
