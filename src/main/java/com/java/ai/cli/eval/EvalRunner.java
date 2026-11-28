package com.java.ai.cli.eval;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import com.java.ai.cli.agent.Agent;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.tool.ToolRegistry;

/**
 * Runs the question set against one or more models and grades every answer.
 *
 * <p>
 * Each question runs in a new agent, so no answer depends on an earlier
 * question. Live runs use the real model and tools and can record a cassette per
 * question; replays run the same application code against recorded cassettes.
 */
public final class EvalRunner {

	/** Builds an agent around a model and its tools (prompts, context, privacy filter). */
	@FunctionalInterface
	public interface AgentFactory {
		Agent create(ChatModel model, ToolRegistry tools);
	}

	/**
	 * @param subject the model the question ran on ("openai", "ollama-local")
	 * @param notes   divergences from the recording, or the error message
	 */
	public record Result(EvalCase evalCase, String subject, Grade grade, String answer, long millis, List<String> notes, Grade recordedGrade) {
		public Result {
			notes = List.copyOf(notes);
		}

		public Result(EvalCase evalCase, String subject, Grade grade, String answer, long millis, List<String> notes) {
			this(evalCase, subject, grade, answer, millis, notes, null);
		}

		/** A replay of an answer that was correct when recorded and is not correct now. */
		public boolean regressed() {
			return recordedGrade == Grade.CORRECT && grade != Grade.CORRECT;
		}
	}

	private EvalRunner() {
	}

	/**
	 * Asks every question with a fresh model and tool set. With a record
	 * directory, writes {@code <dir>/<subject>/<id>.json} for each question.
	 */
	public static List<Result> live(List<EvalCase> cases, String subject, Supplier<ChatModel> model, Supplier<ToolRegistry> tools, AgentFactory factory, Path recordDirectory) {
		List<Result> results = new ArrayList<>();
		for (EvalCase evalCase : cases) {
			long start = System.nanoTime();
			try {
				ChatModel real = model.get();
				Cassette cassette = Cassette.recording(real.info());
				Agent agent = recordDirectory == null ? factory.create(real, tools.get()) : factory.create(cassette.record(real), cassette.record(tools.get()));
				String answer = agent.chat(evalCase.question());
				Grade grade = Grade.of(evalCase, answer);
				if (recordDirectory != null) {
					cassette.save(recordDirectory.resolve(fileName(subject)).resolve(evalCase.id() + ".json"), evalCase, answer, grade);
				}
				results.add(new Result(evalCase, subject, grade, answer, elapsed(start), List.of()));
			} catch (IOException | RuntimeException exception) {
				results.add(new Result(evalCase, subject, Grade.ERROR, "", elapsed(start), List.of(describe(exception))));
			}
		}
		return results;
	}

	/**
	 * Replays every cassette under {@code <dir>/<subject>/}. A question with no
	 * cassette for a subject is left out of that subject's results.
	 */
	public static List<Result> replay(List<EvalCase> cases, Path directory, AgentFactory factory) throws IOException {
		List<Result> results = new ArrayList<>();
		List<Path> subjects;
		try (Stream<Path> listing = Files.list(directory)) {
			subjects = listing.filter(Files::isDirectory).sorted().toList();
		}
		for (Path subjectDirectory : subjects) {
			String subject = subjectDirectory.getFileName().toString();
			for (EvalCase evalCase : cases) {
				Path file = subjectDirectory.resolve(evalCase.id() + ".json");
				if (!Files.isRegularFile(file)) {
					continue;
				}
				long start = System.nanoTime();
				try {
					Cassette cassette = Cassette.load(file);
					EvalCase graded = cassette.recordedExpected().isEmpty() ? evalCase : evalCase.withExpected(cassette.recordedExpected(), cassette.recordedAsOf());
					String answer = factory.create(cassette.replayModel(), cassette.replayTools()).chat(evalCase.question());
					results.add(new Result(graded, subject, Grade.of(graded, answer), answer, elapsed(start), cassette.divergences(), cassette.recordedGrade()));
				} catch (IOException | RuntimeException exception) {
					results.add(new Result(evalCase, subject, Grade.ERROR, "", elapsed(start), List.of(describe(exception))));
				}
			}
		}
		return results;
	}

