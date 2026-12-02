package com.java.ai.cli;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Locale;

import com.java.ai.cli.agent.Agent;
import com.java.ai.cli.tool.AgentContext;
import com.java.ai.cli.agent.SystemPromptManager;
import com.java.ai.cli.config.AgentConfig;
import com.java.ai.cli.config.Configuration;
import com.java.ai.cli.console.PlainTextStreamHandler;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.model.ModelInfo;
import com.java.ai.cli.model.ModelStreamHandler;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.routing.ModelRouter;
import com.java.ai.cli.search.SearchManager;
import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.tool.DefaultToolRegistry;

public final class AiAgent {

	private AiAgent() {
	}

	public static void main(String[] args) {
		/*
		 * Verified answers to plain factual questions are kept in ~/.java-ai-cli. Set
		 * -Djava-ai-cli.fact-cache.dir=... to move it, or to an empty value to turn
		 * it off. Tests never pass through here, so they never write to it.
		 */
		if (System.getProperty("java-ai-cli.fact-cache.dir") == null) {
			System.setProperty("java-ai-cli.fact-cache.dir", java.nio.file.Path.of(System.getProperty("user.home"), ".java-ai-cli").toString());
		}
		Configuration configuration = new Configuration();
		ModelRouter modelRouter = new ModelRouter(configuration);
		ChatModel chatModel = modelRouter.defaultModel();
		SearchManager searchManager = new SearchManager(configuration.search(), new com.java.ai.cli.security.SecretManager(configuration.secret()));
		ModelInfo modelInfo = chatModel.info();
		AgentConfig agentConfig = configuration.agent();
		SystemPromptManager systemPromptManager = new SystemPromptManager(agentConfig, configuration.applicationName(), modelInfo);
		AgentContext agentContext = AgentContext.from(agentConfig);
		PrivacyFilter privacyFilter = new PrivacyFilter(configuration.privacy());
		Agent agent = new Agent(chatModel, DefaultToolRegistry.create(searchManager), systemPromptManager, agentContext, privacyFilter);
		printBanner(configuration, chatModel.info(), agentContext, privacyFilter, searchManager);
		searchManager.setAutomaticRoutingEnabled(true);
		try (BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(System.in))) {
			runAiAgent(bufferedReader, agent, modelRouter, searchManager, configuration);
		} catch (IOException exception) {
			System.err.println();
			System.err.println("ERROR: Failed to read from standard input.");
			System.err.println(exception.getMessage());
		}
	}

	private static void runAiAgent(BufferedReader bufferedReader, Agent agent, ModelRouter modelRouter, SearchManager searchManager, Configuration configuration) throws IOException {
		boolean automaticRoutingEnabled = true;
		while (true) {
			System.out.print("You > ");
			String input = bufferedReader.readLine();
			if (input == null) {
				break;
			}
			input = input.trim();
			if (input.isEmpty()) {
				continue;
			}
			if (input.equalsIgnoreCase("/exit") || input.equalsIgnoreCase("/quit")) {
				System.out.println();
				System.out.println("Goodbye!");
				break;
			}
			if (input.equalsIgnoreCase("/clear")) {
				agent.clearConversation();
				System.out.println();
				System.out.println("Conversation cleared.");
				System.out.println();
				continue;
			}
			if (input.equalsIgnoreCase("/help")) {
				printHelp();
				continue;
			}
			if (isCommand(input, "/model")) {
				handleModelCommand(input, agent, modelRouter, configuration);
				continue;
			}
			if (isCommand(input, "/search")) {
				handleSearchCommand(input, searchManager);
				continue;
			}
			if (isCommand(input, "/eval")) {
				handleEvalCommand(input, agent);
				continue;
			}
			if (isCommand(input, "/route")) {
				automaticRoutingEnabled = handleRoutingCommand(input, searchManager, automaticRoutingEnabled);
				continue;
			}
			if (automaticRoutingEnabled) {
				try {
					String selectedModelId = modelRouter.modelIdForRequest(input);
					ModelInfo activeInfo = agent.chatModel().info();
					if (!selectedModelId.equalsIgnoreCase(activeInfo.provider())) {
						ChatModel selectedModel = modelRouter.route(selectedModelId);
						ModelInfo selectedInfo = selectedModel.info();
						SystemPromptManager promptManager = new SystemPromptManager(configuration.agent(), configuration.applicationName(), selectedInfo);
						agent.switchModel(selectedModel, promptManager);
						System.out.println();
						System.out.println("[automatic model route: " + selectedInfo.provider() + " / " + selectedInfo.model() + "]");
					}
				} catch (RuntimeException exception) {
					System.err.println();
					System.err.println("ERROR: Automatic model routing failed: " + safeMessage(exception));
					System.err.println();
					continue;
				}
			}
			processInput(agent, input);
		}
	}

	/**
	 * /eval runs the question set on the current model; /eval openai,ollama-local
	 * on the named ones. Results are graded and written to target/eval/.
	 */
	private static void handleEvalCommand(String input, Agent agent) {
		String argument = commandArgument(input, "/eval");
		String models = argument.isBlank() ? agent.chatModel().info().provider() : argument.replaceAll("\\s+", "");
		try {
			com.java.ai.cli.eval.EvalMain.main(new String[] { "--models", models });
		} catch (java.io.IOException | RuntimeException exception) {
			System.err.println();
			System.err.println("ERROR: Evaluation failed: " + (exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage()));
			System.err.println();
		}
	}

	private static boolean isCommand(String input, String command) {
		return input.equalsIgnoreCase(command) || input.regionMatches(true, 0, command, 0, command.length()) && input.length() > command.length() && Character.isWhitespace(input.charAt(command.length()));
	}

	private static void handleModelCommand(String input, Agent agent, ModelRouter modelRouter, Configuration configuration) {
		String argument = commandArgument(input, "/model");
		if (argument.isEmpty()) {
			printCurrentModel(agent.chatModel().info());
			System.out.println();
			System.out.println("Available models: " + String.join(", ", modelRouter.supportedModels()));
			System.out.println();
			return;
		}
		if (!modelRouter.supports(argument)) {
			System.out.println();
			System.out.println("Unknown model provider: " + argument);
			System.out.println("Available models: " + String.join(", ", modelRouter.supportedModels()));
			System.out.println();
			return;
		}
		try {
			ChatModel newModel = modelRouter.route(argument);
			ModelInfo newModelInfo = newModel.info();
			SystemPromptManager newSystemPromptManager = new SystemPromptManager(configuration.agent(), configuration.applicationName(), newModelInfo);
			agent.switchModel(newModel, newSystemPromptManager);
			System.out.println();
			System.out.println("Model switched successfully.");
			printCurrentModel(newModelInfo);
			System.out.println("Conversation preserved.");
			System.out.println();
		} catch (RuntimeException exception) {
			System.out.println();
			System.out.println("ERROR: " + safeMessage(exception));
			System.out.println();
		}
	}

	private static void handleSearchCommand(String input, SearchManager searchManager) {
		String argument = commandArgument(input, "/search");
		if (argument.isEmpty()) {
			printCurrentSearchEngine(searchManager);
			return;
		}
		String normalized = argument.trim().toLowerCase(Locale.ROOT);
		if (!searchManager.supports(normalized)) {
			System.out.println();
			System.out.println("Unknown search engine: " + argument);
			System.out.println("Available search engines: " + availableSearchEngines(searchManager));
			System.out.println();
			return;
		}
		try {
			searchManager.setDefaultEngine(normalized);
			System.out.println();
			System.out.println("Search engine switched successfully.");
			System.out.println("Search   : " + searchManager.defaultEngine());
			System.out.println();
		} catch (RuntimeException exception) {
			System.out.println();
			System.out.println("ERROR: " + safeMessage(exception));
			System.out.println();
		}
	}

	private static boolean handleRoutingCommand(String input, SearchManager searchManager, boolean currentMode) {
		String argument = commandArgument(input, "/route").toLowerCase(Locale.ROOT);
		if (argument.isEmpty()) {
			System.out.println();
			System.out.println("Routing mode: " + (currentMode ? "auto" : "manual"));
			System.out.println("Model routing: " + (currentMode ? "automatic" : "manual"));
			System.out.println("Search routing: " + (searchManager.automaticRoutingEnabled() ? "automatic" : "manual"));
			System.out.println("Usage: /route auto | /route manual");
			System.out.println();
			return currentMode;
		}
		if ("auto".equals(argument)) {
			searchManager.setAutomaticRoutingEnabled(true);
			System.out.println();
			System.out.println("Automatic model and search routing enabled.");
			System.out.println();

			return true;
		}

		if ("manual".equals(argument)) {

			searchManager.setAutomaticRoutingEnabled(false);

			System.out.println();
			System.out.println("Manual routing enabled. The active model and " + "selected search engine will be used.");
			System.out.println();

			return false;
		}

		System.out.println();
		System.out.println("Unknown routing mode: " + argument);
		System.out.println("Usage: /route auto | /route manual");
		System.out.println();

		return currentMode;
	}

	private static String commandArgument(String input, String command) {

		if (input.length() <= command.length()) {
			return "";
		}

		return input.substring(command.length()).trim();
	}

	private static void printCurrentModel(ModelInfo modelInfo) {

		System.out.println();
		System.out.println("Current model");
		System.out.println("Provider : " + modelInfo.provider());
		System.out.println("Model    : " + modelInfo.model());
		System.out.println("Endpoint : " + modelInfo.endpoint());
	}

	private static void printCurrentSearchEngine(SearchManager searchManager) {

		System.out.println();
		System.out.println("Current search engine: " + searchManager.defaultEngine());
		System.out.println("Available search engines: " + availableSearchEngines(searchManager));
		System.out.println();
	}

	private static String availableSearchEngines(SearchManager searchManager) {

		return String.join(", ", searchManager.engines().stream().map(engine -> engine.name()).toList());
	}

	private static void processInput(Agent agent, String input) {

		try {

			System.out.println();
			System.out.println("AI >");

			ModelStreamHandler consoleHandler = new ModelStreamHandler() {

				@Override
				public void onText(String text) {
					System.out.print(text);
					System.out.flush();
				}

				@Override
				public void onToolCall(ToolCall toolCall) {
					System.out.println();
					System.out.println("[tool: " + toolCall.name() + "]");
				}
			};

			// Models write formulas as LaTeX (\times, \[ ... \]), which a terminal shows raw. Convert it
			// for display only; symbols such as × and ³ only when the console really prints UTF-8.
			PlainTextStreamHandler displayHandler = new PlainTextStreamHandler(consoleHandler,
					java.nio.charset.StandardCharsets.UTF_8.equals(System.out.charset()));
			agent.chatStreaming(input, displayHandler);
			displayHandler.flush();

			System.out.println();
			System.out.println();

		} catch (RuntimeException exception) {

			System.err.println();
			System.err.println("ERROR: " + safeMessage(exception));
			System.err.println();
		}
	}

	private static void printBanner(Configuration configuration, ModelInfo modelInfo, AgentContext context, PrivacyFilter privacyFilter, SearchManager searchManager) {

		System.out.println();
		System.out.println("======================================");
		System.out.println("              " + configuration.applicationName());
		System.out.println("======================================");
		System.out.println("Model    : " + modelInfo.model());
		System.out.println("Provider : " + modelInfo.provider());
		System.out.println("Endpoint : " + modelInfo.endpoint());
		System.out.println();

		System.out.println("Search   : " + searchManager.defaultEngine());
		System.out.println("Search API: " + (searchManager.apiEngines().isEmpty() ? "none (set TAVILY_API_KEY or BRAVE_SEARCH_API_KEY in .env)"
				: String.join(", ", searchManager.apiEngines()) + " (tried first)"));
		System.out.println("Routing  : automatic");
		System.out.println("Privacy  : " + (privacyFilter.enabled() ? "enabled" : "disabled"));

		if (context.allowsAllTools()) {
			System.out.println("Tools    : all registered tools");
		} else {
			System.out.println("Tools    : " + String.join(", ", context.allowedTools()));
		}

		System.out.println();
		System.out.println("Streaming: enabled");
		System.out.println("Type /help for commands.");
		System.out.println("Type /exit to quit.");
		System.out.println("Type /clear to clear conversation.");
		System.out.println();
	}

	private static void printHelp() {

		System.out.println();
		System.out.println("Commands:");
		System.out.println("  /model                 Show current model");
		System.out.println("  /model <provider>      Switch model provider");
		System.out.println("  /search                Show current search engine");
		System.out.println("  /search <engine>       Set default search engine");
		System.out.println("  /route                 Show routing mode");
		System.out.println("  /route auto            Enable automatic model/search routing");
		System.out.println("  /route manual          Disable automatic routing");
		System.out.println("  /eval                  Grade the current model on the question set");
		System.out.println("  /eval <model,model>    Grade the named models (ollama-local, ollama-cloud, openai)");
		System.out.println("  /clear                 Clear conversation");
		System.out.println("  /help                  Show this help");
		System.out.println("  /exit                  Exit");

		System.out.println();
		System.out.println("Model providers:");
		System.out.println("  ollama-local");
		System.out.println("  ollama-cloud");
		System.out.println("  openai");

		System.out.println();
		System.out.println("Search engines (default for /search):");
		System.out.println("  google");
		System.out.println("  bing");
		System.out.println("  duckduckgo");
		System.out.println("  searxng");
		System.out.println("Tavily and Brave are tried first whenever their API keys are set.");

		System.out.println();
	}

	private static String safeMessage(RuntimeException exception) {

		String message = exception.getMessage();

		if (message == null || message.isBlank()) {
			return exception.getClass().getSimpleName();
		}

		return message;
	}
}