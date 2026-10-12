package com.java.ai.cli.tool.search;

import java.util.Map;
import java.util.Objects;

import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.search.SearchManager;
import com.java.ai.cli.search.SearchRequest;
import com.java.ai.cli.search.SearchResponse;
import com.java.ai.cli.search.SearchResult;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.tool.ToolResult;

public final class WebSearchTool implements Tool {

	private final SearchManager searchManager;

	public WebSearchTool(SearchManager searchManager) {
		this.searchManager = Objects.requireNonNull(searchManager, "searchManager must not be null");
	}

	@Override
	public String name() {
		return "web_search";
	}



	@Override
	public String description() {
		return """
				Search the web for information.

				Use one focused query for the exact fact or official document
				requested. Prefer official or primary sources.

            Inspect the result count, titles, URLs, and snippets before
            deciding whether another search is needed.

            The application enforces a per-turn research budget. Normally
            use one search. Another search is appropriate only when the
            initial search fails, returns no usable results, or collected
            evidence is missing, stale, weak, or contradictory.

            Do not repeat the same query or change its wording cosmetically.
            When useful results exist, fetch the best source rather than
            searching repeatedly. Do not invent results or URLs.
            """;
	}


	@Override
	public String parametersJson() {
		return """
				{
				  "type": "object",
				  "properties": {
				    "query": {
				      "type": "string",
				      "description": "The web search query."
				    },
				    "engine": {
				      "type": "string",
				      "description": "Optional search engine: google, bing, or searxng."
				    },
				    "maxResults": {
				      "type": "integer",
				      "minimum": 1,
				      "maximum": 20,
				      "description": "Maximum number of search results."
				    }
				  },
				  "required": [
				    "query"
				  ],
				  "additionalProperties": false
				}
				""";
	}

	@Override
	public ToolResult execute(ToolCall toolCall) {
		Objects.requireNonNull(toolCall, "toolCall must not be null");
		try {
			Map<String, Object> arguments = JsonParser.parseObject(toolCall.argumentsJson());
			String query = requiredString(arguments, "query");
			String engine = optionalString(arguments, "engine");
			Integer maxResults = optionalInteger(arguments, "maxResults");
			/*
			 * Preserve the configured default result limit.
			 */
			int resultLimit = maxResults == null ? searchManager.defaultMaxResults() : maxResults;
			SearchRequest request = new SearchRequest(query, resultLimit);
			/*
			 * Explicit engine selection takes precedence.
			 *
			 * Otherwise the manager applies its existing automatic routing policy.
			 */
			String selectedEngine = engine == null ? searchManager.engineForQuery(query) : engine;
			/*
			 * Google -> Bing fallback is handled by SearchManager.
			 */
			SearchResponse response = searchManager.searchWithFallback(selectedEngine, request);
			String formattedResponse = formatResponse(response);
			/*
			 * Report the engine actually used, not just the originally requested engine.
			 */
			if (!response.engine().equalsIgnoreCase(selectedEngine)) {
				formattedResponse = "Primary search engine: " + selectedEngine + "\n" + "Fallback search engine: " + response.engine() + "\n" + "Fallback used: yes" + "\n\n" + formattedResponse;
			}
			return ToolResult.success(toolCall.id(), name(), formattedResponse);
		} catch (RuntimeException exception) {
			String message = exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
			return ToolResult.failure(toolCall.id(), name(), message);
		}
	}

	private String requiredString(Map<String, Object> arguments, String key) {
		Object value = arguments.get(key);
		if (!(value instanceof String string) || string.isBlank()) {
			throw new IllegalArgumentException("Tool argument '" + key + "' must be a non-blank string.");
		}
		return string.trim();
	}

	private String optionalString(Map<String, Object> arguments, String key) {
		Object value = arguments.get(key);
		if (value == null) {
			return null;
		}
		if (!(value instanceof String string)) {
			throw new IllegalArgumentException("Tool argument '" + key + "' must be a string.");
		}
		if (string.isBlank()) {
			throw new IllegalArgumentException("Tool argument '" + key + "' must not be blank.");
		}
		return string.trim();
	}

	private Integer optionalInteger(Map<String, Object> arguments, String key) {
		Object value = arguments.get(key);
		if (value == null) {
			return null;
		}
		if (!(value instanceof Number number)) {
			throw new IllegalArgumentException("Tool argument '" + key + "' must be an integer.");
		}
		long longValue = number.longValue();
		if (number.doubleValue() != longValue) {
			throw new IllegalArgumentException("Tool argument '" + key + "' must be an integer.");
		}
		if (longValue < 1 || longValue > 20) {
			throw new IllegalArgumentException("Tool argument '" + key + "' must be between 1 and 20.");
		}
		return (int) longValue;
	}

	private String formatResponse(SearchResponse response) {
		StringBuilder output = new StringBuilder();
		output.append("Search engine: ");
		output.append(response.engine());
		output.append('\n');
		output.append("Query: ");
		output.append(response.query());
		output.append('\n');
		output.append("Results: ");
		output.append(response.results().size());
		output.append('\n');
		output.append('\n');
		if (response.isEmpty()) {
			output.append("No search results were found.");
			return output.toString();
		}
		int index = 1;
		for (SearchResult result : response.results()) {
			output.append(index++).append(". ").append(result.title()).append('\n');
			output.append("URL: ").append(result.url()).append('\n');
			if (!result.snippet().isBlank()) {
				output.append("Snippet: ").append(result.snippet()).append('\n');
			}
			output.append('\n');
		}
		return output.toString().trim();
	}
}