	/** Counts per subject, in first-seen order. */
	public static Map<String, Map<Grade, Integer>> totals(List<Result> results) {
		Map<String, Map<Grade, Integer>> totals = new LinkedHashMap<>();
		for (Result result : results) {
			Map<Grade, Integer> counts = totals.computeIfAbsent(result.subject(), ignored -> {
				Map<Grade, Integer> empty = new LinkedHashMap<>();
				for (Grade grade : Grade.values()) {
					empty.put(grade, 0);
				}
				return empty;
			});
			counts.merge(result.grade(), 1, Integer::sum);
		}
		return totals;
	}

	/** A Markdown report: totals per model, a question-by-model grid, then the misses. */
	public static String report(List<Result> results, String title) {
		StringBuilder out = new StringBuilder("# ").append(title).append("\n\n");
		out.append("| Model | Correct | Refused | Wrong | Error | Accuracy | Mean time |\n|---|---:|---:|---:|---:|---:|---:|\n");
		Map<String, Map<Grade, Integer>> totals = totals(results);
		for (Map.Entry<String, Map<Grade, Integer>> entry : totals.entrySet()) {
			Map<Grade, Integer> counts = entry.getValue();
			int total = counts.values().stream().mapToInt(Integer::intValue).sum();
			double meanSeconds = results.stream().filter(r -> r.subject().equals(entry.getKey())).mapToLong(Result::millis).average().orElse(0) / 1000.0;
			out.append(String.format(Locale.ROOT, "| %s | %d | %d | %d | %d | %.0f%% | %.1f s |%n", entry.getKey(), counts.get(Grade.CORRECT), counts.get(Grade.REFUSED), counts.get(Grade.WRONG),
					counts.get(Grade.ERROR), total == 0 ? 0.0 : 100.0 * counts.get(Grade.CORRECT) / total, meanSeconds));
		}
		out.append("\n✓ correct · – refused (said it could not verify) · ✗ wrong · ! error · * replay left its recording\n\n");
		Set<String> subjects = totals.keySet();
		out.append("| Question |");
		subjects.forEach(subject -> out.append(' ').append(subject).append(" |"));
		out.append("\n|---|");
		subjects.forEach(subject -> out.append(":---:|"));
		out.append('\n');
		Set<String> ids = new LinkedHashSet<>();
		results.forEach(result -> ids.add(result.evalCase().id()));
		for (String id : ids) {
			EvalCase evalCase = results.stream().filter(r -> r.evalCase().id().equals(id)).findFirst().orElseThrow().evalCase();
			out.append("| ").append(evalCase.question().replace("|", "/")).append(" |");
			for (String subject : subjects) {
				Result result = results.stream().filter(r -> r.subject().equals(subject) && r.evalCase().id().equals(id)).findFirst().orElse(null);
				out.append(' ').append(result == null ? " " : result.grade().mark() + (result.notes().isEmpty() || result.grade() == Grade.ERROR ? "" : "*")).append(" |");
			}
			out.append('\n');
		}
		List<Result> misses = results.stream().filter(r -> r.grade() != Grade.CORRECT || !r.notes().isEmpty()).toList();
		if (!misses.isEmpty()) {
			out.append("\n## Not correct\n\n");
			for (Result miss : misses) {
				out.append("- **").append(miss.subject()).append(" · ").append(miss.evalCase().id()).append("** (").append(miss.grade().name().toLowerCase(Locale.ROOT))
						.append(miss.regressed() ? "; REGRESSION, correct when recorded" : "").append("): ")
						.append(oneLine(miss.answer(), 220));
				miss.notes().forEach(note -> out.append(" — ").append(oneLine(note, 160)));
				out.append('\n');
			}
		}
		return out.toString();
	}

	private static String oneLine(String text, int max) {
		String line = Objects.requireNonNullElse(text, "").replaceAll("\\s+", " ").trim();
		return line.length() <= max ? line : line.substring(0, max - 1) + "…";
	}

	static String fileName(String subject) {
		return subject.replaceAll("[^A-Za-z0-9._-]", "_");
	}

	private static long elapsed(long start) {
		return (System.nanoTime() - start) / 1_000_000;
	}

	private static String describe(Exception exception) {
		String message = exception.getMessage();
		return exception.getClass().getSimpleName() + (message == null || message.isBlank() ? "" : ": " + message);
	}
}
