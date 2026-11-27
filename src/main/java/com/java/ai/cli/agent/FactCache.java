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
 * number check against a fetched page are saved. A fact like a date of
 * independence does not change, so entries do not expire; delete the file to clear
 * them.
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
		if (key.isEmpty()) {
			return Optional.empty();
		}
		String[] entry = read().get(key);
		return entry == null ? Optional.empty() : Optional.of(new String(Base64.getDecoder().decode(entry[1]), StandardCharsets.UTF_8));
	}

	synchronized void put(String question, String answer) {
		String key = key(question);
		if (key.isEmpty() || answer == null || answer.isBlank()) {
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
