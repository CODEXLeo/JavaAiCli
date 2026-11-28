package com.java.ai.cli.eval;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.json.JsonWriter;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.model.ToolDefinition;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.model.ToolResult;

/**
 * Everything one question's run received from outside the application: each
 * model response, in order, and each tool result, by tool and arguments.
 *
 * <p>
 * Recording wraps the real model and tools and stores what they return.
 * Replaying serves the stored responses instead, with no network and no model,
 * so the run is repeatable: the same code gives the same answer, and a change to
 * the application's own logic (ranking, evidence checks, answer building) shows
 * up as a changed grade. This is the record/replay ("cassette") pattern used by
 * HTTP test libraries, applied at the model and tool boundary.
 *
 * <p>
 * A replay {@link #diverged() diverges} when the application asks for something
 * the recording does not hold: a model call beyond the recorded ones, or a tool
 * call with new arguments. The answer is still graded; the divergence is
 * reported, because the recording no longer describes the run.
 */
public final class Cassette {

	private final ModelInfo modelInfo;
	private final List<ModelResponse> modelResponses;
	private final Map<String, List<ToolResult>> toolResults;
	private final List<Map<String, Object>> toolDefinitions;
	private final List<String> divergences = new ArrayList<>();
	private List<String> recordedExpected = List.of();
	private Grade recordedGrade;
	private String recordedAsOf;

	private Cassette(ModelInfo modelInfo, List<ModelResponse> modelResponses, Map<String, List<ToolResult>> toolResults, List<Map<String, Object>> toolDefinitions) {
		this.modelInfo = modelInfo;
		this.modelResponses = modelResponses;
		this.toolResults = toolResults;
		this.toolDefinitions = toolDefinitions;
	}

	/** An empty cassette for recording a run of the given model. */
	public static Cassette recording(ModelInfo modelInfo) {
		return new Cassette(modelInfo, new ArrayList<>(), new LinkedHashMap<>(), new ArrayList<>());
	}

	public ModelInfo modelInfo() {
		return modelInfo;
	}

	/**
	 * The expected answers as they were when this cassette was recorded. A replay
	 * grades against these: the recorded pages were right on that day, even after
	 * a newer release changed the question set. Empty for older cassettes.
	 */
	public List<String> recordedExpected() {
		return recordedExpected;
	}

	/** The grade the live run got, or null for an older cassette. */
	public Grade recordedGrade() {
		return recordedGrade;
	}

	public String recordedAsOf() {
		return recordedAsOf;
	}

	public boolean diverged() {
		return !divergences.isEmpty();
	}

	public List<String> divergences() {
		return List.copyOf(divergences);
	}

	static String key(ToolCall call) {
		return call.name() + "\n" + call.argumentsJson();
	}

	/** Wraps the real model so that each response it gives is stored. */
	public ChatModel record(ChatModel model) {
		return new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				ModelResponse response = model.chat(messages, tools);
				modelResponses.add(response);
				return response;
			}

			@Override
			public ModelResponse stream(List<Message> messages, List<ToolDefinition> tools, ModelStreamHandler handler) {
				ModelResponse response = model.stream(messages, tools, handler);
				modelResponses.add(response);
				return response;
			}

