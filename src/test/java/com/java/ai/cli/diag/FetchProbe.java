package com.java.ai.cli.diag;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.model.ToolResult;
import com.java.ai.cli.tool.search.WebFetchTool;
import com.java.ai.cli.version.StructuredVersionEvidence;
import com.java.ai.cli.version.VersionProfiles;
import com.java.ai.cli.version.VersionSubject;

/**
 * Diagnostic, not a test: fetches pages with the application's own web_fetch
 * tool (same WebClient, user agent and HTML extractor) and shows exactly what
 * the version rules see.
 *
 * <pre>
 * ./mvnw -q test-compile exec:java -Dexec.classpathScope=test -Dexec.mainClass=com.java.ai.cli.diag.FetchProbe
 * </pre>
 *
 * Prints, for each page: the tool output header, the structured-rule result,
 * and short snippets around the words the rules look for. The full tool output
 * of every page is written to target/fetch-probe/.
 */
public final class FetchProbe {

	private static final Map<String, String> PAGES = new LinkedHashMap<>();
	static {
		PAGES.put("python latest version", "https://www.python.org/downloads/");
		PAGES.put("windows latest version", "https://www.microsoft.com/en-in/software-download/windows11");
		PAGES.put("spring boot latest version", "https://spring.io/projects/spring-boot/");
		PAGES.put("gcc latest version", "https://gcc.gnu.org/news.html");
		PAGES.put("go latest version", "https://go.dev/doc/devel/release");
		PAGES.put("rust latest version", "https://blog.rust-lang.org/releases/");
		PAGES.put("android latest version", "https://developer.android.com/about/versions");
		PAGES.put("C latest version", "https://www.iso.org/standard/82075.html");
		PAGES.put("windows 11 latest version", "https://learn.microsoft.com/en-us/windows/release-health/windows11-release-information");
		PAGES.put("gcc current version", "https://gcc.gnu.org/");
	}

	private static final Pattern PROBE = Pattern.compile(
			"(?i)current\\s+release|download\\s+python|current\\s+[\\w ]{0,30}versions|released|latest|python\\s+3\\.\\d+|version\\s+\\d{2}h\\d|go\\s?1\\.\\d+|rust\\s+1\\.\\d+|android\\s+\\d+|spring\\s+boot\\s+\\d");

	private FetchProbe() {
	}

	public static void main(String[] args) throws Exception {
		Path out = Path.of("target", "fetch-probe");
		Files.createDirectories(out);
		WebFetchTool fetch = new WebFetchTool();
		int index = 0;
		for (Map.Entry<String, String> page : PAGES.entrySet()) {
			index++;
			String question = page.getKey();
			String url = page.getValue();
			System.out.println("\n==================== " + question + "\n" + url);
			ToolResult result;
			try {
				result = fetch.execute(new ToolCall("probe" + index, "web_fetch", "{\"url\":\"" + url + "\"}"));
			} catch (RuntimeException exception) {
				System.out.println("FETCH ERROR: " + exception);
				continue;
			}
			String content = result.content();
			Files.writeString(out.resolve(index + "-" + question.replaceAll("\\W+", "-") + ".txt"), content, StandardCharsets.UTF_8);
			int blank = content.indexOf("\n\n");
			System.out.println("success=" + result.success() + " length=" + content.length());
			System.out.println("--- header:\n" + (blank > 0 ? content.substring(0, blank) : content.substring(0, Math.min(400, content.length()))));
			VersionSubject subject = VersionProfiles.detect(question);
			String finalUrl = content.lines().filter(line -> line.startsWith("URL: ")).findFirst().map(line -> line.substring(5).trim()).orElse(url);
			System.out.println("--- structured rule: " + StructuredVersionEvidence.find(subject, finalUrl, content).map(Object::toString).orElse("NO MATCH"));
			System.out.println("--- snippets the rules look for (first 8):");
			Matcher matcher = PROBE.matcher(content);
			int shown = 0;
			while (matcher.find() && shown < 8) {
				int from = Math.max(0, matcher.start() - 60);
				int to = Math.min(content.length(), matcher.end() + 80);
				System.out.println("  ..." + content.substring(from, to).replaceAll("\\s+", " ") + "...");
				shown++;
			}
			if (shown == 0) {
				System.out.println("  (none) first 300 chars of body: " + (blank > 0 ? content.substring(blank, Math.min(content.length(), blank + 300)) : "").replaceAll("\\s+", " "));
			}
		}
		System.out.println("\nFull page texts written to " + out.toAbsolutePath());
	}
}
