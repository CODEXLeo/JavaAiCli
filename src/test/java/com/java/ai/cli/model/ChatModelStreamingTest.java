package com.java.ai.cli.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class ChatModelStreamingTest {

	@Test
	void defaultStreamingImplementationShouldPreserveCompleteResponseApi() {
		ChatModel model = new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return new ModelResponse("hello");
			}

			@Override
			public ModelInfo info() {

				return new ModelInfo("test", "test", "test://model");
			}
		};
		List<String> text = new ArrayList<>();
		ModelResponse response = model.stream(List.of(Message.user("hi")), new ModelStreamHandler() {

			@Override
			public void onText(String value) {
				text.add(value);
			}
		});
		assertEquals("hello", response.content());
		assertEquals(List.of("hello"), text);

		assertTrue(!response.hasToolCalls());
	}
}