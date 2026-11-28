package com.java.ai.cli.provider.ollama;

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

class OllamaModelSupportTest {

	private static final ToolDefinition WEB_SEARCH = new ToolDefinition("web_search", "Search the web", """
			{
			  "type": "object",
			  "properties": {
			    "query": {
			      "type": "string"
			    },
			    "maxResults": {
			      "type": "integer"
			    }
			  },
			  "required": ["query"],
			  "additionalProperties": false
			}
			""");
	private HttpServer server;
	private AtomicReference<String> requestBody;

	@BeforeEach
	void startServer() throws IOException {
		requestBody = new AtomicReference<>();
		server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
		server.createContext("/api/chat", this::handleChat);
		server.start();
	}

	@AfterEach
	void stopServer() {
		server.stop(0);
	}

	@Test
	void nonStreamingChatShouldRequestCompleteJsonResponse() {
		OllamaModelSupport support = new OllamaModelSupport(baseUrl(), "test-model", null);
		ModelResponse response = support.chat(List.of(Message.user("hello")), List.of());
		assertEquals("complete response", response.content());
		assertTrue(requestBody.get().contains("\"stream\":false"));
	}

	@Test
	void contextLengthIsSentAsNumCtxOnlyWhenConfigured() {
		new OllamaModelSupport(baseUrl(), "test-model", null, 8192).chat(List.of(Message.user("hello")), List.of());
		assertTrue(requestBody.get().contains("\"options\":{\"num_ctx\":8192}"), requestBody.get());
		new OllamaModelSupport(baseUrl(), "test-model", null).chat(List.of(Message.user("hello")), List.of());
		assertTrue(!requestBody.get().contains("num_ctx"), requestBody.get());
	}

	@Test
	void streamingChatShouldEmitIncrementalTextAndReturnCompleteResponse() {
		OllamaModelSupport support = new OllamaModelSupport(baseUrl(), "test-model", "test-key");
		List<String> chunks = new ArrayList<>();
		List<ToolCall> toolCalls = new ArrayList<>();
		ModelResponse response = support.stream(List.of(Message.user("hello")), List.of(), new ModelStreamHandler() {

			@Override
			public void onText(String text) {
				chunks.add(text);
			}

			@Override
			public void onToolCall(ToolCall toolCall) {
				toolCalls.add(toolCall);
			}
		});
		assertEquals(List.of("hello ", "world"), chunks);
		assertEquals("hello world", response.content());
		assertEquals(1, response.toolCalls().size());
		assertEquals(response.toolCalls(), toolCalls);
		assertTrue(requestBody.get().contains("\"stream\":true"));
	}

	@Test
	void streamingToolArgumentsShouldBeAccumulatedAcrossArbitraryFragments() {
		OllamaModelSupport support = new OllamaModelSupport(baseUrl(), "test-model", null);
		List<ToolCall> toolCalls = new ArrayList<>();
		ModelResponse response = support.stream(List.of(Message.user("search")), List.of(), new ModelStreamHandler() {

			@Override
			public void onText(String text) {
			}

			@Override
			public void onToolCall(ToolCall toolCall) {
				toolCalls.add(toolCall);
			}
		});
		assertEquals(1, response.toolCalls().size());
		assertEquals(1, toolCalls.size());
		ToolCall call = response.toolCalls().get(0);
		assertEquals("web_search", call.name());
		assertEquals("{\"query\":\"Java Spring Boot\"}", call.argumentsJson());
		assertEquals(List.of(call), toolCalls);
	}

	@Test
	void nonStreamingChatShouldParseTextToolCalls() {
		OllamaModelSupport support = new OllamaModelSupport(baseUrl(), "test-model", null);
		ModelResponse response = support.chat(List.of(Message.user("text-tool-call-response")), List.of(WEB_SEARCH));
		assertEquals("", response.content());
		assertEquals(1, response.toolCalls().size());
		ToolCall call = response.toolCalls().get(0);
		assertEquals("web_search", call.name());
		assertEquals("{\"query\":\"Java Spring Boot\"}", call.argumentsJson());
	}

	@Test
	void streamingChatShouldParseTextToolCalls() {
		OllamaModelSupport support = new OllamaModelSupport(baseUrl(), "test-model", null);
		List<String> chunks = new ArrayList<>();
		List<ToolCall> toolCalls = new ArrayList<>();

		ModelResponse response = support.stream(List.of(Message.user("text-tool-call-response")), List.of(WEB_SEARCH), new ModelStreamHandler() {

			@Override
			public void onText(String text) {
				chunks.add(text);
			}

			@Override
			public void onToolCall(ToolCall toolCall) {
				toolCalls.add(toolCall);
			}
		});
		assertEquals("", response.content());
		assertTrue(chunks.isEmpty());
		assertEquals(1, response.toolCalls().size());
		assertEquals(response.toolCalls(), toolCalls);
		ToolCall call = response.toolCalls().get(0);
		assertEquals("web_search", call.name());
		assertEquals("{\"query\":\"Java Spring Boot\"}", call.argumentsJson());
	}

	private String baseUrl() {
		return "http://localhost:" + server.getAddress().getPort();
	}

	private void handleChat(HttpExchange exchange) throws IOException {
        requestBody.set(
                new String(exchange.getRequestBody().readAllBytes()));

        String body;

        if (requestBody.get().contains("\"stream\":true")) {
            if (requestBody.get().contains("text-tool-call-response")) {
                body = """
                        {"message":{"content":"{\\"name\\":\\"web_search\\",\\"arguments\\":{\\"query\\":\\"Java Spring Boot\\"}}"},"done":false}
                        {"done":true}
                        """;
            } else if (requestBody.get().contains("\"search\"")) {
                body = """
                        {"message":{"tool_calls":[{"id":"call-2","function":{"name":"web_search","arguments":"{\\"query\\":\\"Java "}}]},"done":false}
                        {"message":{"tool_calls":[{"id":"call-2","function":{"arguments":"Spring Boot\\"}"}}]},"done":false}
                        {"done":true}
                        """;
            } else {
                body = """
                        {"message":{"content":"hello "},"done":false}
                        {"message":{"content":"world","tool_calls":[{"id":"call-1","function":{"name":"web_search","arguments":"{}"}}]},"done":false}
                        {"done":true}
                        """;
            }
        } else if (requestBody.get().contains("text-tool-call-response")) {
            body = """
                    {"message":{"content":"{\\"name\\":\\"web_search\\",\\"arguments\\":{\\"query\\":\\"Java Spring Boot\\"}}"},"done":true}
                    """;
        } else {
            body = """
                    {"message":{"content":"complete response"},"done":true}
                    """;
        }

        exchange.getResponseHeaders().set(
                "Content-Type", "application/x-ndjson");

        byte[] bytes = body.getBytes();
        exchange.sendResponseHeaders(200, bytes.length);

        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}