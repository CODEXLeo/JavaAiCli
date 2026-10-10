package com.java.ai.cli.provider.ollama;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.java.ai.cli.exception.ModelException;
import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.MessageRole;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.model.StreamingToolCallAccumulator;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.tool.ToolDefinition;

final class OllamaModelSupport {

	private final HttpClient httpClient;

	private final String baseUrl;
	private final String model;
	private final String bearerToken;

	private int generatedToolCallId;

	OllamaModelSupport(
			String baseUrl,
			String model,
			String bearerToken) {

		this.baseUrl =
				removeTrailingSlash(
						Objects.requireNonNull(
								baseUrl,
								"baseUrl must not be null"));

		this.model =
				Objects.requireNonNull(
						model,
						"model must not be null");

		this.bearerToken =
				bearerToken;

		this.httpClient =
				HttpClient.newBuilder()
						.connectTimeout(
								Duration.ofSeconds(10))
						.build();
	}

	ModelResponse chat(
			List<Message> messages,
			List<ToolDefinition> tools) {

		return send(
				messages,
				tools,
				false,
				ModelStreamHandler.noop());
	}

	ModelResponse stream(
			List<Message> messages,
			List<ToolDefinition> tools,
			ModelStreamHandler handler) {

		return send(
				messages,
				tools,
				true,
				handler);
	}

	private ModelResponse send(
			List<Message> messages,
			List<ToolDefinition> tools,
			boolean streaming,
			ModelStreamHandler handler) {

		Objects.requireNonNull(
				messages,
				"messages must not be null");

		Objects.requireNonNull(
				tools,
				"tools must not be null");

		Objects.requireNonNull(
				handler,
				"handler must not be null");

		HttpRequest.Builder requestBuilder =
				HttpRequest.newBuilder()
						.uri(
								URI.create(
										baseUrl
												+ "/api/chat"))
						.timeout(
								Duration.ofMinutes(5))
						.header(
								"Content-Type",
								"application/json")
						.header(
								"Accept",
								"application/json");

		if (bearerToken != null
				&& !bearerToken.isBlank()) {

			requestBuilder.header(
					"Authorization",
					"Bearer " + bearerToken);
		}

		HttpRequest request =
				requestBuilder
						.POST(
								HttpRequest.BodyPublishers
										.ofString(
												buildRequestBody(
														messages,
														tools,
														streaming)))
						.build();

		try {

			if (streaming) {

				return sendStreaming(
						request,
						handler);
			}

			HttpResponse<String> response =
					httpClient.send(
							request,
							HttpResponse.BodyHandlers
									.ofString(
											StandardCharsets.UTF_8));

			if (response.statusCode() < 200
					|| response.statusCode() >= 300) {

				throw new ModelException(
						"Ollama returned HTTP "
								+ response.statusCode()
								+ ": "
								+ response.body());
			}

			ModelResponse result =
					parseResponse(
							response.body());

			handler.onComplete(
					result);

			return result;

		} catch (IOException exception) {

			ModelException modelException =
					new ModelException(
							"Failed to communicate with Ollama.",
							exception);

			handler.onError(
					modelException);

			throw modelException;

		} catch (InterruptedException exception) {

			Thread.currentThread()
					.interrupt();

			ModelException modelException =
					new ModelException(
							"Ollama request was interrupted.",
							exception);

			handler.onError(
					modelException);

			throw modelException;

		} catch (RuntimeException exception) {

			handler.onError(
					exception);

			throw exception;
		}
	}

