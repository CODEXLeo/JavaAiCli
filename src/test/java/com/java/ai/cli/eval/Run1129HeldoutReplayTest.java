package com.java.ai.cli.eval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.agent.Agent;
import com.java.ai.cli.agent.SystemPromptManager;
import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.AgentContext;

/**
 * D-70, the 2026-11-29 held-out run: Kotlin, Gradle, Maven, Node.js and Kubernetes were refused by every model, because
 * no structural rule read an official page that labels or dates its version without the product name beside it. The
 * loose sentence extractor answered instead with the wrong numbers (Kotlin 2.4, Maven 2.0, Node.js 8, Kubernetes 1.37),
 * and the final guard rejected them. Replayed from the ollama-cloud recordings, each must now be answered correctly
 * from its own recording.
 */
class Run1129HeldoutReplayTest {

	private static final EvalRunner.AgentFactory FACTORY = (model, tools) -> new Agent(model, tools, new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")),
			AgentContext.allowAllTools(), new PrivacyFilter());

	@Test
	void officialReleasePagesAnswerTheHeldOutVersionQuestions() throws IOException, URISyntaxException {
		List<EvalCase> cases;
		try (InputStream input = getClass().getClassLoader().getResourceAsStream("eval/heldout-questions.json")) {
			cases = EvalCase.parse(new String(input.readAllBytes(), StandardCharsets.UTF_8));
		}
		Path directory = Path.of(getClass().getClassLoader().getResource("heldout-1129").toURI());
		List<EvalRunner.Result> results = EvalRunner.replay(cases, directory, FACTORY);
		assertEquals(5, results.size());
		for (EvalRunner.Result result : results) {
			assertEquals(Grade.CORRECT, result.grade(), result.evalCase().id() + ": " + result.answer());
			assertTrue(result.notes().isEmpty(), result.evalCase().id() + " left its recording: " + result.notes());
			assertTrue(result.answer().contains("Source: https://"), result.answer());
		}
	}
}