			@Override
			public ModelInfo info() {
				return model.info();
			}
		};
	}

	/** Wraps every tool of the registry so that each result is stored. */
	public ToolRegistry record(ToolRegistry registry) {
		List<Tool> wrapped = new ArrayList<>();
		for (Tool tool : registry.tools()) {
			toolDefinitions.add(Map.of("name", tool.name(), "description", tool.description(), "parameters", tool.parametersJson()));
			wrapped.add(new Tool() {

				@Override
				public String name() {
					return tool.name();
				}

				@Override
				public String description() {
					return tool.description();
				}

				@Override
				public String parametersJson() {
					return tool.parametersJson();
				}

				@Override
				public ToolResult execute(ToolCall toolCall) {
					ToolResult result = tool.execute(toolCall);
					toolResults.computeIfAbsent(key(toolCall), ignored -> new ArrayList<>()).add(result);
					return result;
				}
			});
		}
		return new ToolRegistry(wrapped);
	}

	/** A model that gives the recorded responses in order. */
	public ChatModel replayModel() {
		Deque<ModelResponse> remaining = new ArrayDeque<>(modelResponses);
		return new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<ToolDefinition> tools) {
				if (remaining.isEmpty()) {
					divergences.add("model call " + (modelResponses.size() + 1) + " was not recorded");
					return new ModelResponse("");
				}
				return remaining.removeFirst();
			}

			@Override
			public ModelInfo info() {
				return modelInfo;
			}
		};
	}

	/** Tools with the recorded definitions that give the recorded results. */
	public ToolRegistry replayTools() {
		Map<String, Deque<ToolResult>> remaining = new LinkedHashMap<>();
		toolResults.forEach((key, results) -> remaining.put(key, new ArrayDeque<>(results)));
		List<Tool> tools = new ArrayList<>();
		for (Map<String, Object> definition : toolDefinitions) {
			String name = (String) definition.get("name");
			tools.add(new Tool() {

				@Override
				public String name() {
					return name;
				}

				@Override
				public String description() {
					return (String) definition.get("description");
				}

				@Override
				public String parametersJson() {
					return (String) definition.get("parameters");
				}

				@Override
				public ToolResult execute(ToolCall toolCall) {
					Deque<ToolResult> results = remaining.get(key(toolCall));
					if (results == null || results.isEmpty()) {
						divergences.add("tool call not recorded: " + name + " " + toolCall.argumentsJson());
						return ToolResult.failure(toolCall.id(), name, "Replay: this call was not recorded.");
					}
					ToolResult recorded = results.size() > 1 ? results.removeFirst() : results.peekFirst();
					return new ToolResult(toolCall.id(), name, recorded.success(), recorded.content());
				}
			});
		}
		return new ToolRegistry(tools);
	}

	public void save(Path file, EvalCase evalCase, String answer, Grade grade) throws IOException {
		Map<String, Object> root = new LinkedHashMap<>();
		root.put("id", evalCase.id());
		root.put("question", evalCase.question());
		root.put("model", Map.of("provider", modelInfo.provider(), "model", modelInfo.model(), "endpoint", Objects.requireNonNullElse(modelInfo.endpoint(), "")));
		root.put("recordedAt", java.time.LocalDate.now().toString());
		root.put("answer", answer);
		root.put("grade", grade.name());
		root.put("expected", evalCase.expected().stream().map(java.util.regex.Pattern::pattern).toList());
		root.put("expectedAsOf", Objects.requireNonNullElse(evalCase.asOf(), ""));
		root.put("tools", toolDefinitions);
		List<Object> responses = new ArrayList<>();
		for (ModelResponse response : modelResponses) {
			List<Object> calls = new ArrayList<>();
			for (ToolCall call : response.toolCalls()) {
				calls.add(Map.of("id", call.id(), "name", call.name(), "arguments", call.argumentsJson()));
			}
			responses.add(Map.of("content", response.content(), "toolCalls", calls));
		}
		root.put("modelResponses", responses);
		List<Object> results = new ArrayList<>();
		toolResults.forEach((key, list) -> {
			for (ToolResult result : list) {
				int split = key.indexOf('\n');
				results.add(Map.of("tool", key.substring(0, split), "arguments", key.substring(split + 1), "success", result.success(), "content", result.content()));
			}
		});
		root.put("toolResults", results);
		Files.createDirectories(file.toAbsolutePath().getParent());
		Files.writeString(file, JsonWriter.write(root), StandardCharsets.UTF_8);
	}

	@SuppressWarnings("unchecked")
	public static Cassette load(Path file) throws IOException {
		Map<String, Object> root = JsonParser.parseObject(Files.readString(file, StandardCharsets.UTF_8));
		Map<String, Object> model = (Map<String, Object>) root.get("model");
		ModelInfo info = new ModelInfo((String) model.get("provider"), (String) model.get("model"), (String) model.get("endpoint"));
		List<ModelResponse> responses = new ArrayList<>();
		for (Object entry : (List<Object>) root.getOrDefault("modelResponses", List.of())) {
			Map<String, Object> map = (Map<String, Object>) entry;
			List<ToolCall> calls = new ArrayList<>();
			for (Object callEntry : (List<Object>) map.getOrDefault("toolCalls", List.of())) {
				Map<String, Object> call = (Map<String, Object>) callEntry;
				calls.add(new ToolCall((String) call.get("id"), (String) call.get("name"), (String) call.get("arguments")));
			}
			responses.add(new ModelResponse((String) map.getOrDefault("content", ""), calls));
		}
		Map<String, List<ToolResult>> results = new LinkedHashMap<>();
		for (Object entry : (List<Object>) root.getOrDefault("toolResults", List.of())) {
			Map<String, Object> map = (Map<String, Object>) entry;
			String tool = (String) map.get("tool");
			results.computeIfAbsent(tool + "\n" + map.get("arguments"), ignored -> new ArrayList<>())
					.add(new ToolResult("recorded", tool, Boolean.TRUE.equals(map.get("success")), (String) map.get("content")));
		}
		List<Map<String, Object>> definitions = new ArrayList<>();
		for (Object entry : (List<Object>) root.getOrDefault("tools", List.of())) {
			definitions.add((Map<String, Object>) entry);
		}
		Cassette cassette = new Cassette(info, responses, results, definitions);
		List<String> expected = new ArrayList<>();
		for (Object pattern : (List<Object>) root.getOrDefault("expected", List.of())) {
			expected.add((String) pattern);
		}
		cassette.recordedExpected = List.copyOf(expected);
		cassette.recordedAsOf = (String) root.get("expectedAsOf");
		Object grade = root.get("grade");
		cassette.recordedGrade = grade instanceof String name ? Grade.valueOf(name) : null;
		return cassette;
	}
}
