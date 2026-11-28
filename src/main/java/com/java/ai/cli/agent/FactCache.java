package com.java.ai.cli.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Logger;

import com.java.ai.cli.search.WebSearchDirective;

/**
 * Verified answers to plain factual questions ("India Independence day"), kept on
 * disk so asking again costs no search and no wait. Only answers that passed the
 * number check against a fetched page are saved, and only for facts that do not
 * change (see {@link #isFixedFact}). Entries older than {@value #MAXIMUM_AGE_DAYS}
 * days are ignored as a backstop; delete the file to clear them all.
 *
 * <p>
 * Enabled only when the system property {@value #DIRECTORY_PROPERTY} names a
 * directory. The CLI sets it to ~/.java-ai-cli; tests leave it unset, so they
 * never touch the user's cache.
 *
 * <p>
 * File format, one entry per line: key TAB date TAB base64(answer).
 */
final class FactCache {

	static final String DIRECTORY_PROPERTY = "java-ai-cli.fact-cache.dir";
	private static final String FILE_NAME = "fact-cache.tsv";
	private static final Logger LOGGER = Logger.getLogger(FactCache.class.getName());

	static final int MAXIMUM_AGE_DAYS = 365;

	/*
	 * 2026-11-28 project review: "Who is the CEO of Netflix", "How far is Voyager 1
	 * from Earth", "What is the population of India" and "How old is Sachin
	 * Tendulkar" all passed as plain facts and would have been replayed for ever.
	 */
	private static final java.util.regex.Pattern ALWAYS_CHANGING = java.util.regex.Pattern.compile("(?i)\\b(?:who\\s+(?:is|are)|who's|current(?:ly)?|now|still|today|tonight|"
			+ "this\\s+(?:week|month|year)|latest|population|how\\s+old|age|ages|how\\s+far|distance|net\\s+worth|worth|price|prices|cost|costs|rate|rates|rank|ranked|ranking|"
			+ "rankings|record|records|tallest|richest|largest|biggest|fastest|oldest|youngest|most|least|best|top|weather|score|standings)\\b");
	private static final java.util.regex.Pattern OFFICE = java.util.regex.Pattern.compile("(?i)\\b(?:ceo|cto|cfo|president|prime\\s+minister|minister|chancellor|chief|governor|"
			+ "mayor|chair(?:man|woman|person)?|captain|coach|manager|leader|head|owner|king|queen|monarch|pope|champion|champions|holder|director|secretary|speaker|editor)\\b");
	private static final java.util.regex.Pattern PAST = java.util.regex.Pattern.compile("(?i)\\b(?:was|were|first|former|founding|in\\s+(?:1[0-9]|20)\\d{2})\\b");

	/**
	 * Whether the answer stays true: dates of past events, inventors, founders. An
	 * office holder counts only when asked about in the past ("who was the first
	 * president").
	 */
	static boolean isFixedFact(String question) {
		String text = WebSearchDirective.strip(question == null ? "" : question);
		if (ALWAYS_CHANGING.matcher(text).find()) {
			return false;
		}
		return !OFFICE.matcher(text).find() || PAST.matcher(text).find();
	}

	private final Path file;

	private FactCache(Path file) {
		this.file = file;
	}

	/** The cache named by the system property, or empty when caching is off. */
	static Optional<FactCache> fromSystemProperty() {
		String directory = System.getProperty(DIRECTORY_PROPERTY);
		if (directory == null || directory.isBlank()) {
			return Optional.empty();
		}
		return Optional.of(new FactCache(Path.of(directory).resolve(FILE_NAME)));
	}

	static FactCache at(Path directory) {
		return new FactCache(directory.resolve(FILE_NAME));
	}

	/**
	 * "India Independence day. search web", "india independence day?" and "India
	 * Independence Day" share one key.
	 */
	static String key(String question) {
		String text = WebSearchDirective.strip(question == null ? "" : question).toLowerCase(Locale.ROOT);
		return text.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
	}

	synchronized Optional<String> get(String question) {
		String key = key(question);
		if (key.isEmpty() || !isFixedFact(question)) {
			return Optional.empty();
		}
		String[] entry = read().get(key);
		if (entry == null || isTooOld(entry[0])) {
			return Optional.empty();
		}
		return Optional.of(new String(Base64.getDecoder().decode(entry[1]), StandardCharsets.UTF_8));
	}

	synchronized void put(String question, String answer) {
		String key = key(question);
		if (key.isEmpty() || answer == null || answer.isBlank() || !isFixedFact(question)) {
			return;
		}
		Map<String, String[]> entries = read();
		entries.put(key, new String[] { LocalDate.now().toString(), Base64.getEncoder().encodeToString(answer.getBytes(StandardCharsets.UTF_8)) });
		StringBuilder text = new StringBuilder();
		entries.forEach((entryKey, value) -> text.append(entryKey).append('\t').append(value[0]).append('\t').append(value[1]).append('\n'));
		try {
			Files.createDirectories(file.getParent());
			Path temporary = file.resolveSibling(FILE_NAME + ".tmp");
			Files.writeString(temporary, text, StandardCharsets.UTF_8);
			try {
				Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (java.nio.file.AtomicMoveNotSupportedException notAtomic) {
				Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException | UnsupportedOperationException exception) {
			LOGGER.warning("[fact-cache] Could not save " + file + ": " + exception.getMessage());
		}
	}

	private static boolean isTooOld(String savedOn) {
		try {
			return LocalDate.parse(savedOn.trim()).isBefore(LocalDate.now().minusDays(MAXIMUM_AGE_DAYS));
		} catch (java.time.format.DateTimeParseException exception) {
			return true;
		}
	}

	private Map<String, String[]> read() {
		Map<String, String[]> entries = new LinkedHashMap<>();
		if (!Files.isRegularFile(file)) {
			return entries;
		}
		try {
			for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
				String[] parts = line.split("\t", 3);
				if (parts.length == 3 && !parts[0].isBlank()) {
					entries.put(parts[0], new String[] { parts[1], parts[2].trim() });
				}
			}
		} catch (IOException | IllegalArgumentException exception) {
			LOGGER.warning("[fact-cache] Could not read " + file + ": " + exception.getMessage());
		}
		return entries;
	}
}
