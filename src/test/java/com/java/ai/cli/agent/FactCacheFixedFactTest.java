package com.java.ai.cli.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Base64;
import java.util.Optional;

import org.junit.jupiter.api.Test;

/** 2026-11-28 project review: answers that change were cached with no expiry. */
class FactCacheFixedFactTest {

	@Test
	void answersThatChangeAreNotCached() {
		for (String question : new String[] { "Who is the CEO of Netflix", "Who is the prime minister of the UK", "How far is Voyager 1 from Earth",
				"What is the population of India", "How old is Sachin Tendulkar", "Who is the president of the USA", "Netflix CEO", "Tallest building in the world" }) {
			assertFalse(FactCache.isFixedFact(question), question);
		}
	}

	@Test
	void factsThatDoNotChangeAreCached() {
		for (String question : new String[] { "India Independence day", "Father of computer", "When was the Eiffel Tower built", "Who invented the telephone",
				"Who was the first president of the USA", "Who was the prime minister of India in 1990", "When did the Titanic sink" }) {
			assertTrue(FactCache.isFixedFact(question), question);
		}
	}

	@Test
	void aChangingQuestionIsNeitherSavedNorServed() throws Exception {
		Path directory = Files.createTempDirectory("fact-cache-test");
		FactCache cache = FactCache.at(directory);
		cache.put("Who is the CEO of Netflix", "Ted Sarandos is the CEO.");
		assertEquals(Optional.empty(), cache.get("Who is the CEO of Netflix"));
		// An entry saved by an earlier version is not served either.
		String old = "who is the ceo of netflix\t" + LocalDate.now() + "\t" + Base64.getEncoder().encodeToString("Old answer".getBytes(StandardCharsets.UTF_8)) + "\n";
		Files.writeString(directory.resolve("fact-cache.tsv"), old, StandardCharsets.UTF_8);
		assertEquals(Optional.empty(), cache.get("Who is the CEO of Netflix"));
	}

	@Test
	void entriesOlderThanAYearAreIgnored() throws Exception {
		Path directory = Files.createTempDirectory("fact-cache-test");
		FactCache cache = FactCache.at(directory);
		String answer = Base64.getEncoder().encodeToString("15 August 1947.".getBytes(StandardCharsets.UTF_8));
		Files.writeString(directory.resolve("fact-cache.tsv"), "india independence day\t" + LocalDate.now().minusDays(400) + "\t" + answer + "\n", StandardCharsets.UTF_8);
		assertEquals(Optional.empty(), cache.get("India Independence day"));
		Files.writeString(directory.resolve("fact-cache.tsv"), "india independence day\t" + LocalDate.now().minusDays(30) + "\t" + answer + "\n", StandardCharsets.UTF_8);
		assertEquals(Optional.of("15 August 1947."), cache.get("India Independence day"));
	}
}
