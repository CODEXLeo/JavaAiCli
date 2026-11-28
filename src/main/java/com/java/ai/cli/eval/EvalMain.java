package com.java.ai.cli.eval;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import com.java.ai.cli.agent.Agent;
import com.java.ai.cli.tool.AgentContext;
import com.java.ai.cli.agent.SystemPromptManager;
import com.java.ai.cli.config.Configuration;
import com.java.ai.cli.routing.ModelRouter;
import com.java.ai.cli.search.SearchManager;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.security.SecretManager;
import com.java.ai.cli.tool.DefaultToolRegistry;

/**
 * Command-line evaluation.
 *
 * <pre>
 * live:    --models ollama-local,openai [--record DIR]
 * offline: --replay DIR
 * both:    [--questions FILE] [--only id,id] [--out FILE] [--fail-on-wrong] [--fail-on-regression]
 * </pre>
 *
 * The report is printed and written to {@code target/eval/} (or {@code --out}).
 * {@code --fail-on-wrong} exits with status 1 when any answer is wrong or
 * errors. {@code --fail-on-regression} exits with status 1 when a replayed
 * answer that was correct when recorded is no longer correct: the CI check for
 * recordings of real models, whose wrong answers are expected.
 */
public final class EvalMain {

	private EvalMain() {
	}

	public static void main(String[] args) throws IOException {
		Options options = Options.parse(args);
		List<EvalCase> cases = options.questions == null ? EvalCase.loadDefault() : EvalCase.load(options.questions);
		if (!options.only.isEmpty()) {
			cases = cases.stream().filter(c -> options.only.contains(c.id())).toList();
		}
		Configuration configuration = new Configuration();
		EvalRunner.AgentFactory factory = (model, tools) -> new Agent(model, tools, new SystemPromptManager(configuration.agent(), configuration.applicationName(), model.info()),
				AgentContext.from(configuration.agent()), new PrivacyFilter(configuration.privacy()));
		List<EvalRunner.Result> results = new ArrayList<>();
		String mode;
		if (options.replay != null) {
			mode = "replay of " + options.replay;
			results.addAll(EvalRunner.replay(cases, options.replay, factory));
		} else {
			mode = options.record == null ? "live" : "live, recorded to " + options.record;
			ModelRouter router = new ModelRouter(configuration);
			SearchManager searchManager = new SearchManager(configuration.search(), new SecretManager(configuration.secret()));
			searchManager.setAutomaticRoutingEnabled(true);
			List<String> models = options.models.isEmpty() ? List.of(router.defaultModelId()) : options.models;
			for (String modelId : models) {
				System.out.println("Evaluating " + modelId + " on " + cases.size() + " questions ...");
				results.addAll(EvalRunner.live(cases, modelId, () -> router.route(modelId), () -> DefaultToolRegistry.create(searchManager), factory, options.record));
			}
		}
		String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
		String report = EvalRunner.report(results, "Evaluation " + stamp.substring(0, 8) + " (" + mode + ")");
		Path out = options.out != null ? options.out : Path.of("target", "eval", "report-" + stamp + ".md");
		Files.createDirectories(out.toAbsolutePath().getParent());
		Files.writeString(out, report, StandardCharsets.UTF_8);
		System.out.println();
		System.out.println(report);
		System.out.println("Report written to " + out);
		boolean failed = results.stream().anyMatch(r -> r.grade() == Grade.WRONG || r.grade() == Grade.ERROR);
		boolean regressed = results.stream().anyMatch(EvalRunner.Result::regressed);
		if ((options.failOnWrong && failed) || (options.failOnRegression && regressed)) {
			System.exit(1);
		}
	}

	record Options(List<String> models, Path record, Path replay, Path questions, Set<String> only, Path out, boolean failOnWrong, boolean failOnRegression) {

		static Options parse(String[] args) {
			List<String> models = List.of();
			Path record = null;
			Path replay = null;
			Path questions = null;
			Set<String> only = Set.of();
			Path out = null;
			boolean failOnWrong = false;
			boolean failOnRegression = false;
			for (int i = 0; i < args.length; i++) {
				String arg = args[i];
				switch (arg) {
				case "--models" -> models = Arrays.stream(value(args, ++i, arg).split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
				case "--record" -> record = Path.of(value(args, ++i, arg));
				case "--replay" -> replay = Path.of(value(args, ++i, arg));
				case "--questions" -> questions = Path.of(value(args, ++i, arg));
				case "--only" -> only = Set.of(value(args, ++i, arg).split(","));
				case "--out" -> out = Path.of(value(args, ++i, arg));
				case "--fail-on-wrong" -> failOnWrong = true;
				case "--fail-on-regression" -> failOnRegression = true;
				default -> throw new IllegalArgumentException("Unknown option " + arg + ". Options: --models a,b --record DIR --replay DIR --questions FILE --only id,id --out FILE --fail-on-wrong --fail-on-regression");
				}
			}
			if (replay != null && (record != null || !models.isEmpty())) {
				throw new IllegalArgumentException("--replay runs offline; it cannot be combined with --models or --record");
			}
			return new Options(models, record, replay, questions, only, out, failOnWrong, failOnRegression);
		}

		private static String value(String[] args, int index, String option) {
			if (index >= args.length) {
				throw new IllegalArgumentException(option + " needs a value");
			}
			return args[index];
		}
	}
}
