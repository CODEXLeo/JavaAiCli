package com.java.ai.cli.provider.openai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.model.ToolDefinition;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

class OpenAIModelSupportTest {

	private HttpServer server;
	private AtomicReference<String> requestBody;

	@BeforeEach
	void startServer() throws IOException {
		requestBody = new AtomicReference<>();
		server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
		server.createContext("/responses", this::handleResponses);
		server.start();
	}

	@AfterEach
	void stopServer() {
		server.stop(0);
	}

	@Test
	void nonStreamingResponseShouldBeParsed() {
		OpenAIModelSupport support = new OpenAIModelSupport(baseUrl(), "test-model", "test-key");
		ModelResponse response = support.chat(List.of(Message.user("hello")), List.of());
		assertEquals("hello from OpenAI", response.content());
		assertTrue(requestBody.get().contains("\"stream\":false"));
		assertTrue(requestBody.get().contains("\"model\":\"test-model\""));
	}

	@Test
	void streamingTextShouldBeEmittedIncrementally() {
		OpenAIModelSupport support = new OpenAIModelSupport(baseUrl(), "test-model", "test-key");
		List<String> textChunks = new ArrayList<>();
		ModelResponse response = support.stream(List.of(Message.user("hello")), List.of(), new ModelStreamHandler() {

			@Override
			public void onText(String text) {
				textChunks.add(text);
			}
		});
		assertEquals(List.of("hello ", "from OpenAI"), textChunks);
		assertEquals("hello from OpenAI", response.content());
		assertTrue(requestBody.get().contains("\"stream\":true"));
	}

	@Test
	void streamingToolArgumentsShouldBeAccumulated() {
		OpenAIModelSupport support = new OpenAIModelSupport(baseUrl(), "test-model", "test-key");
		List<ToolCall> calls = new ArrayList<>();
		ModelResponse response = support.stream(List.of(Message.user("search")), List.of(new ToolDefinition("web_search", "Search the web")), new ModelStreamHandler() {

			@Override
			public void onText(String text) {
			}

			@Override
			public void onToolCall(ToolCall toolCall) {

				calls.add(toolCall);
			}
		});
		assertEquals(1, response.toolCalls().size());
		assertEquals(1, calls.size());
		ToolCall call = response.toolCalls().get(0);
		assertEquals("call-openai-1", call.id());
		assertEquals("web_search", call.name());
		assertEquals("{\"query\":\"Java Spring Boot\"}", call.argumentsJson());
	}

	private String baseUrl() {
		return "http://localhost:" + server.getAddress().getPort();
	}

	private void handleResponses(HttpExchange exchange) throws IOException {
		String body = new String(exchange.getRequestBody().readAllBytes());
		requestBody.set(body);
		boolean streaming = body.contains("\"stream\":true");
		String response;
		if (!streaming) {
			response = """
					{
					  "id": "resp-test-1",
					  "output": [
					    {
					      "type": "message",
					      "role": "assistant",
					      "content": [
					        {
					          "type": "output_text",
					          "text": "hello from OpenAI"
					        }
					      ]
					    }
					  ]
					}
					""";
			send(exchange, "application/json", response);
			return;
		}
		if (body.contains("web_search")) {
			response = """
					event: response.output_item.added
					data: {"type":"response.output_item.added","item":{"type":"function_call","id":"fc_1","call_id":"call-openai-1","name":"web_search"}}

					event: response.function_call_arguments.delta
					data: {"type":"response.function_call_arguments.delta","item_id":"fc_1","delta":"{\\"query\\":\\"Java "}

					event: response.function_call_arguments.delta
					data: {"type":"response.function_call_arguments.delta","item_id":"fc_1","delta":"Spring Boot\\"}"}

					event: response.function_call_arguments.done
					data: {"type":"response.function_call_arguments.done","item_id":"fc_1","call_id":"call-openai-1","name":"web_search","arguments":"{\\"query\\":\\"Java Spring Boot\\"}"}

					event: response.completed
					data: {"type":"response.completed"}

					""";
		} else {
			response = """
					event: response.output_text.delta
					data: {"type":"response.output_text.delta","delta":"hello "}

					event: response.output_text.delta
					data: {"type":"response.output_text.delta","delta":"from OpenAI"}

					event: response.completed
					data: {"type":"response.completed"}

					""";
		}
		send(exchange, "text/event-stream", response);
	}

	private void send(HttpExchange exchange, String contentType, String body) throws IOException {
		exchange.getResponseHeaders().set("Content-Type", contentType);
		byte[] bytes = body.getBytes();
		exchange.sendResponseHeaders(200, bytes.length);
		try (
				OutputStream output = exchange.getResponseBody()) {
			output.write(bytes);
		}
	}
}