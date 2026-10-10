package com.java.ai.cli.search;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.java.ai.cli.config.SearchConfig;
import com.java.ai.cli.exception.SearchException;
import com.java.ai.cli.routing.AutomaticRoutingPolicy;
import com.java.ai.cli.routing.SearchPolicy;
import com.java.ai.cli.search.engine.BingSearchEngine;
import com.java.ai.cli.search.engine.GoogleSearchEngine;
import com.java.ai.cli.search.engine.SearXNGSearchEngine;

public final class SearchManager {

	private final Map<String, SearchEngine> engines = new LinkedHashMap<>();
	private String defaultEngine;
	private final int defaultMaxResults;
	private boolean automaticRoutingEnabled = true;

	public SearchManager(SearchConfig configuration) {
		Objects.requireNonNull(configuration, "configuration must not be null");
		this.defaultEngine = SearchPolicy.normalize(configuration.defaultEngine());
		this.defaultMaxResults = configuration.maxResults();
		register(new GoogleSearchEngine(configuration));
		register(new BingSearchEngine(configuration));
		register(new SearXNGSearchEngine(configuration));
		if (!engines.containsKey(defaultEngine)) {
			throw new SearchException("Configured default search engine " + "is not registered: " + defaultEngine);
		}
	}

	public SearchManager(Collection<? extends SearchEngine> searchEngines, String defaultEngine, int defaultMaxResults) {
		Objects.requireNonNull(searchEngines, "searchEngines must not be null");
		this.defaultEngine = SearchPolicy.normalize(defaultEngine);
		if (defaultMaxResults < 1 || defaultMaxResults > 20) {
			throw new IllegalArgumentException("defaultMaxResults must be between 1 and 20");
		}
		this.defaultMaxResults = defaultMaxResults;
		for (SearchEngine engine : searchEngines) {
			register(engine);
		}
		if (!engines.containsKey(this.defaultEngine)) {
			throw new SearchException("Default search engine is not registered: " + this.defaultEngine);
		}
	}

	public void register(SearchEngine engine) {
		Objects.requireNonNull(engine, "engine must not be null");
		String name = SearchPolicy.normalize(engine.name());
		if (engines.containsKey(name)) {
			throw new SearchException("Search engine is already registered: " + name);
		}
		engines.put(name, engine);
	}

	public SearchResponse search(String query) {
		return search(engineForQuery(query), new SearchRequest(query, defaultMaxResults));
	}

	public SearchResponse search(String engine, String query) {
		return search(engine, new SearchRequest(query, defaultMaxResults));
	}

	public SearchResponse search(SearchRequest request) {
		Objects.requireNonNull(request, "request must not be null");
		return search(engineForQuery(request.query()), request);
	}

	public SearchResponse search(String engine, SearchRequest request) {
		Objects.requireNonNull(request, "request must not be null");
		String normalizedEngine = SearchPolicy.normalize(engine);
		SearchEngine searchEngine = engines.get(normalizedEngine);
		if (searchEngine == null) {
			throw new SearchException("Unknown search engine: " + normalizedEngine);
		}
		try {

			SearchResponse response = searchEngine.search(request);

			if (!normalizedEngine.equals(response.engine())) {
				throw new SearchException("Search engine returned an unexpected " + "engine name: " + response.engine());
			}

			return response;

		} catch (SearchException exception) {
			throw exception;

		} catch (RuntimeException exception) {
			throw new SearchException("Search failed using engine: " + normalizedEngine, exception);
		}
	}

	/**
	 * Changes the runtime default search engine.
	 *
	 * This affects subsequent searches performed through this manager, including
	 * searches made by the web_search tool.
	 */
	public void setDefaultEngine(String engine) {

		String normalizedEngine = SearchPolicy.normalize(engine);

		if (!engines.containsKey(normalizedEngine)) {
			throw new SearchException("Unknown search engine: " + normalizedEngine);
		}

		this.defaultEngine = normalizedEngine;
	}

	public String defaultEngine() {
		return defaultEngine;
	}

	public boolean automaticRoutingEnabled() {
		return automaticRoutingEnabled;
	}

	public void setAutomaticRoutingEnabled(boolean enabled) {
		this.automaticRoutingEnabled = enabled;
	}

	/**
	 * Returns the engine selected for a query without executing a network request.
	 */
	public String engineForQuery(String query) {

		Objects.requireNonNull(query, "query must not be null");

		if (!automaticRoutingEnabled) {
			return defaultEngine;
		}

		List<String> names = engines.keySet().stream().toList();

		return AutomaticRoutingPolicy.selectSearchEngine(query, defaultEngine, names);
	}

	public List<SearchEngine> engines() {
		return List.copyOf(engines.values());
	}

	public boolean supports(String engine) {

		Objects.requireNonNull(engine, "engine must not be null");

		return engines.containsKey(SearchPolicy.normalize(engine));
	}
}