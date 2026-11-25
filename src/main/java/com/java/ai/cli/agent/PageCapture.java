package com.java.ai.cli.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Debug aid: saves every web_search and web_fetch result exactly as the
 * application received it, so a failed run can be turned into a test fixture
 * without re-fetching anything.
 *
 * <p>
 * Active only with {@code -Djava-ai-cli.agent.debug=true}. Files go to
 * {@code target/fetched-pages/<run timestamp>/} (override with
 * {@code -Djava-ai-cli.capture.dir=...}); {@code target/} is not committed. Each
 * result is one file, {@code 007-web_fetch-www.iso.org-standard-82075.html.txt},
 * holding the tool output verbatim (the same text the version rules read), and
 * {@code index.tsv} lists number, tool, target and question for every file.
 *
 * <p>
 * The files contain public pages and the questions asked in the session. Nothing
 * is written when debug mode is off, and a failure to write never affects the
 * answer.
 */
final class PageCapture {

	private static final System.Logger LOGGER = System.getLogger(PageCapture.class.getName());
	private static final AtomicInteger SEQUENCE = new AtomicInteger();
	private static volatile Path runDirectory;

	private PageCapture() {
	}

	static boolean enabled() {
		return Boolean.getBoolean("java-ai-cli.agent.debug");
	}

	static void capture(String question, String tool, String target, String content) {
		if (!enabled() || content == null) {
			return;
		}
		try {
			Path directory = runDirectory();
			int number = SEQUENCE.incrementAndGet();
			String name = String.format(Locale.ROOT, "%03d-%s-%s.txt", number, tool, slug(target));
			Files.writeString(directory.resolve(name), content, StandardCharsets.UTF_8);
			String row = number + "\t" + tool + "\t" + oneLine(target) + "\t" + oneLine(question) + "\t" + name + System.lineSeparator();
			Files.writeString(directory.resolve("index.tsv"), row, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (IOException | RuntimeException exception) {
			LOGGER.log(System.Logger.Level.WARNING, "[capture] Could not save the tool result: " + exception.getMessage());
		}
	}

	private static Path runDirectory() throws IOException {
		Path directory = runDirectory;
		if (directory == null) {
			synchronized (PageCapture.class) {
				if (runDirectory == null) {
					Path base = Path.of(System.getProperty("java-ai-cli.capture.dir", "target/fetched-pages"));
					runDirectory = Files.createDirectories(base.resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT))));
					LOGGER.log(System.Logger.Level.INFO, "[capture] Saving web tool results to " + runDirectory.toAbsolutePath());
				}
				directory = runDirectory;
			}
		}
		return directory;
	}

	/** "https://www.iso.org/standard/82075.html" -> "www.iso.org-standard-82075.html", at most 80 characters. */
	static String slug(String target) {
		String text = target == null ? "" : target.replaceFirst("(?i)^(?:query|hostPath)=\"?", "").replaceFirst("(?i)^https?://", "").replaceAll("\"$", "");
		String slug = text.replaceAll("[^A-Za-z0-9._-]+", "-").replaceAll("-{2,}", "-").replaceAll("^-|-$", "");
		if (slug.isEmpty()) {
			slug = "result";
		}
		return slug.length() > 80 ? slug.substring(0, 80) : slug;
	}

	private static String oneLine(String text) {
		return text == null ? "" : text.replaceAll("[\\t\\r\\n]+", " ").strip();
	}
}
