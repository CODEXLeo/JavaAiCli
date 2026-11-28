package com.java.ai.cli.agent;

import com.java.ai.cli.tool.AgentContext;

import com.java.ai.cli.agent.answer.SourceCitations;
import com.java.ai.cli.agent.question.QuestionClassifier;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.model.ToolDefinition;
import com.java.ai.cli.tool.ToolRegistry;

/** Findings from the 2026-11-24 evening run. */
class MultiQuestionAndProvenanceTest {

	@Test
	void severalVersionQuestionsInOneMessageAreAnsweredOneByOne() {
		// Asked exactly like this, only Java was answered.
		List<String> parts = Agent.separateVersionQuestions("Java latest version. Python latest version. SpringBoot latest version. Rust latest version. Windows latest version");
		assertEquals(List.of("Java latest version", "Python latest version", "SpringBoot latest version", "Rust latest version", "Windows latest version"), parts);
	}

	@Test
	void versionQuestionsMixedWithADatedEventQuestionAreAnsweredOneByOne() {
		// The 2026-11-24 20:34 run: nine sentences, the last one about FIFA. It was
		// searched as one query and nothing was answered.
		List<String> parts = Agent.separateVersionQuestions("Android latest version. GCC latest version. C latest version. Java latest version. SpringBoot latest version. Python latest version. Rust latest version. Windows latest version. Fifa 2026 worldcup winner");
		assertEquals(List.of("Android latest version", "GCC latest version", "C latest version", "Java latest version", "SpringBoot latest version", "Python latest version",
				"Rust latest version", "Windows latest version", "Fifa 2026 worldcup winner"), parts);
	}

	@Test
	void ordinaryMessagesAreNotSplit() {
		assertEquals(1, Agent.separateVersionQuestions("Java latest version").size());
		assertEquals(1, Agent.separateVersionQuestions("What is Java? Python latest version.").size(), "not every sentence is a version question");
		assertEquals(1, Agent.separateVersionQuestions("Java latest version. Java 25 latest version.").size(), "same product twice");
		assertEquals(1, Agent.separateVersionQuestions("Use Python 3.12 for this. It works.").size());
		assertEquals(1, Agent.separateVersionQuestions("Fifa 2026 worldcup winner. Who scored?").size(), "a follow-up sentence depends on the first");
		assertEquals(1, Agent.separateVersionQuestions("Fifa 2026 worldcup winner. Olympics 2028 schedule.").size(), "no version question in the message");
	}

	@Test
	void inventedSourcesWithoutAnyToolCallAreRemovedAndFlagged() {
		// "What about others": no research was authorized, and qwen2.5-coder:3b copied the
		// app's own answer format with invented versions and invented source links.
		String invented = "Spring Boot 3.0.4 is the latest current release.\nSource: https://spring.io/projects/spring-boot\n\n"
				+ "Rust 1.64 is the latest current release, released on October 15, 2023.\nSource: https://blog.rust-lang.org/2023/10/15/Rust-1.64";
		assertTrue(SourceCitations.hasFabricatedProvenance(invented));
		ChatModel model = new ChatModel() {
			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				return new ModelResponse(invented);
			}

			@Override
			public ModelInfo info() {
				return new ModelInfo("test", "invent", "test://model");
			}
		};
		Agent agent = new Agent(model, new ToolRegistry(List.of()), new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter());
		String answer = agent.chat("What about others");
		assertFalse(answer.contains("Source: https://"), answer);
		assertTrue(answer.contains("no web research was performed"), answer);
	}

	@Test
	void questionsAboutADateAfterTheTrainingPeriodNeedResearch() {
		// 2026-11-25: answered three times from 2023 memory ("13.05 billion km") with no search.
		assertTrue(QuestionClassifier.isCurrentEventQuestion("How far away is Voyager 1 from Earth on November 18 2026"));
		assertTrue(QuestionClassifier.isCurrentEventQuestion("How far away is Voyager 1 from Earth on November 18 2026? check again"));
		assertTrue(QuestionClassifier.isCurrentEventQuestion("What was the exchange rate on 18 Nov 2026?"));
		assertTrue(QuestionClassifier.isCurrentEventQuestion("Who led the race as of March 2027?"));
		// 2026-11-25 17:46: a noun phrase, no question word, answered from memory.
		assertTrue(QuestionClassifier.isCurrentEventQuestion("Voyager 1 distance on November 19 2026"));
		// Old dates, writing tasks, and undated questions are left alone.
		assertFalse(QuestionClassifier.isCurrentEventQuestion("What happened on July 4 1776?"));
		assertFalse(QuestionClassifier.isCurrentEventQuestion("Write a birthday message for my friend on December 5 2026"));
		assertFalse(QuestionClassifier.isCurrentEventQuestion("India independence day"));
	}

	@Test
	void anInventedSourceLineWithTextBeforeTheUrlIsDetected() {
		// 2026-11-25: "Source: NASA, Voyager 1 Spacecraft (https://www.nasa.gov/voyager)", with no tool call.
		assertTrue(SourceCitations.hasFabricatedProvenance("Voyager 1 is about 13.7 billion miles from Earth.\nSource: NASA, Voyager 1 Spacecraft (https://www.nasa.gov/voyager)"));
		assertFalse(SourceCitations.hasFabricatedProvenance("Voyager 1 was launched in 1977."));
	}
}
