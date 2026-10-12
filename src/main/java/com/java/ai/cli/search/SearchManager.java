package com.java.ai.cli.search;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import com.java.ai.cli.config.SearchConfig;
import com.java.ai.cli.exception.SearchException;
import com.java.ai.cli.routing.AutomaticRoutingPolicy;
import com.java.ai.cli.routing.SearchPolicy;
import com.java.ai.cli.search.engine.BingSearchEngine;
import com.java.ai.cli.search.engine.GoogleSearchEngine;
import com.java.ai.cli.search.engine.SearXNGSearchEngine;

public final class SearchManager {

	private static final String GOOGLE = "google";
	private static final String BING = "bing";
	private static final Pattern TOKEN_PATTERN = Pattern.compile("[\\p{L}\\p{N}]+");
	private static final Set<String> STOP_WORDS = Set.of("a", "an", "and", "are", "as", "at", "be", "by", "for", "from", "how", "i", "in", "is", "it", "me", "of", "on", "or", "please", "tell", "that",
			"the", "this", "to", "use", "was", "what", "when", "where", "which", "who", "why", "with", "you", "your");
	private static final Set<String> TRUSTED_DOMAIN_SUFFIXES = Set.of("oracle.com", "openjdk.org", "java.com", "spring.io", "fifa.com", "nasa.gov", "gov", "edu");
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
			throw new SearchException("Configured default search engine is not registered: " + defaultEngine);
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
	/*
	 * Standard search methods retain their original behavior.
	 */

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
			if (response == null) {
				throw new SearchException("Search engine returned a null response: " + normalizedEngine);
			}
			if (!normalizedEngine.equals(response.engine())) {
				throw new SearchException("Search engine returned an unexpected engine name: " + response.engine());
			}
			return response;
		} catch (SearchException exception) {
			throw exception;
		} catch (RuntimeException exception) {
			throw new SearchException("Search failed using engine: " + normalizedEngine, exception);
		}
	}
	/*
	 * Search methods with fallback and relevance filtering.
	 */

	public SearchResponse searchWithFallback(String query) {
		return searchWithFallback(engineForQuery(query), new SearchRequest(query, defaultMaxResults));
	}

	public SearchResponse searchWithFallback(String engine, String query) {
		return searchWithFallback(engine, new SearchRequest(query, defaultMaxResults));
	}

	public SearchResponse searchWithFallback(SearchRequest request) {
		Objects.requireNonNull(request, "request must not be null");
		return searchWithFallback(engineForQuery(request.query()), request);
	}

	/**
	 * Searches the selected engine, evaluates result relevance, and falls back from
	 * Google to Bing when Google fails or produces no relevant results.
	 *
	 * Explicit Bing and SearXNG searches do not silently switch engines. The
	 * configured default engine is never changed by a fallback.
	 */
	/*
	 * public SearchResponse searchWithFallback(String engine, SearchRequest
	 * request) { Objects.requireNonNull(request, "request must not be null");
	 * String primaryEngine = SearchPolicy.normalize(engine); if
	 * (!engines.containsKey(primaryEngine)) { throw new
	 * SearchException("Unknown search engine: " + primaryEngine); } if
	 * (!GOOGLE.equals(primaryEngine)) { SearchResponse response =
	 * search(primaryEngine, request); return filterAndRank(response,
	 * request.query()); } SearchResponse googleResponse = null; SearchException
	 * googleFailure = null; try { googleResponse = search(GOOGLE, request);
	 * SearchResponse evaluated = filterAndRank(googleResponse, request.query()); if
	 * (!evaluated.isEmpty()) { return evaluated; } } catch (SearchException
	 * exception) { googleFailure = exception; } if (!supports(BING)) { if
	 * (googleFailure != null) { throw googleFailure; } return googleResponse ==
	 * null ? new SearchResponse(GOOGLE, request.query(), List.of()) :
	 * filterAndRank(googleResponse, request.query()); } try { SearchResponse
	 * bingResponse = search(BING, request); SearchResponse evaluated =
	 * filterAndRank(bingResponse, request.query()); if (!evaluated.isEmpty()) {
	 * return evaluated; } if (googleFailure != null) { throw new
	 * SearchException("Google search failed: " + safeMessage(googleFailure) +
	 * ". Bing fallback returned no relevant results."); } return evaluated; } catch
	 * (SearchException bingFailure) { if (isCombinedFallbackFailure(bingFailure)) {
	 * throw bingFailure; } if (googleFailure != null) { throw new
	 * SearchException("Google search failed: " + safeMessage(googleFailure) +
	 * ". Bing fallback also failed: " + safeMessage(bingFailure), bingFailure); }
	 * throw new SearchException("Google returned no relevant search results. " +
	 * "Bing fallback failed: " + safeMessage(bingFailure), bingFailure); } }
	 */
	public SearchResponse searchWithFallback(String engine, SearchRequest request) {
		Objects.requireNonNull(request, "request must not be null");
		String primaryEngine = SearchPolicy.normalize(engine);
		if (!engines.containsKey(primaryEngine)) {
			throw new SearchException("Unknown search engine: " + primaryEngine);
		}
		if (!GOOGLE.equals(primaryEngine)) {
			return filterAndRank(search(primaryEngine, request), request.query());
		}
		SearchResponse googleResponse = null;
		SearchException googleFailure = null;
		try {
			googleResponse = search(GOOGLE, request);
			SearchResponse evaluated = filterAndRank(googleResponse, request.query());
			if (!evaluated.isEmpty()) {
				return evaluated;
			}
		} catch (SearchException exception) {
			googleFailure = exception;
		}
		if (!supports(BING)) {
			if (googleFailure != null) {
				throw googleFailure;
			}
			return googleResponse == null ? new SearchResponse(GOOGLE, request.query(), List.of()) : filterAndRank(googleResponse, request.query());
		}
		final SearchResponse bingResponse;
		try {
			bingResponse = search(BING, request);
		} catch (SearchException bingFailure) {
			if (googleFailure != null) {
				throw new SearchException("Google search failed: " + safeMessage(googleFailure) + ". Bing fallback also failed: " + safeMessage(bingFailure), bingFailure);
			}
			throw new SearchException("Google returned no relevant results. " + "Bing fallback failed: " + safeMessage(bingFailure), bingFailure);
		}
		SearchResponse evaluatedBing = filterAndRank(bingResponse, request.query());
		if (!evaluatedBing.isEmpty()) {
			return evaluatedBing;
		}
		if (googleFailure != null) {
			throw new SearchException("Google search failed: " + safeMessage(googleFailure) + ". Bing fallback returned no relevant results.");
		}
		return evaluatedBing;
	}

	private boolean isCombinedFallbackFailure(SearchException exception) {
		String message = exception.getMessage();
		return message != null && message.startsWith("Google search failed: ");
	}

	/**
	 * Sorts results by relevance and removes results that have too little overlap
	 * with the meaningful query terms.
	 *
	 * The ranking is intentionally deterministic and uses only the query, title,
	 * URL, snippet, and source domain already returned by the engines.
	 */
	private SearchResponse filterAndRank(SearchResponse response, String query) {
		Objects.requireNonNull(response, "response must not be null");
		List<String> queryTokens = meaningfulTokens(query);
		if (queryTokens.isEmpty()) {
			return new SearchResponse(response.engine(), response.query(), response.results());
		}
		List<ScoredResult> scored = new ArrayList<>();
		for (SearchResult result : response.results()) {
			double score = relevanceScore(result, queryTokens);
			if (isRelevant(result, queryTokens, score)) {
				scored.add(new ScoredResult(result, score));
			}
		}
		scored.sort(Comparator.comparingDouble(ScoredResult::score).reversed().thenComparing(item -> item.result().title(), String.CASE_INSENSITIVE_ORDER));
		List<SearchResult> ranked = scored.stream().map(ScoredResult::result).toList();
		return new SearchResponse(response.engine(), response.query(), ranked);
	}

	private double relevanceScore(SearchResult result, List<String> queryTokens) {
		String title = normalizeText(result.title());
		String url = normalizeText(result.url());
		String snippet = normalizeText(result.snippet());
		int matchedTokens = 0;
		double weightedMatches = 0.0;
		for (String token : queryTokens) {
			boolean inTitle = containsToken(title, token);
			boolean inUrl = containsToken(url, token);
			boolean inSnippet = containsToken(snippet, token);
			if (inTitle || inUrl || inSnippet) {
				matchedTokens++;
			}
			if (inTitle) {
				weightedMatches += 3.0;
			} else if (inUrl) {
				weightedMatches += 1.5;
			} else if (inSnippet) {
				weightedMatches += 1.0;
			}
		}
		double coverage = (double) matchedTokens / queryTokens.size();
		double weightedCoverage = weightedMatches / (queryTokens.size() * 3.0);
		double score = (coverage * 0.65) + (weightedCoverage * 0.35);
		if (isTrustedDomain(result.url())) {
			score += 0.05;
		}
		return Math.min(score, 1.0);
	}

	private boolean isRelevant(SearchResult result, List<String> queryTokens, double score) {
		int matchedTokens = 0;
		String searchable = normalizeText(result.title() + " " + result.url() + " " + result.snippet());
		for (String token : queryTokens) {
			if (containsToken(searchable, token)) {
				matchedTokens++;
			}
		}
		double coverage = (double) matchedTokens / queryTokens.size();
		/*
		 * One-word searches are inherently less selective. Multi-word queries require
		 * meaningful overlap rather than a generic result that happens to contain one
		 * common word.
		 */
		if (queryTokens.size() == 1) {
			return matchedTokens == 1 && score >= 0.30;
		}
		return coverage >= 0.30 && score >= 0.30;
	}

	private List<String> meaningfulTokens(String query) {
		var matcher = TOKEN_PATTERN.matcher(normalizeText(query));
		Set<String> tokens = new LinkedHashSet<>();
		while (matcher.find()) {
			String token = matcher.group();
			if (token.length() < 2 || STOP_WORDS.contains(token)) {
				continue;
			}
			tokens.add(token);
		}
		return List.copyOf(tokens);
	}

	private String normalizeText(String value) {
		return value.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
	}

	private boolean containsToken(String text, String token) {
		if (text.isBlank()) {
			return false;
		}
		return Pattern.compile("(?:^|\\s)" + Pattern.quote(token) + "(?:$|\\s)").matcher(text).find();
	}

	private boolean isTrustedDomain(String value) {
		try {
			URI uri = URI.create(value);
			String host = uri.getHost();
			if (host == null) {
				return false;
			}
			String normalizedHost = host.toLowerCase(Locale.ROOT);
			for (String suffix : TRUSTED_DOMAIN_SUFFIXES) {
				if (normalizedHost.equals(suffix) || normalizedHost.endsWith("." + suffix)) {
					return true;
				}
			}

			return false;

		} catch (IllegalArgumentException exception) {
			return false;
		}
	}

	private String safeMessage(RuntimeException exception) {
		String message = exception.getMessage();
		return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
	}

	private record ScoredResult(SearchResult result, double score) {}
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

	public int defaultMaxResults() {
		return defaultMaxResults;
	}

	public boolean automaticRoutingEnabled() {
		return automaticRoutingEnabled;
	}

	public void setAutomaticRoutingEnabled(boolean enabled) {
		this.automaticRoutingEnabled = enabled;
	}

	/**
	 * Returns the selected engine without making a network request.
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