package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

class PageCaptureTest {

	@Test
	void debugModeSavesEachToolResultVerbatimWithAnIndex() throws Exception {
		Path temp = Files.createTempDirectory("page-capture-test");
		String debug = System.getProperty("java-ai-cli.agent.debug");
		String dir = System.getProperty("java-ai-cli.capture.dir");
		try {
			System.setProperty("java-ai-cli.agent.debug", "true");
			System.setProperty("java-ai-cli.capture.dir", temp.toString());
			String page = "URL: https://www.iso.org/standard/82075.html\nHTTP status: 200\nTitle: ISO/IEC 9899:2024\n\nStatus : Published";
			PageCapture.capture("C latest version", "web_fetch", "https://www.iso.org/standard/82075.html", page);
			List<Path> runs;
			try (var stream = Files.list(temp)) {
				runs = stream.toList();
			}
			assertEquals(1, runs.size(), "one folder per run");
			List<Path> files;
			try (var stream = Files.list(runs.getFirst())) {
				files = stream.sorted().toList();
			}
			Path saved = files.stream().filter(path -> path.getFileName().toString().endsWith("web_fetch-www.iso.org-standard-82075.html.txt")).findFirst().orElseThrow(() -> new AssertionError(files.toString()));
			assertEquals(page, Files.readString(saved), "saved exactly as the rules read it");
			String index = Files.readString(runs.getFirst().resolve("index.tsv"));
			assertTrue(index.contains("web_fetch\thttps://www.iso.org/standard/82075.html\tC latest version\t" + saved.getFileName()), index);
		} finally {
			restore("java-ai-cli.agent.debug", debug);
			restore("java-ai-cli.capture.dir", dir);
		}
	}

	@Test
	void fileNamesAreSafe() {
		assertEquals("www.iso.org-standard-82075.html", PageCapture.slug("https://www.iso.org/standard/82075.html"));
		assertEquals("C-latest-version", PageCapture.slug("C latest version"));
		assertEquals("result", PageCapture.slug("///"));
	}

	private static void restore(String key, String value) {
		if (value == null) {
			System.clearProperty(key);
		} else {
			System.setProperty(key, value);
		}
	}
}
