package com.java.ai.cli.eval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.agent.Agent;
import com.java.ai.cli.tool.AgentContext;
import com.java.ai.cli.agent.SystemPromptManager;
import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.security.PrivacyFilter;

class EvalTest {

	private static final EvalRunner.AgentFactory FACTORY = (model, tools) -> new Agent(model, tools, new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(),
			new PrivacyFilter());

	private static EvalCase evalCase(String id) {
		return EvalCase.loadDefault().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
	}

	@Test
	void questionSetLoadsWithUniqueIds() {
		List<EvalCase> cases = EvalCase.loadDefault();
		assertTrue(cases.size() >= 10);
		assertEquals(cases.size(), cases.stream().map(EvalCase::id).distinct().count());
	}

	@Test
	void gradesSeparateRightRefusedAndWrong() {
		EvalCase python = evalCase("python-latest");
		assertEquals(Grade.CORRECT, Grade.of(python, "Python 3.15.2 is the latest release."));
		assertEquals(Grade.REFUSED, Grade.of(python, "I couldn't verify the requested latest version from the fetched evidence."));
		assertEquals(Grade.WRONG, Grade.of(python, "The latest Python release is 3.13.1."));
		assertEquals(Grade.WRONG, Grade.of(evalCase("spring-boot-latest"), "Spring Boot 4.2.0-RC2 is the latest."), "a release candidate is not the release");
		assertEquals(Grade.CORRECT, Grade.of(evalCase("netaji-birthday"), "He was born on January 23, 1897."));
		// The 2026-11-28 17:06 live run: day and year in separate sentences is still right.
		assertEquals(Grade.CORRECT, Grade.of(evalCase("india-independence"),
				"India\u2019s Independence Day is celebrated on **15 August**. India became independent in **1947**."));
		assertEquals(Grade.WRONG, Grade.of(evalCase("india-independence"), "India's Independence Day is 26 January 1950."));
		// The 2026-11-28 21:18 run (openai): the question asks for the day; the year is not required.
		assertEquals(Grade.CORRECT, Grade.of(evalCase("india-independence"), "India\u2019s Independence Day is celebrated on **15 August** each year."));
		assertEquals(Grade.WRONG, Grade.of(evalCase("india-independence"), "It is celebrated on 115 August."), "not a date");
	}

	/**
	 * Rust 1.100.1 came out after the seed cassette was recorded from a page that
	 * named 1.100.0. The live question set expects 1.100.1; the replay is graded
	 * against what was right when it was recorded.
	 */
	@Test
	void replayIsGradedAgainstTheExpectationRecordedWithTheCassette() throws IOException, URISyntaxException {
		Path file = Path.of(EvalTest.class.getClassLoader().getResource("eval-cassettes/scripted/rust-latest.json").toURI());
		Cassette cassette = Cassette.load(file);
		EvalCase rust = evalCase("rust-latest");
		String answer = FACTORY.create(cassette.replayModel(), cassette.replayTools()).chat(rust.question());
		assertEquals(Grade.WRONG, Grade.of(rust, answer), "today's question set expects the newer release: " + answer);
		assertEquals(Grade.CORRECT, Grade.of(rust.withExpected(cassette.recordedExpected(), cassette.recordedAsOf()), answer));
	}

	/**
	 * The CI check. Seed cassettes (scripted model) must replay correct and stay on
	 * their recording. Recordings of real models must not regress: an answer that was
	 * correct when recorded must still be correct; wrong and refused answers are
	 * expected there and only reported. A change that alters how the application
	 * ranks, checks or builds an answer from these pages fails here.
	 */
	@Test
	void seedCassettesReplayCorrectly() throws IOException, URISyntaxException {
		Path directory = Path.of(EvalTest.class.getClassLoader().getResource("eval-cassettes").toURI());
		List<EvalRunner.Result> results = EvalRunner.replay(EvalCase.loadDefault(), directory, FACTORY);
		List<EvalRunner.Result> seeds = results.stream().filter(r -> r.subject().equals("scripted")).toList();
		assertTrue(seeds.size() >= 10, "seed cassettes found: " + seeds.size());
		for (EvalRunner.Result result : seeds) {
			assertEquals(Grade.CORRECT, result.grade(), result.evalCase().id() + ": " + result.answer() + " " + result.notes());
			assertTrue(result.notes().isEmpty(), result.evalCase().id() + " left its recording: " + result.notes());
		}
		for (EvalRunner.Result result : results) {
			assertFalse(result.regressed(), result.subject() + " " + result.evalCase().id() + " was correct when recorded: " + result.answer() + " " + result.notes());
		}
	}

