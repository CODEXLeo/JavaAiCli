package com.java.ai.cli.provider.openai;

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
import com.java.ai.cli.model.ToolDefinition;

final class OpenAIModelSupport {

	private final HttpClient httpClient;

	private final String baseUrl;
	private final String model;
	private final String apiKey;

	OpenAIModelSupport(
			String baseUrl,
			String model,
			String apiKey) {

		this.baseUrl =
				removeTrailingSlash(
						Objects.requireNonNull(
								baseUrl,
								"baseUrl must not be null"));

		this.model =
				Objects.requireNonNull(
						model,
						"model must not be null");

		this.apiKey =
				Objects.requireNonNull(
						apiKey,
						"apiKey must not be null");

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

		HttpRequest request =
				HttpRequest.newBuilder()
						.uri(
								URI.create(
										baseUrl
												+ "/responses"))
						.timeout(
								Duration.ofMinutes(5))
						.header(
								"Authorization",
								"Bearer " + apiKey)
						.header(
								"Content-Type",
								"application/json")
						.header(
								"Accept",
								streaming
										? "text/event-stream"
										: "application/json")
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

			checkResponse(
					response.statusCode(),
					response.body());

			ModelResponse result =
					parseResponse(
							response.body());

			handler.onComplete(
					result);

			return result;

		} catch (IOException exception) {

			ModelException modelException =
					new ModelException(
							"Failed to communicate with OpenAI.",
							exception);

			handler.onError(
					modelException);

			throw modelException;

		} catch (InterruptedException exception) {

			Thread.currentThread()
					.interrupt();

			ModelException modelException =
					new ModelException(
							"OpenAI request was interrupted.",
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

			checkResponse(
					response.statusCode(),
					body);
		}

		StringBuilder content =
				new StringBuilder();

		Map<String, StreamingToolCallAccumulator>
				toolCalls =
						new LinkedHashMap<>();

		StringBuilder dataBuffer =
				new StringBuilder();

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

				if (line.startsWith("data:")) {

					String data =
							line.substring(5)
									.trim();

					if ("[DONE]".equals(
							data)) {

						break;
					}

					if (!data.isEmpty()) {

						dataBuffer
								.setLength(0);

						dataBuffer.append(
								data);

						processStreamingEvent(
								dataBuffer.toString(),
								content,
								toolCalls,
								handler);
					}
				}
			}
		}

		List<ToolCall> completedToolCalls =
				new ArrayList<>();

		for (
				StreamingToolCallAccumulator accumulator :
				toolCalls.values()) {

			ToolCall toolCall =
					accumulator.toToolCall();

			completedToolCalls.add(
					toolCall);

			handler.onToolCall(
					toolCall);
		}

		ModelResponse result =
				new ModelResponse(
						content.toString(),
						completedToolCalls);

		handler.onComplete(
				result);

		return result;
	}

	@SuppressWarnings("unchecked")
	private void processStreamingEvent(
			String json,
			StringBuilder content,
			Map<String, StreamingToolCallAccumulator>
					toolCalls,
			ModelStreamHandler handler) {

		Map<String, Object> event;

		try {

			event =
					JsonParser.parseObject(
							json);

		} catch (RuntimeException exception) {

			throw new ModelException(
					"Failed to parse OpenAI streaming event.",
					exception);
		}

		String type =
				getString(
						event,
						"type",
						"");

		switch (type) {

		case "response.output_text.delta" -> {

			String delta =
					getString(
							event,
							"delta",
							"");

			if (!delta.isEmpty()) {

				content.append(
						delta);

				handler.onText(
						delta);
			}
		}

		case "response.output_item.added" -> {

			Object itemValue =
					event.get(
							"item");

			if (!(itemValue instanceof Map<?, ?>
					rawItem)) {

				return;
			}

			Map<String, Object> item =
					(Map<String, Object>) rawItem;

			String itemType =
					getString(
							item,
							"type",
							"");

			if (!"function_call".equals(
					itemType)) {

				return;
			}

			String itemId =
					getString(
							item,
							"id",
							"");

			String callId =
					getString(
							item,
							"call_id",
							itemId);

			String name =
					getString(
							item,
							"name",
							"");

			StreamingToolCallAccumulator accumulator =
					new StreamingToolCallAccumulator(
							callId);

			accumulator.setId(
					callId);

			if (!name.isBlank()) {

				accumulator.setName(
						name);
			}

			toolCalls.put(
					itemId,
					accumulator);
		}

		case "response.function_call_arguments.delta" -> {

			String itemId =
					getString(
							event,
							"item_id",
							"");

			StreamingToolCallAccumulator accumulator =
					toolCalls.computeIfAbsent(
							itemId,
							ignored ->
									new StreamingToolCallAccumulator(
											itemId));

			String delta =
					getString(
							event,
							"delta",
							"");

			accumulator.appendArguments(
					delta);
		}

		case "response.function_call_arguments.done" -> {

			String itemId =
					getString(
							event,
							"item_id",
							"");

			StreamingToolCallAccumulator accumulator =
					toolCalls.computeIfAbsent(
							itemId,
							ignored ->
									new StreamingToolCallAccumulator(
											itemId));

			String callId =
					getString(
							event,
							"call_id",
							itemId);

			String name =
					getString(
							event,
							"name",
							"");

			String arguments =
					getString(
							event,
							"arguments",
							"");

			accumulator.setId(
					callId);

			if (!name.isBlank()) {

				accumulator.setName(
						name);
			}

			/*
			 * OpenAI can provide the complete argument
			 * string in the done event. Treat that value
			 * as authoritative instead of appending it
			 * to previously received deltas.
			 */
			if (!arguments.isBlank()) {

				accumulator.replaceArguments(
						arguments);
			}
		}

		case "response.failed" -> {

			throw new ModelException(
					extractResponseError(
							event));
		}

		case "error" -> {

			throw new ModelException(
					getString(
							event,
							"message",
							"OpenAI streaming request failed."));
		}

		default -> {
			/*
			 * Other Responses lifecycle events are not
			 * required by this provider abstraction.
			 */
		}
		}
	}

	@SuppressWarnings("unchecked")
	private ModelResponse parseResponse(String responseBody) {
		Map<String, Object> root;

		try {

			root = JsonParser.parseObject(responseBody);
		} catch (RuntimeException exception) {

			throw new ModelException(
					"Failed to parse OpenAI response.",
					exception);
		}

		StringBuilder content =
				new StringBuilder();

		List<ToolCall> toolCalls =
				new ArrayList<>();

		Object outputValue =
				root.get(
						"output");

		if (!(outputValue instanceof List<?> output)) {

			return new ModelResponse(
					"",
					List.of());
		}

		for (Object itemValue :
				output) {

			if (!(itemValue instanceof Map<?, ?>
					rawItem)) {

				continue;
			}

			Map<String, Object> item =
					(Map<String, Object>) rawItem;

			String type =
					getString(
							item,
							"type",
							"");

			if ("function_call".equals(
					type)) {

				String id =
						getString(
								item,
								"call_id",
								getString(
										item,
										"id",
										"openai-call"));

				String name =
						getString(
								item,
								"name",
								"");

				String arguments =
						getString(
								item,
								"arguments",
								"{}");

				JsonParser.parseObject(
						arguments);

				toolCalls.add(
						new ToolCall(
								id,
								name,
								arguments));

				continue;
			}

			if (!"message".equals(
					type)) {

				continue;
			}

			Object contentValue =
					item.get(
							"content");

			if (!(contentValue instanceof List<?> parts)) {

				continue;
			}

			for (Object partValue :
					parts) {

				if (!(partValue instanceof Map<?, ?>
						rawPart)) {

					continue;
				}

				Map<String, Object> part =
						(Map<String, Object>) rawPart;

				if ("output_text".equals(
						getString(
								part,
								"type",
								""))) {

					content.append(
							getString(
									part,
									"text",
									""));
				}
			}
		}

		return new ModelResponse(
				content.toString(),
				toolCalls);
	}

	private String buildRequestBody(
			List<Message> messages,
			List<ToolDefinition> tools,
			boolean streaming) {

		StringBuilder json =
				new StringBuilder();

		json.append('{');

		json.append(
				"\"model\":");

		appendString(
				json,
				model);

		json.append(
				",\"input\":[");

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

		boolean first = true;

		for (Message message :
				messages) {

					/*
					 * Responses API tool output.
					 */
			if (message.role()
					== MessageRole.TOOL) {

				if (!first) {
					json.append(',');
				}

				first = false;

				json.append('{');

				json.append(
						"\"type\":\"function_call_output\"");

				json.append(
						",\"call_id\":");

				appendString(
						json,
						message.toolCallId());

				json.append(
						",\"output\":");

				appendString(
						json,
						message.content());

				json.append('}');

				continue;
			}

			/*
			 * An assistant message containing tool calls must be represented as individual
			 * function_call items.
			 *
			 * Do NOT invent an OpenAI item id here. ToolCall.id() is the provider-neutral
			 * call identifier that we preserve as call_id.
			 */
			if (message.role()
					== MessageRole.ASSISTANT
					&& !message.toolCalls()
							.isEmpty()) {

				if (!message.content().isBlank()) {

					if (!first) {
						json.append(',');
					}

					first = false;

					appendInputMessage(
							json,
							message.role(),
							message.content());
				}

				for (ToolCall toolCall :
						message.toolCalls()) {

					if (!first) {
						json.append(',');
					}

					first = false;

					json.append('{');

					json.append(
							"\"type\":\"function_call\"");

					json.append(
							",\"call_id\":");

					appendString(
							json,
							toolCall.id());

					json.append(
							",\"name\":");

					appendString(
							json,
							toolCall.name());

					json.append(
							",\"arguments\":");

					appendString(
							json,
							toolCall.argumentsJson());

					json.append('}');
				}

				continue;
			}

			if (!first) {
				json.append(',');
			}

			first = false;

			appendInputMessage(
					json,
					message.role(),
					message.content());
		}
	}

	private void appendInputMessage(
			StringBuilder json,
			MessageRole role,
			String content) {

		json.append('{');

		json.append(
				"\"type\":\"message\"");

		json.append(
				",\"role\":");

		appendString(
				json,
				roleValue(role));

		json.append(
				",\"content\":");

		appendString(
				json,
				content);

		json.append('}');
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
					tools.get(index);

			json.append('{');

			json.append(
					"\"type\":\"function\"");

			json.append(
					",\"name\":");

			appendString(
					json,
					tool.name());

			json.append(
					",\"description\":");

			appendString(
					json,
					tool.description());

			json.append(
					",\"parameters\":");

			appendObject(
					json,
					tool.parametersJson());

			json.append('}');
		}
	}

	private String roleValue(
			MessageRole role) {

		return switch (role) {

		case SYSTEM -> "system";
		case USER -> "user";
		case ASSISTANT -> "assistant";
		case TOOL -> "user";
		};
	}

	private void appendObject(
			StringBuilder json,
			String value) {

		JsonParser.parseObject(
				value);

		json.append(
				value.trim());
	}

	private void appendString(
			StringBuilder json,
			String value) {

		Objects.requireNonNull(
				value,
				"value must not be null");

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

			default -> {

				if (current < 0x20) {

					json.append(
							String.format(
									"\\u%04x",
									(int) current));

				} else {

					json.append(
							current);
				}
			}
			}
		}

		json.append('"');
	}

	private String getString(Map<String, Object> object, String key, String defaultValue) {
		Object value = object.get(key);
		return value instanceof String ? (String) value : defaultValue;
	}

	private String extractResponseError(Map<String, Object> event) {
		Object responseValue = event.get("response");
		if (responseValue instanceof Map<?, ?> response) {
			Object errorValue = response.get("error");
			if (errorValue instanceof Map<?, ?> error) {
				Object message = error.get("message");
				if (message instanceof String text && !text.isBlank()) {
					return text;
				}
			}
			Object status = response.get("status");
			if (status instanceof String statusText && !statusText.isBlank()) {
				return "OpenAI response failed: " + statusText;
			}
		}
		return "OpenAI response failed.";
	}

	private void checkResponse(
			int statusCode,
			String body) {

		if (statusCode >= 200 && statusCode < 300) {
			return;
		}

		String message = extractHttpErrorMessage(body);
		throw new ModelException("OpenAI returned HTTP " + statusCode + ": " + message);
	}

	@SuppressWarnings("unchecked")
	private String extractHttpErrorMessage(String body) {

		try {

			Map<String, Object> root =
					JsonParser.parseObject(
							body);

			Object errorValue =
					root.get(
							"error");

			if (errorValue instanceof Map<?, ?> rawError) {

				Map<String, Object> error =
						(Map<String, Object>) rawError;

				String message =
						getString(
								error,
								"message",
								"");

				if (!message.isBlank()) {
					return message;
				}
			}

		} catch (RuntimeException ignored) {
			/*
			 * Fall through to raw body.
			 */
		}

		return body == null || body.isBlank() ? "Unknown OpenAI error." : body;
	}

	private String readAll(InputStream inputStream) throws IOException {

		try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {

			StringBuilder result = new StringBuilder();

			String line;

			while ((line = reader.readLine()) != null) {

				result.append(line).append('\n');
			}

			return result.toString();
		}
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
}