	private ModelResponse sendStreaming(
			HttpRequest request,
			ModelStreamHandler handler)
			throws IOException, InterruptedException {

		HttpResponse<InputStream> response =
				httpClient.send(
						request,
						HttpResponse.BodyHandlers
								.ofInputStream());

		if (response.statusCode() < 200
				|| response.statusCode() >= 300) {

			String body =
					readAll(
							response.body());

			throw new ModelException(
					"Ollama returned HTTP "
							+ response.statusCode()
							+ ": "
							+ body);
		}

		StringBuilder content =
				new StringBuilder();

		List<ToolCall> toolCalls =
				new ArrayList<>();

		Map<Integer, StreamingToolCallAccumulator>
				pendingToolCalls =
						new LinkedHashMap<>();

		try (
				InputStream inputStream =
						response.body();

				BufferedReader reader =
						new BufferedReader(
								new InputStreamReader(
										inputStream,
										StandardCharsets.UTF_8))) {

			String line;

			while ((line = reader.readLine())
					!= null) {

				if (line.isBlank()) {
					continue;
				}

				Map<String, Object> chunk;

				try {

					chunk =
							JsonParser.parseObject(
									line);

				} catch (RuntimeException exception) {

					throw new ModelException(
							"Failed to parse Ollama "
									+ "streaming response.",
							exception);
				}

				Object error =
						chunk.get("error");

				if (error instanceof String errorMessage
						&& !errorMessage.isBlank()) {

					throw new ModelException(
							"Ollama streaming error: "
									+ errorMessage);
				}

				Object messageValue =
						chunk.get("message");

				if (messageValue instanceof Map<?, ?> rawMessage) {

					@SuppressWarnings("unchecked")
					Map<String, Object> message =
							(Map<String, Object>) rawMessage;

					String delta =
							getString(
									message,
									"content",
									"");

					if (!delta.isEmpty()) {

						content.append(delta);

						handler.onText(
								delta);
					}

					accumulateStreamingToolCalls(
							message.get("tool_calls"),
							pendingToolCalls);
				}

				Object doneValue =
						chunk.get("done");

				if (Boolean.TRUE.equals(
						doneValue)) {

					break;
				}
			}
		}

		for (
				StreamingToolCallAccumulator pending :
				pendingToolCalls.values()) {

			ToolCall toolCall =
					pending.toToolCall();

			toolCalls.add(
					toolCall);

			handler.onToolCall(
					toolCall);
		}

		ModelResponse result =
				new ModelResponse(
						content.toString(),
						toolCalls);

		handler.onComplete(
				result);

		return result;
	}

	private void accumulateStreamingToolCalls(
			Object value,
			Map<Integer, StreamingToolCallAccumulator>
					pendingToolCalls) {

		if (value == null) {
			return;
		}

		if (!(value instanceof List<?> list)) {

			throw new ModelException(
					"Ollama returned an invalid "
							+ "streaming tool_calls value.");
		}

		for (
				int index = 0;
				index < list.size();
				index++) {

			Object item =
					list.get(index);

			if (!(item instanceof Map<?, ?> rawItem)) {

				throw new ModelException(
						"Ollama returned an invalid "
								+ "streaming tool call.");
			}

			@SuppressWarnings("unchecked")
			Map<String, Object> toolCall =
					(Map<String, Object>) rawItem;

			StreamingToolCallAccumulator pending =
					pendingToolCalls.computeIfAbsent(
							index,
							ignored ->
									new StreamingToolCallAccumulator(
											generateToolCallId()));

			String id =
					getString(
							toolCall,
							"id",
							"");

			if (!id.isBlank()) {

				pending.setId(
						id);
			}

			Object functionValue =
					toolCall.get(
							"function");

			if (!(functionValue instanceof Map<?, ?>
					rawFunction)) {

				throw new ModelException(
						"Ollama streaming tool call "
								+ "is missing function data.");
			}

			@SuppressWarnings("unchecked")
			Map<String, Object> function =
					(Map<String, Object>) rawFunction;

			String name =
					getString(
							function,
							"name",
							"");

			if (!name.isBlank()) {

				pending.setName(
						name);
			}

			Object arguments =
					function.get(
							"arguments");

			if (arguments instanceof Map<?, ?>
					|| arguments instanceof List<?>) {

				pending.setStructuredArguments(
						JsonWriter.write(
								arguments));

			} else if (
					arguments instanceof String string
							&& !string.isEmpty()) {

				/*
				 * Important:
				 * do not trim this fragment.
				 *
				 * The fragment may contain whitespace
				 * that belongs inside a JSON string.
				 */
				pending.appendArguments(
						string);

			} else if (arguments != null) {

				throw new ModelException(
						"Ollama streaming tool call "
								+ "contains unsupported "
								+ "arguments data.");
			}
		}
	}

	private String buildRequestBody(
			List<Message> messages,
			List<ToolDefinition> tools,
			boolean streaming) {

		StringBuilder json =
				new StringBuilder();

		json.append('{');

		json.append("\"model\":");

		appendJsonString(
				json,
				model);

		json.append(
				",\"messages\":[");

		appendMessages(
				json,
				messages);

		json.append(']');

		if (!tools.isEmpty()) {

			json.append(
					",\"tools\":[");

			appendTools(
					json,
					tools);

			json.append(']');
		}

		json.append(
				",\"stream\":");

		json.append(
				streaming);

		json.append('}');

		return json.toString();
	}

