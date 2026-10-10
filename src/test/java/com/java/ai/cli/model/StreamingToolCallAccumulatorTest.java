package com.java.ai.cli.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.exception.ModelException;

class StreamingToolCallAccumulatorTest {

	@Test
	void shouldAccumulateJsonAcrossArbitraryFragments() {
		StreamingToolCallAccumulator accumulator = new StreamingToolCallAccumulator("generated-1");
		accumulator.setId("call-1");
		accumulator.setName("web_search");
		accumulator.appendArguments("{\"query\":\"Java ");
		accumulator.appendArguments("Spring Boot\"}");
		ToolCall call = accumulator.toToolCall();
		assertEquals("call-1", call.id());
		assertEquals("web_search", call.name());
		assertEquals("{\"query\":\"Java Spring Boot\"}", call.argumentsJson());
	}

	@Test
	void shouldPreserveWhitespaceInsideFragmentedJsonStrings() {
		StreamingToolCallAccumulator accumulator = new StreamingToolCallAccumulator("call-1");
		accumulator.setName("web_search");
		accumulator.appendArguments("{\"query\":\"Java");
		accumulator.appendArguments(" Spring Boot\"}");
		assertEquals("{\"query\":\"Java Spring Boot\"}", accumulator.toToolCall().argumentsJson());
	}

	@Test
	void shouldRejectMalformedJsonStructure() {
		StreamingToolCallAccumulator accumulator = new StreamingToolCallAccumulator("call-1");
		accumulator.setName("web_search");
		accumulator.appendArguments("{\"query\":");
		assertThrows(ModelException.class, () -> accumulator.appendArguments("]"));
	}

	@Test
	void shouldAcceptStructuredArguments() {

		StreamingToolCallAccumulator accumulator =
				new StreamingToolCallAccumulator(
						"call-1");

		accumulator.setName(
				"web_search");

		accumulator.setStructuredArguments(
				"{\"query\":\"Java\"}");

		assertEquals(
				"{\"query\":\"Java\"}",
				accumulator
						.toToolCall()
						.argumentsJson());
	}
}