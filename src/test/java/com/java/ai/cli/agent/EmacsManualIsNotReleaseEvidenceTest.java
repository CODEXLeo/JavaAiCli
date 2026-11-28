package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.agent.answer.EvidenceAnswers;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.security.PrivacyFilter;

/**
 * D-69, qwen2.5-coder:3b on 2026-11-28: the only page fetched for "Emacs latest
 * version" was the FAQ of the development manual, which calls the development
 * build "31.1.50" the current version. The evidence-built answer named it; the
 * final guard refused it, and the turn ended without the official search.
 */
class EmacsManualIsNotReleaseEvidenceTest {

	@Test
	void theDevelopmentManualsFaqDoesNotAnswerTheCurrentVersion() throws IOException {
		String page;
		try (InputStream input = getClass().getClassLoader().getResourceAsStream("version-pages/emacs-faq-dev-manual-1128.txt")) {
			page = new String(input.readAllBytes(), StandardCharsets.UTF_8);
		}
		assertTrue(page.contains("31.1.50"), "fixture");
		List<Message> history = new ArrayList<>();
		history.add(Message.user("Emacs latest version"));
		history.add(Message.tool(page));
		ModelResponse response = new EvidenceAnswers(new PrivacyFilter()).genericCurrentVersionResponse("Emacs latest version", history, null);
		assertNull(response == null ? null : response.content(), "answered from the manual");
	}
}
