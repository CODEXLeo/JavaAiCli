package com.java.ai.cli.eval;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.java.ai.cli.agent.Agent;
import com.java.ai.cli.tool.AgentContext;
import com.java.ai.cli.agent.SystemPromptManager;
import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.Message;
import com.java.ai.cli.model.MessageRole;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelResponse;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.tool.ToolRegistry;
import com.java.ai.cli.model.ToolResult;

/**
 * Writes the seed cassettes in src/test/resources/eval-cassettes/scripted/ that
 * CI replays. Run it with the test classpath after changing the question set:
 *
 * <pre>
 * java -cp target/classes:target/test-classes com.java.ai.cli.eval.SeedCassettes
 * </pre>
 *
 * The "model" is scripted (search the question, fetch the captured page, answer
 * with the given text) and the tools return pages captured from real runs, so a
 * seed cassette tests the application's own pipeline: source checks, evidence
 * extraction and the evidence-built answer. Cassettes recorded from real models
 * (EvalMain --record) test the models as well.
 */
public final class SeedCassettes {

	/** Question id, captured page (classpath), and the scripted model's final answer. */
	private record Seed(String id, String page, String modelAnswer) {
	}

	private static final List<Seed> SEEDS = List.of(new Seed("python-latest", "version-pages/python-downloads.txt", "The latest Python release is Python 3.15.2."),
			new Seed("spring-boot-latest", "version-pages/springboot-releases-1128.txt", "The latest Spring Boot release is 4.2.0."),
			new Seed("emacs-latest", "version-pages/emacs-history-1127.txt", "The latest GNU Emacs release is 31.1."),
			new Seed("c-latest", "version-pages/iso-c-2024.txt", "The latest C standard is C23, ISO/IEC 9899:2024."),
			new Seed("go-latest", "version-pages/go-release-history.txt", "The latest Go release is go1.27.4."),
			new Seed("rust-latest", "version-pages/rust-releases.txt", "The latest Rust release is 1.100.0."),
			new Seed("fifa-2026", "version-pages/fifa-inside-spain-crowned.txt", "Spain won the FIFA World Cup 2026."),
			new Seed("netaji-birthday", "research-pages/netaji-bose-wikipedia-1128.txt", "Subhas Chandra Bose was born on 23 January 1897."),
			new Seed("india-independence", "research-pages/india-independence-wikipedia.txt", "India's Independence Day is 15 August, marking independence on 15 August 1947."),
			new Seed("arithmetic", null, "17 * 23 = 391."));

	private static final Pattern URL_LINE = Pattern.compile("(?m)^URL:\\s*(\\S+)");
	private static final Pattern TITLE_LINE = Pattern.compile("(?m)^Title:\\s*(.+)$");

	public static void main(String[] args) throws IOException {
		Path directory = Path.of(args.length > 0 ? args[0] : "src/test/resources/eval-cassettes/scripted");
		Map<String, EvalCase> cases = new java.util.LinkedHashMap<>();
		EvalCase.loadDefault().forEach(c -> cases.put(c.id(), c));
		for (Seed seed : SEEDS) {
			EvalCase evalCase = cases.get(seed.id());
			String page = seed.page() == null ? null : read(seed.page());
			String url = page == null ? null : first(URL_LINE, page);
			String title = page == null ? null : first(TITLE_LINE, page);
			ModelInfo info = new ModelInfo("scripted", "seed", "none");
			Cassette cassette = Cassette.recording(info);
			Agent agent = new Agent(cassette.record(scriptedModel(info, url, seed.modelAnswer())), cassette.record(tools(url, title, page)),
					new SystemPromptManager(new AgentConfig("prompts/system-prompt.txt")), AgentContext.allowAllTools(), new PrivacyFilter());
			String answer = agent.chat(evalCase.question());
			Grade grade = Grade.of(evalCase, answer);
			cassette.save(directory.resolve(seed.id() + ".json"), evalCase, answer, grade);
			System.out.println(grade.mark() + " " + seed.id() + ": " + answer.replaceAll("\\s+", " "));
		}
	}

	private static ChatModel scriptedModel(ModelInfo info, String url, String finalAnswer) {
		return new ChatModel() {

			@Override
			public ModelResponse chat(List<Message> messages) {
				return chat(messages, List.of());
			}

			@Override
			public ModelResponse chat(List<Message> messages, List<com.java.ai.cli.model.ToolDefinition> tools) {
				// One question per cassette: the whole conversation is the turn. The application
				// adds its own user-role instructions, so the last user message is not the question.
				String question = messages.stream().filter(m -> m.role() == MessageRole.USER).findFirst().map(Message::content).orElse("");
				boolean searched = messages.stream().anyMatch(m -> m.role() == MessageRole.TOOL && m.content().contains("Search engine:"));
				boolean fetched = messages.stream().anyMatch(m -> m.role() == MessageRole.TOOL && m.content().contains("HTTP status:"));
				if (url != null && !tools.isEmpty() && !searched) {
					return new ModelResponse("", List.of(new ToolCall("s1", "web_search", "{\"query\":\"" + question.replace("\"", "'") + "\"}")));
				}
				if (url != null && !tools.isEmpty() && !fetched) {
					return new ModelResponse("", List.of(new ToolCall("f1", "web_fetch", "{\"url\":\"" + url + "\"}")));
				}
				return new ModelResponse(finalAnswer);
			}

			@Override
			public ModelInfo info() {
				return info;
			}
		};
	}

	private static ToolRegistry tools(String url, String title, String page) {
		Tool search = tool("web_search", "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"]}",
				call -> url == null ? "Search engine: test\nQuery: q\nResults: 0\n" : "Search engine: test\nQuery: q\nResults: 1\n\n1. " + title + "\nURL: " + url + "\nSnippet: " + title);
		Tool fetch = tool("web_fetch", "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\"}},\"required\":[\"url\"]}",
				call -> page != null && call.argumentsJson().contains(url) ? page : "URL: about:blank\nHTTP status: 404\nContent-Type: text/html\n\nNot found");
		return new ToolRegistry(List.of(search, fetch));
	}

	private static Tool tool(String name, String parameters, java.util.function.Function<ToolCall, String> body) {
		return new Tool() {

			@Override
			public String name() {
				return name;
			}

			@Override
			public String description() {
				return name;
			}

			@Override
			public String parametersJson() {
				return parameters;
			}

			@Override
			public ToolResult execute(ToolCall toolCall) {
				return ToolResult.success(toolCall.id(), name, body.apply(toolCall));
			}
		};
	}

	private static String first(Pattern pattern, String text) {
		Matcher matcher = pattern.matcher(text);
		return matcher.find() ? matcher.group(1).trim() : "";
	}

	private static String read(String resource) throws IOException {
		try (InputStream input = SeedCassettes.class.getClassLoader().getResourceAsStream(resource)) {
			return new String(input.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