	private void appendMessages(
			StringBuilder json,
			List<Message> messages) {

		for (
				int index = 0;
				index < messages.size();
				index++) {

			if (index > 0) {
				json.append(',');
			}

			Message message =
					messages.get(index);

			json.append('{');

			json.append(
					"\"role\":");

			appendJsonString(
					json,
					roleValue(
							message.role()));

			json.append(
					",\"content\":");

			appendJsonString(
					json,
					message.content());

			if (message.role()
						== MessageRole.ASSISTANT
					&& !message.toolCalls()
							.isEmpty()) {

				json.append(
						",\"tool_calls\":[");

				appendToolCalls(
						json,
						message.toolCalls());

				json.append(']');
			}

			json.append('}');
		}
	}

	private void appendToolCalls(
			StringBuilder json,
			List<ToolCall> toolCalls) {

		for (
				int index = 0;
				index < toolCalls.size();
				index++) {

			if (index > 0) {
				json.append(',');
			}

			ToolCall toolCall =
					toolCalls.get(
							index);

			json.append('{');

			json.append(
					"\"type\":\"function\"");

			json.append(
					",\"function\":{");

			json.append(
					"\"name\":");

			appendJsonString(
					json,
					toolCall.name());

			json.append(
					",\"arguments\":");

			appendJsonObject(
					json,
					toolCall.argumentsJson());

			json.append('}');

			json.append('}');
		}
	}

	private void appendTools(
			StringBuilder json,
			List<ToolDefinition> tools) {

		for (
				int index = 0;
				index < tools.size();
				index++) {

			if (index > 0) {
				json.append(',');
			}

			ToolDefinition tool =
					tools.get(
							index);

			json.append('{');

			json.append(
					"\"type\":\"function\"");

			json.append(
					",\"function\":{");

			json.append(
					"\"name\":");

			appendJsonString(
					json,
					tool.name());

			json.append(
					",\"description\":");

			appendJsonString(
					json,
					tool.description());

			json.append(
					",\"parameters\":");

			appendJsonObject(
					json,
					tool.parametersJson());

			json.append('}');

			json.append('}');
		}
	}

	private String roleValue(
			MessageRole role) {

		return switch (role) {

		case SYSTEM -> "system";
		case USER -> "user";
		case ASSISTANT -> "assistant";
		case TOOL -> "tool";
		};
	}

	private void appendJsonObject(
			StringBuilder target,
			String jsonObject) {

		JsonParser.parseObject(
				jsonObject);

		target.append(
				jsonObject.trim());
	}

	private void appendJsonString(
			StringBuilder target,
			String value) {

		target.append('"');

		for (
				int index = 0;
				index < value.length();
				index++) {

			char current =
					value.charAt(index);

			switch (current) {

			case '"' ->
					target.append(
							"\\\"");

			case '\\' ->
					target.append(
							"\\\\");

			case '\b' ->
					target.append(
							"\\b");

			case '\f' ->
					target.append(
							"\\f");

			case '\n' ->
					target.append(
							"\\n");

			case '\r' ->
					target.append(
							"\\r");

			case '\t' ->
					target.append(
							"\\t");

			default -> {

				if (current < 0x20) {

					target.append(
							String.format(
									"\\u%04x",
									(int) current));

				} else {

					target.append(
							current);
				}
			}
			}
		}

		target.append('"');
	}

	@SuppressWarnings("unchecked")
	private ModelResponse parseResponse(
			String responseBody) {

		Map<String, Object> root;

		try {

			root =
					JsonParser.parseObject(
							responseBody);

		} catch (RuntimeException exception) {

			throw new ModelException(
					"Failed to parse Ollama response.",
					exception);
		}

		Object messageValue =
				root.get("message");

		if (!(messageValue instanceof Map<?, ?>)) {

			throw new ModelException(
					"Ollama response does not "
							+ "contain a valid message.");
		}

		Map<String, Object> message =
				(Map<String, Object>) messageValue;

		String content =
				getString(
						message,
						"content",
						"");

		List<ToolCall> toolCalls =
				parseToolCalls(
						message.get(
								"tool_calls"));

		return new ModelResponse(
				content,
				toolCalls);
	}

