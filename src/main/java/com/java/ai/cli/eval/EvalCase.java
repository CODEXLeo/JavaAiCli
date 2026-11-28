package com.java.ai.cli.eval;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import com.java.ai.cli.json.JsonParser;

/**
 * One evaluation question and how to recognize a correct answer.
 *
 * @param id       short stable name, used for cassette files ("java-latest")
 * @param question the question exactly as a user would type it
 * @param expected patterns of which at least one must occur in a correct answer
 * @param category what the question exercises ("current-version", "date", ...)
 * @param asOf     the date the expected answer was last confirmed; a newer release
 *                 makes a live answer "wrong" until the question set is updated
 */
public record EvalCase(String id, String question, List<Pattern> expected, String category, String asOf) {

	public static final String RESOURCE = "eval/questions.json";

	public EvalCase {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(question, "question");
		expected = List.copyOf(expected);
		if (expected.isEmpty()) {
			throw new IllegalArgumentException("question " + id + " has no expected answer");
		}
	}

	/** The same question graded against other patterns, such as those a cassette recorded. */
	public EvalCase withExpected(List<String> patterns, String recordedAsOf) {
		List<Pattern> compiled = new ArrayList<>();
		for (String pattern : patterns) {
			compiled.add(Pattern.compile(pattern, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
		}
		return new EvalCase(id, question, compiled, category, recordedAsOf == null ? asOf : recordedAsOf);
	}

	/** True when the answer contains one of the expected patterns. */
	public boolean matches(String answer) {
		String text = Objects.requireNonNullElse(answer, "");
		return expected.stream().anyMatch(pattern -> pattern.matcher(text).find());
	}

	/** The question set on the classpath. */
	public static List<EvalCase> loadDefault() {
		try (InputStream input = EvalCase.class.getClassLoader().getResourceAsStream(RESOURCE)) {
			if (input == null) {
				throw new IllegalStateException(RESOURCE + " not found on the classpath");
			}
			return parse(new String(input.readAllBytes(), StandardCharsets.UTF_8));
		} catch (IOException exception) {
			throw new IllegalStateException("Cannot read " + RESOURCE, exception);
		}
	}

	public static List<EvalCase> load(Path file) throws IOException {
		return parse(Files.readString(file, StandardCharsets.UTF_8));
	}

	@SuppressWarnings("unchecked")
	public static List<EvalCase> parse(String json) {
		Map<String, Object> root = JsonParser.parseObject(json);
		String defaultAsOf = (String) root.get("asOf");
		List<EvalCase> cases = new ArrayList<>();
		for (Object entry : (List<Object>) root.getOrDefault("questions", List.of())) {
			Map<String, Object> map = (Map<String, Object>) entry;
			List<Pattern> expected = new ArrayList<>();
			for (Object pattern : (List<Object>) map.getOrDefault("expected", List.of())) {
				expected.add(Pattern.compile((String) pattern, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
			}
			cases.add(new EvalCase((String) map.get("id"), (String) map.get("question"), expected, (String) map.getOrDefault("category", "general"),
					(String) map.getOrDefault("asOf", defaultAsOf)));
		}
		return List.copyOf(cases);
	}
}