	@Test
	void recordedRunReplaysToTheSameAnswer() throws IOException, URISyntaxException {
		Path temp = Files.createTempDirectory("eval");
		Path source = Path.of(EvalTest.class.getClassLoader().getResource("eval-cassettes/scripted/emacs-latest.json").toURI());
		Cassette original = Cassette.load(source);
		EvalCase emacs = evalCase("emacs-latest");
		String first = FACTORY.create(original.replayModel(), original.replayTools()).chat(emacs.question());
		// Record a replay, save it, load it, replay again: same answer, no divergence.
		Cassette rerecorded = Cassette.recording(original.modelInfo());
		Cassette fresh = Cassette.load(source);
		String second = FACTORY.create(rerecorded.record(fresh.replayModel()), rerecorded.record(fresh.replayTools())).chat(emacs.question());
		Path saved = temp.resolve("emacs.json");
		rerecorded.save(saved, emacs, second, Grade.of(emacs, second));
		Cassette reloaded = Cassette.load(saved);
		String third = FACTORY.create(reloaded.replayModel(), reloaded.replayTools()).chat(emacs.question());
		assertEquals(first, second);
		assertEquals(first, third);
		assertFalse(reloaded.diverged(), reloaded.divergences().toString());
	}

	@Test
	void onlyALostCorrectAnswerIsARegression() {
		EvalCase python = evalCase("python-latest");
		assertTrue(new EvalRunner.Result(python, "m", Grade.REFUSED, "", 0, List.of(), Grade.CORRECT).regressed());
		assertFalse(new EvalRunner.Result(python, "m", Grade.CORRECT, "", 0, List.of(), Grade.REFUSED).regressed(), "an improvement");
		assertFalse(new EvalRunner.Result(python, "m", Grade.WRONG, "", 0, List.of(), Grade.WRONG).regressed(), "still wrong, as recorded");
		assertFalse(new EvalRunner.Result(python, "m", Grade.WRONG, "", 0, List.of(), null).regressed(), "no recorded grade");
	}

	@Test
	void reportCountsEachModel() {
		EvalCase python = evalCase("python-latest");
		List<EvalRunner.Result> results = List.of(new EvalRunner.Result(python, "a", Grade.CORRECT, "Python 3.15.2", 10, List.of()),
				new EvalRunner.Result(python, "b", Grade.WRONG, "Python 3.13", 10, List.of()));
		Map<String, Map<Grade, Integer>> totals = EvalRunner.totals(results);
		assertEquals(1, (int) totals.get("a").get(Grade.CORRECT));
		assertEquals(1, (int) totals.get("b").get(Grade.WRONG));
		String report = EvalRunner.report(results, "t");
		assertTrue(report.contains("| a | 1 | 0 | 0 | 0 | 100% |"), report);
		assertTrue(report.contains("## Not correct") && report.contains("b · python-latest"), report);
	}

	@Test
	void unrecordedCallsAreReportedAsDivergence() throws IOException {
		Path temp = Files.createTempDirectory("eval");
		Path file = temp.resolve("x.json");
		Files.writeString(file, """
				{"id":"python-latest","question":"Python latest version","model":{"provider":"scripted","model":"seed","endpoint":"none"},
				 "tools":[{"name":"web_search","description":"s","parameters":"{\\"type\\":\\"object\\",\\"properties\\":{\\"query\\":{\\"type\\":\\"string\\"}}}"}],
				 "modelResponses":[{"content":"","toolCalls":[{"id":"s1","name":"web_search","arguments":"{\\"query\\":\\"new query\\"}"}]}],
				 "toolResults":[]}
				""");
		Cassette cassette = Cassette.load(file);
		FACTORY.create(cassette.replayModel(), cassette.replayTools()).chat("Python latest version");
		assertTrue(cassette.diverged());
		assertTrue(cassette.divergences().stream().anyMatch(d -> d.contains("not recorded")), cassette.divergences().toString());
	}
}
