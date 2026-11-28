package com.java.ai.cli.tool.search;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.java.ai.cli.exception.SearchException;
import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.search.SearchManager;
import com.java.ai.cli.search.SearchQueryNormalizer;
import com.java.ai.cli.search.SearchRequest;
import com.java.ai.cli.search.SearchResponse;
import com.java.ai.cli.search.SearchResult;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.model.ToolResult;

public final class WebSearchTool implements Tool {

	private static final Set<String> ALLOWED_ENGINES = Set.of("google", "bing", "searxng");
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

				Build the query from only the subject and the fact or
				document being requested. Do not include conversational
				instructions such as "give me the exact correct answer"
				or "search the web".

				Prefer official or primary sources. Search-result titles,
				URLs and snippets are discovery metadata, not proof that
				a page supports a claim. Fetch relevant pages and verify
				the requested fact against their actual contents.

				The application enforces a per-turn budget of at most two
				searches and two distinct fetched pages. Normally perform
				one focused search and fetch the best relevant result.
				Search again only when results are missing, irrelevant,
				stale, weak or conflicting, and only if budget remains.

				Never invent search results, page contents, URLs or
				verification. If no result passes relevance checks, say
				so rather than answering from an unrelated result.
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
				      "description": "A concise query containing the subject and requested fact, without instructions to the assistant."
				    },
				    "engine": {
				      "type": "string",
				      "enum": ["google", "bing", "searxng"],
				      "description": "Optional search engine override."
				    },
				    "maxResults": {
				      "type": "integer",
				      "minimum": 1,
				      "maximum": 20,
				      "description": "Maximum number of search results; values below the application's default are raised to it."
				    }
				  },
				  "required": ["query"],
				  "additionalProperties": false
				}
				""";
	}

	@Override
	public ToolResult execute(ToolCall toolCall) {
		Objects.requireNonNull(toolCall, "toolCall must not be null");
		try {
			Map<String, Object> arguments = JsonParser.parseObject(toolCall.argumentsJson());
			String rawQuery = requiredString(arguments, "query");
			String query = SearchQueryNormalizer.normalize(rawQuery);
			if (query.isBlank()) {
				throw new IllegalArgumentException("Search query became empty after normalization.");
			}
			String requestedEngine = optionalString(arguments, "engine");
			Integer maxResults = optionalInteger(arguments, "maxResults");
			if (requestedEngine != null && !ALLOWED_ENGINES.contains(requestedEngine.toLowerCase(Locale.ROOT))) {
				throw new IllegalArgumentException("Unsupported search engine '" + requestedEngine + "'. Allowed engines: google, bing, searxng.");
			}
			/*
			 * The model may ask for more results than the configured default, never fewer: with
			 * one result, the official page is usually not among them. (D-66)
			 */
			int resultLimit = maxResults == null ? searchManager.defaultMaxResults() : Math.max(maxResults, searchManager.defaultMaxResults());
			/*
			 * Manual routing remains authoritative.
			 *
			 * In automatic mode, an explicit engine argument overrides automatic selection.
			 */
			String selectedEngine;
			if (!searchManager.automaticRoutingEnabled()) {
				selectedEngine = searchManager.engineForQuery(query);
			} else if (requestedEngine != null) {
				selectedEngine = requestedEngine.toLowerCase(Locale.ROOT);
			} else {
				selectedEngine = searchManager.engineForQuery(query);
			}
			SearchRequest searchRequest = new SearchRequest(query, resultLimit);
			SearchResponse rawResponse;
			/*
			 * Set by the application, never by the model: a plain factual question on the
			 * local model is searched with SearXNG alone, so it spends no search-API credit.
			 * If SearXNG fails, the search fails; there is no paid fallback.
			 */
			boolean freeOnly = Boolean.TRUE.equals(arguments.get("freeOnly"));
			if (freeOnly) {
				selectedEngine = "searxng";
				rawResponse = searchManager.search(selectedEngine, searchRequest);
			} else if (searchManager.automaticRoutingEnabled()) {
				/*
				 * Automatic mode may recover from a blocked provider or a provider that returns
				 * irrelevant results.
				 */
				rawResponse = searchManager.searchWithFallback(selectedEngine, searchRequest);
			} else {
				/*
				 * Manual mode is strict when the selected provider responds.
				 *
				 * Do not silently change engines just because the selected provider returns
				 * results that fail relevance filtering.
				 *
				 * If the provider itself fails, for example because of a security challenge,
				 * permit provider fallback.
				 */
				try {
					rawResponse = searchManager.search(selectedEngine, searchRequest);
				} catch (SearchException primaryFailure) {
					try {
						rawResponse = searchManager.searchWithProviderFallback(selectedEngine, searchRequest);
					} catch (RuntimeException fallbackFailure) {
						if (fallbackFailure != primaryFailure) {
							fallbackFailure.addSuppressed(primaryFailure);
						}
						throw fallbackFailure;
					}
				}
			}
			/*
			 * Keep the existing intent-specific filtering. Provider fallback must not
			 * bypass these checks.
			 */
			List<SearchResult> filteredResults = SearchQueryNormalizer.filterForIntent(query, rawResponse.results());
			SearchResponse response = new SearchResponse(rawResponse.engine(), query, filteredResults);
			String formattedResponse = formatResponse(response);
			if (SearchQueryNormalizer.isBirthDateQuery(query)) {
				formattedResponse = "Requested fact: the person's birth date or birthday.\n" + "Answer that fact only. Do not substitute another " + "biographical fact, such as the origin of a title.\n"
						+ "Search-result metadata alone does not verify the " + "birth date. Fetch a relevant page and check its " + "contents. If the fetched evidence does not state "
						+ "the date, say it could not be verified.\n\n" + formattedResponse;
			}
			if (!response.engine().equalsIgnoreCase(selectedEngine)) {
				formattedResponse = "Primary search engine: " + selectedEngine + "\n" + "Fallback search engine: " + response.engine() + "\n" + "Fallback used: yes\n\n" + formattedResponse;
			}
			if (!rawQuery.equals(query)) {
				formattedResponse = "Normalized search query: " + singleLine(query) + "\n" + "Instruction wording was removed from the " + "model-generated query.\n\n" + formattedResponse;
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

	private String singleLine(String value) {
		if (value == null) {
			return "";
		}

		return value.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]+", " ").trim();
	}

	private String safeResultUrl(String value) {

		if (value == null || value.isBlank()) {
			return "[invalid URL omitted]";
		}

		try {
			if (value.chars().anyMatch(Character::isWhitespace) || value.chars().anyMatch(Character::isISOControl)) {
				return "[invalid URL omitted]";
			}

			URI uri = URI.create(value.trim());

			String scheme = uri.getScheme();

			if (uri.getHost() == null || uri.getUserInfo() != null || scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {

				return "[invalid URL omitted]";
			}

			return uri.toString();

		} catch (IllegalArgumentException exception) {
			return "[invalid URL omitted]";
		}
	}

	private String formatResponse(SearchResponse response) {

		StringBuilder output = new StringBuilder();

		output.append("Search engine: ").append(singleLine(response.engine())).append('\n');

		output.append("Query: ").append(singleLine(response.query())).append('\n');

		output.append("Results: ").append(response.results().size()).append("\n\n");

		if (response.isEmpty()) {

			output.append("No search results passed the relevance checks. ").append("Do not answer from an unrelated result. ");

			if (SearchQueryNormalizer.isBirthDateQuery(response.query())) {

				output.append("For this birth-date query, search-result metadata " + "did not provide a sufficiently relevant candidate. ");
			}

			output.append("If the search budget permits, try one meaningfully " + "different query or search engine. Otherwise, state " + "that verification could not be completed.");

			return output.toString();
		}

		int index = 1;

		for (SearchResult result : response.results()) {

			output.append(index++).append(". ").append(singleLine(result.title())).append('\n');

			output.append("URL: ").append(safeResultUrl(result.url())).append('\n');

			String snippet = singleLine(result.snippet());

			if (!snippet.isBlank()) {
				output.append("Snippet: ").append(snippet).append('\n');
			}

			output.append('\n');
		}

		return output.toString().trim();
	}
}