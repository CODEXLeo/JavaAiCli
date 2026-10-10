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
				Search the web for information. Use this tool when current,
				external, or online information is needed. The search engine
				can optionally be selected; otherwise the configured default
				search engine is used.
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
			SearchResponse response;

			if (maxResults == null) {

				if (engine == null) {
					response = searchManager.search(query);
				} else {
					response = searchManager.search(engine, query);
				}

			} else {
				SearchRequest request = new SearchRequest(query, maxResults);
				if (engine == null) {
					response = searchManager.search(request);
				} else {
					response = searchManager.search(engine, request);
				}
			}
			return ToolResult.success(toolCall.id(), name(), formatResponse(response));
		} catch (RuntimeException exception) {
			return ToolResult.failure(toolCall.id(), name(), exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage());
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