	@SuppressWarnings("unchecked")
	private List<ToolCall> parseToolCalls(
			Object value) {

		if (value == null) {
			return List.of();
		}

		if (!(value instanceof List<?> list)) {

			throw new ModelException(
					"Ollama returned an invalid "
							+ "tool_calls value.");
		}

		List<ToolCall> toolCalls =
				new ArrayList<>();

		for (Object item : list) {

			if (!(item instanceof Map<?, ?> rawItem)) {

				throw new ModelException(
						"Ollama returned an invalid "
								+ "tool call.");
			}

			Map<String, Object> toolCall =
					(Map<String, Object>) rawItem;

			String id =
					getString(
							toolCall,
							"id",
							generateToolCallId());

			Object functionValue =
					toolCall.get(
							"function");

			if (!(functionValue instanceof Map<?, ?>
					rawFunction)) {

				throw new ModelException(
						"Ollama tool call is missing "
								+ "function data.");
			}

			Map<String, Object> function =
					(Map<String, Object>) rawFunction;

			String name =
					getRequiredString(
							function,
							"name");

			Object arguments =
					function.get(
							"arguments");

			String argumentsJson =
					convertArgumentsToJson(
							arguments);

			toolCalls.add(
					new ToolCall(
							id,
							name,
							argumentsJson));
		}

		return List.copyOf(
				toolCalls);
	}

	private String convertArgumentsToJson(
			Object arguments) {

		if (arguments == null) {
			return "{}";
		}

		if (arguments instanceof Map<?, ?>
				|| arguments instanceof List<?>) {

			return JsonWriter.write(
					arguments);
		}

		if (arguments instanceof String string) {

			JsonParser.parseObject(
					string);

			return string;
		}

		throw new ModelException(
				"Unsupported Ollama tool arguments type: "
						+ arguments
								.getClass()
								.getSimpleName());
	}

	private String getRequiredString(
			Map<String, Object> object,
			String key) {

		Object value =
				object.get(key);

		if (!(value instanceof String string)
				|| string.isBlank()) {

			throw new ModelException(
					"Ollama response is missing: "
							+ key);
		}

		return string;
	}

	private String getString(
			Map<String, Object> object,
			String key,
			String defaultValue) {

		Object value =
				object.get(key);

		if (value instanceof String string) {
			return string;
		}

		return defaultValue;
	}

	private String generateToolCallId() {

		generatedToolCallId++;

		return "ollama-call-"
				+ generatedToolCallId;
	}

	private String removeTrailingSlash(
			String value) {

		String result =
				value.trim();

		while (result.endsWith("/")) {

			result =
					result.substring(
							0,
							result.length() - 1);
		}

		return result;
	}

	private String readAll(
			InputStream inputStream)
			throws IOException {

		return new String(
				inputStream.readAllBytes(),
				StandardCharsets.UTF_8);
	}

	private static final class JsonWriter {

		private JsonWriter() {
		}

		private static String write(
				Object value) {

			StringBuilder json =
					new StringBuilder();

			append(
					json,
					value);

			return json.toString();
		}

		private static void append(
				StringBuilder json,
				Object value) {

			if (value == null) {

				json.append(
						"null");

				return;
			}

			if (value instanceof String string) {

				appendString(
						json,
						string);

				return;
			}

			if (value instanceof Boolean
					|| value instanceof Number) {

				json.append(
						value);

				return;
			}

			if (value instanceof Map<?, ?> map) {

				json.append('{');

				boolean first = true;

				for (
						Map.Entry<?, ?> entry :
						map.entrySet()) {

					if (!first) {
						json.append(',');
					}

					first = false;

					appendString(
							json,
							String.valueOf(
									entry.getKey()));

					json.append(':');

					append(
							json,
							entry.getValue());
				}

				json.append('}');

				return;
			}

			if (value instanceof List<?> list) {

				json.append('[');

				for (
						int index = 0;
						index < list.size();
						index++) {

					if (index > 0) {
						json.append(',');
					}

					append(
							json,
							list.get(index));
				}

				json.append(']');

				return;
			}

			throw new ModelException(
					"Cannot serialize JSON value: "
							+ value
									.getClass()
									.getName());
		}

		private static void appendString(
				StringBuilder json,
				String value) {

			json.append('"');

			for (
					int index = 0;
					index < value.length();
					index++) {

				char current =
						value.charAt(index);

				switch (current) {

				case '"' ->
						json.append(
								"\\\"");

				case '\\' ->
						json.append(
								"\\\\");

				case '\b' ->
						json.append(
								"\\b");

				case '\f' ->
						json.append(
								"\\f");

				case '\n' ->
						json.append(
								"\\n");

				case '\r' ->
						json.append(
								"\\r");

				case '\t' ->
						json.append(
								"\\t");

				default ->
						json.append(
								current);
				}
			}

			json.append('"');
		}
	}
}