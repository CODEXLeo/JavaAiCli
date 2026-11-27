package com.java.ai.cli.search;

import com.java.ai.cli.version.VersionProfiles;
import com.java.ai.cli.version.VersionSubject;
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
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.java.ai.cli.config.SearchConfig;
import com.java.ai.cli.exception.SearchException;
import com.java.ai.cli.routing.AutomaticRoutingPolicy;
import com.java.ai.cli.routing.SearchPolicy;
import com.java.ai.cli.search.engine.BingSearchEngine;
import com.java.ai.cli.search.engine.DuckDuckGoSearchEngine;
import com.java.ai.cli.search.engine.GoogleSearchEngine;
import com.java.ai.cli.search.engine.SearXNGSearchEngine;

public final class SearchManager {

	private static final String GOOGLE = "google";
	private static final String BING = "bing";
	private static final String DUCKDUCKGO = "duckduckgo";
	private static final String SEARXNG = "searxng";
	private static final String TAVILY = com.java.ai.cli.search.engine.TavilySearchEngine.NAME;
	private static final String BRAVE = com.java.ai.cli.search.engine.BraveSearchEngine.NAME;
	/** Keyed search APIs, tried before the scraped engines when their key is set. */
	private static final List<String> API_ENGINES = List.of(TAVILY, BRAVE);
	/** Secret names (application.properties: secret.environment.&lt;name&gt;=ENV_VAR). */
	public static final String TAVILY_SECRET = "tavily.api-key";
	public static final String BRAVE_SECRET = "brave-search.api-key";
	private static final Pattern TOKEN_PATTERN = Pattern.compile("[\\p{L}\\p{N}]+");
	private static final Logger LOGGER = Logger.getLogger(SearchManager.class.getName());
	private static final Set<String> STOP_WORDS = Set.of("a", "an", "and", "are", "as", "at", "be", "by", "for", "from", "how", "i", "in", "is", "it", "me", "of", "on", "or", "please", "tell", "that",
			"the", "this", "to", "use", "was", "what", "when", "where", "which", "who", "why", "with", "you", "your", "site", "www", "com", "org", "net", "edu", "gov", "io", "dev", "official",
			"documentation", "docs", "guide", "guides", "current", "currently", "latest", "newest", "recent", "release", "releases", "version", "versions", "stable", "today", "download", "downloads",
			"again", "retry", "redo", "technology", "technologies", "information", "page", "pages", "search", "results", "se", "sure", "find", "out", "deep", "web", "online", "created", "creator",
			"founded", "invented", "developed", "built", "made", "introduced", "whom", "whose", "explain", "describe", "know", "answer", "could", "would", "can", "about");
	private static final Set<String> TRUSTED_DOMAIN_SUFFIXES = Set.of("oracle.com", "openjdk.org", "jdk.java.net", "java.com", "spring.io", "fifa.com", "python.org", "nasa.gov", "gov", "edu");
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
		register(new DuckDuckGoSearchEngine(configuration));
		register(new SearXNGSearchEngine(configuration));
		if (!engines.containsKey(defaultEngine)) {
			throw new SearchException("Configured default search engine is not registered: " + defaultEngine);
		}
	}

	/**
	 * The application's search manager: the scraped engines plus every keyed search
	 * API whose key is present (TAVILY_API_KEY, BRAVE_SEARCH_API_KEY in .env or the
	 * environment). Without keys it behaves exactly like {@link #SearchManager(SearchConfig)}.
	 *
	 * <p>
	 * Why: on 2026-11-24 Google answered with challenge pages and HTTP 429,
	 * DuckDuckGo with HTTP 403, Bing with unrelated pages, and SearXNG only
	 * sometimes, so Spring Boot, Java LTS and FIFA questions failed before any page
	 * was fetched.
	 */
	public SearchManager(SearchConfig configuration, com.java.ai.cli.security.SecretManager secrets) {
		Objects.requireNonNull(configuration, "configuration must not be null");
		Objects.requireNonNull(secrets, "secrets must not be null");
		this.defaultEngine = SearchPolicy.normalize(configuration.defaultEngine());
		this.defaultMaxResults = configuration.maxResults();
		register(new GoogleSearchEngine(configuration));
		register(new BingSearchEngine(configuration));
		register(new DuckDuckGoSearchEngine(configuration));
		register(new SearXNGSearchEngine(configuration));
		secrets.find(TAVILY_SECRET).ifPresent(key -> register(new com.java.ai.cli.search.engine.TavilySearchEngine(configuration, key)));
		secrets.find(BRAVE_SECRET).ifPresent(key -> register(new com.java.ai.cli.search.engine.BraveSearchEngine(configuration, key)));
		if (!engines.containsKey(defaultEngine)) {
			throw new SearchException("Configured default search engine is not registered: " + defaultEngine
					+ (API_ENGINES.contains(defaultEngine) ? " (its API key is not set)" : ""));
		}
	}

	/** Registered keyed search APIs, in the order they are tried ("tavily", "brave"). */
	public List<String> apiEngines() {
		return API_ENGINES.stream().filter(engines::containsKey).toList();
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
			SearchRequest providerRequest = requestWithNormalizedQuery(request);
			SearchResponse response = searchEngine.search(providerRequest);
			if (response == null) {
				throw new SearchException("Search engine returned a null response: " + normalizedEngine);
			}
			if (!normalizedEngine.equals(response.engine())) {
				throw new SearchException("Search engine returned an unexpected engine name: " + response.engine());
			}
			// Keep the user's original query in the public response while sending a
			// typo-normalized query to the provider.
			return new SearchResponse(normalizedEngine, request.query(), response.results());
		} catch (SearchException exception) {
			throw exception;
		} catch (RuntimeException exception) {
			throw new SearchException("Search failed using engine: " + normalizedEngine, exception);
		}
	}

	public SearchResponse searchWithFallback(String query) {
		Objects.requireNonNull(query, "query must not be null");
		return searchAutomaticallyWithFallback(engineForQuery(query), new SearchRequest(query, defaultMaxResults));
	}

	public SearchResponse searchWithFallback(String engine, String query) {
		return searchWithFallback(engine, new SearchRequest(query, defaultMaxResults));
	}

	public SearchResponse searchWithFallback(SearchRequest request) {
		Objects.requireNonNull(request, "request must not be null");
		return searchAutomaticallyWithFallback(engineForQuery(request.query()), request);
	}

	/**
	 * Searches the automatically selected provider first, then tries the other
	 * configured providers if the primary provider fails or returns no relevant
	 * results.
	 *
	 * Only automatically routed searches use this method. The overload that accepts
	 * an explicitly selected engine retains its existing behavior.
	 *
	 * A successful HTTP response is not sufficient: results must also pass the
	 * application's relevance filter.
	 */
	private SearchResponse searchAutomaticallyWithFallback(String primaryEngine, SearchRequest request) {
		Objects.requireNonNull(request, "request must not be null");
		String primary = SearchPolicy.normalize(primaryEngine);
		if (!engines.containsKey(primary)) {
			throw new SearchException("Unknown search engine: " + primary);
		}
		/*
		 * Respect automatic routing by trying its selected provider first. The
		 * remaining providers follow a deterministic order.
		 */
		List<String> order = new ArrayList<>();
		/*
		 * Keyed search APIs go first: they return structured results instead of the
		 * challenge pages the scraped engines now get. Without keys this list is empty
		 * and the order is exactly as before.
		 */
		if (API_ENGINES.contains(primary)) {
			order.add(primary);
		}
		for (String api : apiEngines()) {
			if (!order.contains(api)) {
				order.add(api);
			}
		}
		if (!order.contains(primary)) {
			order.add(primary);
		}
		for (String candidate : List.of(GOOGLE, BING, DUCKDUCKGO, SEARXNG)) {
			if (!engines.containsKey(candidate) || order.contains(candidate)) {
				continue;
			}
			/*
			 * Do not route a failed/irrelevant explicit Bing request to a local SearXNG
			 * instance. Google and DuckDuckGo are the supported fallback providers for
			 * Bing; SearXNG remains available when it is selected directly or when another
			 * routing path explicitly includes it.
			 */
			if (BING.equals(primary) && SEARXNG.equals(candidate)) {
				continue;
			}
			order.add(candidate);
		}
		SearchResponse lastResponse = null;
		SearchException firstFailure = null;
		List<String> diagnostics = new ArrayList<>();
		for (int index = 0; index < order.size(); index++) {
			String engine = order.get(index);
			try {
				/*
				 * The first provider receives the original query. Subsequent providers receive
				 * a fallback query designed for their position in the fallback sequence.
				 */
				SearchResponse rawResponse;
				if (index == 0) {
					rawResponse = search(engine, request);
				} else {
					int fallbackStage = Math.min(index, 3);
					rawResponse = searchFallback(engine, request, fallbackStage);
				}
				SearchResponse evaluated = filterAndRank(rawResponse, request.query());
				if (!evaluated.isEmpty()) {
					LOGGER.info("Automatic search succeeded using " + engine + " with " + evaluated.results().size() + " relevant result(s).");
					return evaluated;
				}
				lastResponse = evaluated;
				String rejectionSummary = logRejectedResults(rawResponse, request.query());
				String diagnostic = engine + " returned no relevant results";
				if (rejectionSummary != null && !rejectionSummary.isBlank()) {
					diagnostic += ": " + rejectionSummary;
				}
				diagnostics.add(diagnostic);
				LOGGER.warning(diagnostic);
			} catch (SearchException exception) {
				if (firstFailure == null) {
					firstFailure = exception;
				}
				String diagnostic = engine + " failed: " + safeMessage(exception);
				diagnostics.add(diagnostic);
				LOGGER.log(Level.WARNING, "Automatic search fallback: " + diagnostic);
			}
		}
		/*
		 * If at least one provider failed and none produced acceptable results, report
		 * the provider failures instead of silently implying that the search succeeded.
		 */
		if (firstFailure != null) {
			throw new SearchException("Automatic search exhausted the configured providers " + "without obtaining usable results: " + String.join("; ", diagnostics), firstFailure);
		}
		/*
		 * Providers responded, but none returned results that passed relevance
		 * filtering. Return an empty response so the calling research workflow can
		 * recognize the absence of usable results.
		 */
		if (lastResponse != null) {
			return lastResponse;
		}
		return new SearchResponse(primary, request.query(), List.of());
	}

	/**
	 * Searches Google first, then Bing, then SearXNG when Google was selected and
	 * earlier engines fail or return no relevant results.
	 *
	 * Explicit Bing and SearXNG searches do not switch engines. Fallback never
	 * changes the configured default engine.
	 */

	/**
	 * Uses the explicitly selected engine first, then falls back to other
	 * configured providers only if it fails or returns no relevant results. This is
	 * intended for tool execution in manual-routing mode: the selected engine
	 * remains primary, but a challenge/interstitial from that provider does not
	 * make web research unusable.
	 */
	public SearchResponse searchWithProviderFallback(String engine, SearchRequest request) {
		Objects.requireNonNull(request, "request must not be null");
		String primaryEngine = SearchPolicy.normalize(engine);
		if (!engines.containsKey(primaryEngine)) {
			throw new SearchException("Unknown search engine: " + primaryEngine);
		}
		return searchAutomaticallyWithFallback(primaryEngine, request);
	}

	public SearchResponse searchWithFallback(String engine, SearchRequest request) {
		Objects.requireNonNull(request, "request must not be null");
		String primaryEngine = SearchPolicy.normalize(engine);
		if (!engines.containsKey(primaryEngine)) {
			throw new SearchException("Unknown search engine: " + primaryEngine);
		}
		/*
		 * Manual mode is strict: the configured/selected provider is authoritative.
		 * Filter its response, but never silently change providers.
		 */
		if (!automaticRoutingEnabled) {
			return filterAndRank(search(primaryEngine, request), request.query());
		}
		// With a keyed search API configured, use the order that tries it first.
		if (!apiEngines().isEmpty()) {
			return searchAutomaticallyWithFallback(primaryEngine, request);
		}
		// Google keeps its established Google -> Bing -> DuckDuckGo fallback path.
		// An automatically selected Bing request can fall back to Google/DDG, but
		// never silently to SearXNG.
		if (!GOOGLE.equals(primaryEngine)) {
			return searchAutomaticallyWithFallback(primaryEngine, request);
		}
		SearchResponse googleResponse = null;
		SearchException googleFailure = null;
		String googleRejectionSummary = "";
		// Stage 1: Google.
		try {
			googleResponse = search(GOOGLE, request);
			SearchResponse evaluatedGoogle = filterAndRank(googleResponse, request.query());
			if (!evaluatedGoogle.isEmpty()) {
				return evaluatedGoogle;
			}
			googleRejectionSummary = logRejectedResults(googleResponse, request.query());
		} catch (SearchException exception) {
			googleFailure = exception;
			LOGGER.log(Level.WARNING, "Google search failed; trying fallback. Reason: " + safeMessage(exception));
		}
		// Stage 2: Bing.
		SearchResponse bingResponse = null;
		SearchResponse evaluatedBing = null;
		SearchException bingFailure = null;
		String bingRejectionSummary = "";
		if (supports(BING)) {
			try {
				bingResponse = searchFallback(BING, request, 1); // bingResponse = search(BING, request);
				evaluatedBing = filterAndRank(bingResponse, request.query());
				if (!evaluatedBing.isEmpty()) {
					return evaluatedBing;
				}
				bingRejectionSummary = logRejectedResults(bingResponse, request.query());
			} catch (SearchException exception) {
				bingFailure = exception;
				LOGGER.log(Level.WARNING, "Bing fallback failed. Reason: " + safeMessage(exception));
			}
		}
		// Stage 3: DuckDuckGo. This does not require local SearXNG.
		SearchResponse duckResponse = null;
		SearchResponse evaluatedDuck = null;
		SearchException duckFailure = null;
		String duckRejectionSummary = "";
		if (supports(DUCKDUCKGO)) {
			try {
				duckResponse = searchFallback(DUCKDUCKGO, request, 2); // duckResponse = search(DUCKDUCKGO, request);
				evaluatedDuck = filterAndRank(duckResponse, request.query());
				if (!evaluatedDuck.isEmpty()) {
					LOGGER.info("DuckDuckGo fallback returned " + evaluatedDuck.results().size() + " relevant result(s).");
					return evaluatedDuck;
				}
				duckRejectionSummary = logRejectedResults(duckResponse, request.query());
			} catch (SearchException exception) {
				duckFailure = exception;
				LOGGER.log(Level.WARNING, "DuckDuckGo fallback failed. Reason: " + safeMessage(exception));
			}
		}
		// Stage 4: SearXNG.
		SearchResponse searxResponse = null;
		SearchResponse evaluatedSearx = null;
		SearchException searxFailure = null;
		String searxRejectionSummary = "";
		if (supports(SEARXNG)) {
			try {
				searxResponse = searchFallback(SEARXNG, request, 3); // searxResponse = search(SEARXNG, request);
				evaluatedSearx = filterAndRank(searxResponse, request.query());
				if (!evaluatedSearx.isEmpty()) {
					LOGGER.info("SearXNG fallback returned " + evaluatedSearx.results().size() + " relevant result(s).");
					return evaluatedSearx;
				}
				searxRejectionSummary = logRejectedResults(searxResponse, request.query());
			} catch (SearchException exception) {
				searxFailure = exception;
				LOGGER.log(Level.WARNING, "SearXNG fallback failed. Reason: " + safeMessage(exception));
			}
		}
		// All fallback attempts are exhausted.
		if (googleFailure != null) {
			String message = "Google search failed: " + safeMessage(googleFailure);
			if (bingFailure != null) {
				message += ". Bing fallback also failed: " + safeMessage(bingFailure);
			} else if (!supports(BING)) {
				message += ". Bing fallback is not configured.";
			} else if (bingResponse != null) {
				message += ". Bing returned " + bingResponse.results().size() + " raw result(s), but none passed relevance filtering.";
			}
			if (!googleRejectionSummary.isBlank()) {
				message += " Google relevance diagnostics: " + googleRejectionSummary + ".";
			}
			if (!bingRejectionSummary.isBlank()) {
				message += " Bing relevance diagnostics: " + bingRejectionSummary + ".";
			}
			if (duckFailure != null) {
				message += ". DuckDuckGo fallback also failed: " + safeMessage(duckFailure);
			} else if (evaluatedDuck != null) {
				message += ". DuckDuckGo returned " + evaluatedDuck.results().size() + " relevant result(s).";
				if (!duckRejectionSummary.isBlank()) {
					message += " DuckDuckGo relevance diagnostics: " + duckRejectionSummary + ".";
				}
			}
			if (searxFailure != null) {
				message += ". SearXNG fallback also failed: " + safeMessage(searxFailure);
			} else if (evaluatedSearx != null) {
				message += ". SearXNG returned " + evaluatedSearx.results().size() + " relevant result(s).";
				if (!searxRejectionSummary.isBlank()) {
					message += " SearXNG relevance diagnostics: " + searxRejectionSummary + ".";
				}
			}
			throw new SearchException(message, googleFailure);
		}
		if (evaluatedSearx != null) {
			return evaluatedSearx;
		}
		if (evaluatedDuck != null) {
			return evaluatedDuck;
		}
		if (evaluatedBing != null) {
			return evaluatedBing;
		}
		if (googleResponse != null) {
			return filterAndRank(googleResponse, request.query());
		}
		return new SearchResponse(GOOGLE, request.query(), List.of());
	}

	/**
	 * Executes a fallback provider with a meaningfully different query while
	 * preserving the user's original query in the public response.
	 *
	 * This is deliberately limited to fallback stages. An explicitly selected
	 * provider still receives the normal query.
	 */
	private SearchResponse searchFallback(String engine, SearchRequest originalRequest, int stage) {
		String fallbackQuery = buildFallbackQuery(originalRequest.query(), stage);
		SearchRequest providerRequest = new SearchRequest(fallbackQuery, originalRequest.maxResults());
		SearchResponse response = search(engine, providerRequest);
		return new SearchResponse(response.engine(), originalRequest.query(), response.results());
	}

	private String buildFallbackQuery(String originalQuery, int stage) {
		String clean = WebSearchDirective.strip(Objects.requireNonNullElse(originalQuery, ""))
				.replaceAll("(?i)\\b(?:please|sure|deep search(?: the)? web|" + "search the web|search again|find out|" + "look up online|exact correct answer|for me)\\b", " ").replaceAll("\\s+", " ")
				.trim();
		String normalized = normalizeText(clean);
		boolean birthDate = SearchQueryNormalizer.isBirthDateQuery(originalQuery);
		boolean currentVersion = isGenericCurrentVersionQuery(originalQuery);
		boolean fifaResult = isFifaWorldCupResultQuery(originalQuery);
		/*
		 * Birth-date queries need the person's identity and a biographical source. Do
		 * not broaden them into generic birthday announcements.
		 */
		if (birthDate) {
			String person = clean.replaceAll("(?i)\\b(?:birthday|birth date|date of birth|" + "when was|when were|born|exact|correct|" + "answer|search web|online|internet)\\b", " ")
					.replaceAll("\\s+", " ").trim();
			if (person.toLowerCase(Locale.ROOT).contains("netaji") && !person.toLowerCase(Locale.ROOT).contains("subhas")) {
				person = "Netaji Subhas Chandra Bose";
			}
			return switch (stage) {
			case 1 -> person + " date of birth biography";
			case 2 -> person + " born date official biography";
			default -> "site:britannica.com/biography " + person + " date of birth";
			};
		}
		/*
		 * Sports-result searches retain the requested tournament and year. The query
		 * does not assume which team won.
		 */
		if (fifaResult) {
			Matcher yearMatcher = Pattern.compile("\\b(?:19|20)\\d{2}\\b").matcher(originalQuery);
			String year = yearMatcher.find() ? yearMatcher.group() : "";
			return switch (stage) {
			case 1 -> ("FIFA World Cup " + year + " final result winner official FIFA").trim();
			case 2 -> ("site:fifa.com FIFA World Cup " + year + " final report champion result").trim();
			default -> ("site:fifa.com/en/tournaments/mens/worldcup " + year + " final report result").trim();
			};
		}
		/*
		 * Current-version queries use topic-specific sources where practical. These are
		 * discovery queries, not proof of the current version.
		 */
		if (currentVersion) {
			if (normalized.contains("java") || normalized.contains("jdk") || normalized.contains("jre")) {
				return switch (stage) {
				case 1 -> "Java JDK latest stable release official release notes";
				case 2 -> "site:jdk.java.net current JDK feature release";
				default -> "site:oracle.com/java/technologies/javase/jdk-relnotes-index.html " + "JDK latest stable release";
				};
			}
			if (normalized.contains("python")) {
				return switch (stage) {
				case 1 -> "Python latest stable release official downloads";
				case 2 -> "site:python.org/downloads latest Python release";
				default -> "site:python.org/downloads " + "Python 3 latest stable release";
				};
			}
			if (normalized.contains("spring boot") || normalized.contains("springboot")) {
				return switch (stage) {
				case 1 -> "Spring Boot latest stable release " + "official release notes";
				case 2 -> "site:repo.maven.apache.org/maven2/" + "org/springframework/boot/spring-boot/" + "maven-metadata.xml";
				default -> "site:spring.io/projects/spring-boot Spring Boot";
				};
			}
			String topic = clean.replaceAll("(?i)\\b(?:latest|current|newest|most recent|" + "as of today|as of now|stable|release|" + "version|edition|build|revision)\\b", " ").replaceAll("\\s+", " ")
					.trim();
			if (isCLanguageTopic(clean)) {
				/*
				 * "C latest stable release official source" is meaningless to a search
				 * engine. Ask for the language standard explicitly, without assuming the
				 * answer.
				 */
				return switch (stage) {
				case 1 -> "C programming language latest ISO standard";
				case 2 -> "ISO/IEC 9899 current C standard WG14";
				default -> "C standard revision history ISO/IEC 9899";
				};
			}
			return switch (stage) {
			case 1 -> topic + " latest stable release official source";
			case 2 -> topic + " official release notes current version";
			default -> topic + " official stable release announcement";
			};
		}
		/*
		 * General queries retain the entity and task while removing instruction-like
		 * filler. Relevance thresholds remain unchanged.
		 */
		String topic = clean
				.replaceAll("(?i)\\b(?:official|documentation|docs|guide|" + "information|page|pages|search|web|online|" + "internet|please|tell|find|out|again|" + "exact|correct|answer)\\b", " ")
				.replaceAll("\\s+", " ").trim();
		if (topic.isBlank()) {
			topic = clean;
		}
		return switch (stage) {
		case 1 -> topic + " official source";
		case 2 -> topic + " primary source";
		default -> topic + " authoritative reference";
		};
	}

	/** Replaces a standalone "C" with "C programming language". */
	static String expandCLanguageTopic(String query) {
		String value = Objects.requireNonNullElse(query, "");
		if (Pattern.compile("(?i)\\bC\\s+(?:programming\\s+)?language\\b").matcher(value).find()) {
			return value;
		}
		return value.replaceFirst("(?<![\\p{L}\\p{N}+#])[Cc](?![\\p{L}\\p{N}+#])", "C programming language");
	}

	private boolean isCLanguageTopic(String clean) {
		String normalized = normalizeText(clean);
		return containsToken(normalized, "c") && !containsToken(normalized, "compiler") && !containsToken(normalized, "gcc") && !containsToken(normalized, "clang") && !normalized.contains("objective");
	}

	private SearchRequest requestWithNormalizedQuery(SearchRequest request) {
		String query = WebSearchDirective.strip(request.query());
		String normalized = query.replaceAll("(?i)\\b(?:sure|please|can you|could you|would you|deep search(?: the)? web|search the web|search again|find out|look up online)\\b", " ")
				.replaceAll("(?i)\\b(?:and then|for me)\\b", " ").replaceAll("\\s+", " ").trim();
			normalized = SearchQueryNormalizer.normalize(normalized);
		// Correct a small, explicit set of common product-name typos. Avoid fuzzy
		// rewriting arbitrary user terms because it can change the topic.
		normalized = normalized.replaceAll("(?i)\\bfifas?\\b", "FIFA");
		normalized = normalized.replaceAll("(?i)\\bfifa['’]s\\b", "FIFA");
		normalized = normalized.replaceAll("(?i)\\bspringboot\\b", "Spring Boot");
		normalized = normalized.replaceAll("(?i)\\bworldcup\\b", "World Cup");
		normalized = normalized.replaceAll("\\s+", " ").trim();
		String canonical = normalizeText(normalized);
		boolean fifaYearResult = containsToken(canonical, "fifa") && Pattern.compile("\\b(?:19|20)\\d{2}\\b").matcher(canonical).find()
				&& Set.of("winner", "winners", "champion", "champions", "won", "result", "results", "final", "score", "scores").stream().anyMatch(token -> containsQueryToken(canonical, token));
		if (fifaYearResult && !canonical.contains("world cup")) {
			normalized = normalized.replaceFirst("(?i)\\bFIFA\\b", "FIFA World Cup");
		}
		/*
		 * Very short C-standard questions are easy for search engines to interpret as
		 * unrelated pages about the letter C or compiler releases. Add stable,
		 * topic-specific terminology without injecting a presumed answer/version.
		 */
		boolean cLanguageStandardQuery = containsToken(canonical, "c") && isGenericCurrentVersionQuery(canonical)
				&& (containsToken(canonical, "standard") || containsToken(canonical, "language") || containsToken(canonical, "version") || containsToken(canonical, "revision"))
				&& !containsToken(canonical, "compiler") && !containsToken(canonical, "gcc") && !containsToken(canonical, "clang") && !containsToken(canonical, "llvm");
		if (cLanguageStandardQuery) {
			/*
			 * Keep the rewrite short. The previous long suffix ("official ISO/IEC 9899
			 * WG14 C programming language standard") made Bing return unrelated pages
			 * (Bengaluru, LinkedIn) and SearXNG return AI announcements.
			 */
			normalized = expandCLanguageTopic(normalized) + " ISO standard";
		}
		return normalized.equals(query) ? request : new SearchRequest(normalized, request.maxResults());
	}

	private SearchResponse filterAndRank(SearchResponse response, String query) {
		Objects.requireNonNull(response, "response must not be null");
		List<String> queryTokens = meaningfulTokens(query);
		if (queryTokens.isEmpty()) {
			return new SearchResponse(response.engine(), response.query(), response.results());
		}
		List<ScoredResult> scored = new ArrayList<>();
		for (SearchResult result : response.results()) {
			double relevance = relevanceScore(result, queryTokens);
			if (!isRelevant(result, queryTokens, relevance, query)) {
				if (LOGGER.isLoggable(Level.FINE)) {
					LOGGER.fine("Search relevance: engine=" + response.engine() + ", relevant=false" + ", score=" + String.format(Locale.ROOT, "%.3f", relevance) + ", title=" + singleLine(result.title())
							+ ", url=" + singleLine(result.url()));
				}
				continue;
			}
			/*
			 * Relevance determines whether a result is eligible. Intent ranking determines
			 * which eligible page should be fetched first.
			 */
			double intentScore = researchIntentScore(query, result);
			scored.add(new ScoredResult(result, relevance + intentScore));
			if (LOGGER.isLoggable(Level.FINE)) {
				LOGGER.fine("Search relevance: engine=" + response.engine() + ", relevant=true" + ", relevance=" + String.format(Locale.ROOT, "%.3f", relevance) + ", intentScore="
						+ String.format(Locale.ROOT, "%.3f", intentScore) + ", title=" + singleLine(result.title()) + ", url=" + singleLine(result.url()));
			}
		}
		scored.sort(Comparator.comparingDouble(ScoredResult::score).reversed().thenComparing(item -> item.result().title(), String.CASE_INSENSITIVE_ORDER));
		List<SearchResult> ranked = scored.stream().map(ScoredResult::result).toList();
		return new SearchResponse(response.engine(), response.query(), ranked);
	}

	private double researchIntentScore(String query, SearchResult result) {
		String normalizedQuery = normalizeText(query);
		String title = normalizeText(Objects.requireNonNullElse(result.title(), ""));
		String url = Objects.requireNonNullElse(result.url(), "").toLowerCase(Locale.ROOT);
		String snippet = normalizeText(Objects.requireNonNullElse(result.snippet(), ""));
		String searchable = title + " " + normalizeText(url) + " " + snippet;
		double score = 0.0;
		boolean birthDateQuery = SearchQueryNormalizer.isBirthDateQuery(query);
		boolean currentVersionQuery = isGenericCurrentVersionQuery(query);
		if (birthDateQuery) {
			/*
			 * Prefer biographies and dedicated person profiles over general announcements,
			 * greetings, institutions, and homepages.
			 */
			if (title.contains("biography") || title.contains("biographical") || title.contains("life of") || title.contains("profile")) {
				score += 0.25;
			}
			if (url.contains("/biography/") || url.contains("/biography") || url.contains("/people/") || url.contains("/person/") || url.contains("/wiki/")) {
				score += 0.20;
			}
			if (url.contains("britannica.com") || url.contains("computerhistory.org") || url.contains("history.com")) {
				score += 0.20;
			}
			if (Pattern.compile("(?i)\\b(?:was born|born on|date of birth|" + "birth date|birthday is)\\b").matcher(searchable).find()) {
				score += 0.35;
			}
			if (Pattern.compile("(?i)\\b(?:jayanti|parakram diwas|" + "celebration|greeting|tribute)\\b").matcher(title).find()) {
				score -= 0.15;
			}
			if (url.matches("(?i)^https?://[^/]+/?$")) {
				score -= 0.20;
			}
			if (title.contains("university") || title.contains("admissions") || title.contains("campus")) {
				score -= 0.25;
			}
		}
		if (currentVersionQuery) {
			boolean javaQuery = containsToken(normalizedQuery, "java") || containsToken(normalizedQuery, "jdk") || containsToken(normalizedQuery, "jre");
			boolean pythonQuery = containsToken(normalizedQuery, "python");
			boolean androidQuery = containsToken(normalizedQuery, "android");
			/*
			 * Java: prefer release information over a generic download landing page when
			 * both are available.
			 */
			if (javaQuery) {
				if (url.contains("jdk.java.net")) {
					score += 0.40;
				}
				if (url.contains("release-notes") || url.contains("/releases/")) {
					score += 0.30;
				}
				if (url.contains("/technologies/downloads")) {
					score += 0.05;
				}
				if (url.contains("/archive") || url.contains("early-access") || url.contains("early_access") || url.contains("javadoc")) {
					score -= 0.40;
				}
			}
			/*
			 * Python: its official downloads page is a useful candidate, but the fetched
			 * content must still establish which release is latest.
			 */
			if (pythonQuery) {
				if (url.contains("python.org/downloads")) {
					score += 0.30;
				}
				if (title.contains("latest python") || snippet.contains("latest python") || snippet.contains("latest release")) {
					score += 0.25;
				}
				if (url.contains("/ftp/")) {
					score -= 0.20;
				}
			}
			/*
			 * Android: prefer version-specific documentation over a general Android landing
			 * page or an unrelated news announcement.
			 */
			if (androidQuery) {
				if (url.contains("/about/versions")) {
					score += 0.40;
				}
				if (url.contains("/releases/")) {
					score += 0.25;
				}
				if (title.contains("android ") && Pattern.compile("\\b\\d{1,2}\\b").matcher(title).find()) {
					score += 0.15;
				}
			}
			if (Pattern.compile("(?i)\\b(?:latest|current|stable|" + "release version|current release)\\b").matcher(searchable).find()) {
				score += 0.15;
			}
			if (Pattern.compile("(?i)\\b(?:preview|early access|" + "pre-release|prerelease|nightly|snapshot)\\b").matcher(searchable).find()) {
				score -= 0.35;
			}
			if (url.matches("(?i)^https?://[^/]+/?$")) {
				score -= 0.20;
			}
		}
		return score;
	}

	private double relevanceScore(SearchResult result, List<String> queryTokens) {
		String title = normalizeText(result.title());
		String url = normalizeText(result.url());
		String snippet = normalizeText(result.snippet());
		int matchedTokens = 0;
		double weightedMatches = 0.0;
		for (String token : queryTokens) {
			boolean inTitle = containsQueryToken(title, token) || (token.equals("c") && containsCStandard(title));
			boolean inUrl = containsQueryToken(url, token) || (token.equals("c") && containsCStandard(url));
			boolean inSnippet = containsQueryToken(snippet, token) || (token.equals("c") && containsCStandard(snippet));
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

	private boolean isRelevant(SearchResult result, List<String> queryTokens, double score, String query) {
		if (queryTokens.isEmpty()) {
			return false;
		}
		// Search results are candidates, not proof. Let the fetch stage inspect
		// subject-matching biographies even if their snippets omit the birth date.
		if (SearchQueryNormalizer.isBirthDateQuery(query)) {
			return isBirthDateCandidate(result, query);
		}
		if (isFifaWorldCupResultQuery(query)) {
			return isAuthoritativeFifaResult(result, query);
		}
		if (isCurrentJavaVersionQuery(query)) {
			return !isJavaArchiveResult(result) && isAuthoritativeJavaReleaseResult(result);
		}
		if (isCurrentSpringBootVersionQuery(query)) {
			return isAuthoritativeSpringBootReleaseResult(result);
		}
		if (isCurrentPythonVersionQuery(query)) {
			return isAuthoritativePythonReleaseResult(result);
		}
		if (isGenericCurrentVersionQuery(query)) {
			int topicMatches = matchingTokens(result, queryTokens);
			String searchable = normalizeText(Objects.requireNonNullElse(result.title(), "") + " " + Objects.requireNonNullElse(result.url(), "") + " " + Objects.requireNonNullElse(result.snippet(), ""));
			boolean releaseContext = Pattern.compile("(?i)\\b(?:latest|current|newest|stable|release|released|" + "version|revision|supported|general availability|lts|"
					+ "long term support|ratified|approved|standard|download|" + "downloads|final|standings)\\b").matcher(searchable).find();
			if (topicMatches < 1 || (!releaseContext && score < 0.50)) {
				return false;
			}
			// Official pages are candidates to fetch. The evidence guard—not
			// the short search snippet—decides whether a particular version
			// is actually the latest stable release.
			if (isOfficialVersionCandidate(query, result)) {
				return true;
			}
			if (score < 0.30 || !hasVersionClaimContext(searchable, queryTokens)) {
				return false;
			}
			return queryTokens.size() == 1 || ((double) topicMatches / queryTokens.size()) >= 0.40;
		}
		int matchedTokens = matchingTokens(result, queryTokens);
		double coverage = (double) matchedTokens / queryTokens.size();
		if (matchedTokens == 0 || score < 0.30) {
			return false;
		}
		if (queryTokens.size() <= 2) {
			return coverage >= 0.50;
		}
		return coverage >= 0.40;
	}

	private boolean hasVersionClaimContext(String searchable, List<String> queryTokens) {
		String text = Objects.requireNonNullElse(searchable, "");
		Pattern versionPattern = Pattern.compile("(?i)(?<![\\p{L}\\p{N}])(?:[a-z]{1,20}\\s*)?\\d{1,4}(?:\\.\\d+){0,3}(?![\\p{L}\\p{N}])");
		Pattern currentnessPattern = Pattern.compile("(?i)\\b(?:latest|current|newest|stable|most recent|supported|ratified|approved)\\b");
		Pattern releasePattern = Pattern.compile("(?i)\\b(?:version|release|standard|revision|edition|build|lts|long term support)\\b");
		for (String token : queryTokens) {
			Matcher topicMatcher = Pattern.compile("(?i)(?<![\\p{L}\\p{N}])" + Pattern.quote(token) + "(?![\\p{L}\\p{N}])").matcher(text);
			while (topicMatcher.find()) {
				int from = Math.max(0, topicMatcher.start() - 100);
				int to = Math.min(text.length(), topicMatcher.end() + 140);
				String window = text.substring(from, to);
				Matcher versionMatcher = versionPattern.matcher(window);
				while (versionMatcher.find()) {
					String version = versionMatcher.group().trim();
					if (version.matches("(?:19|20)\\d{2}")) {
						continue;
					}
					if (currentnessPattern.matcher(window).find() && releasePattern.matcher(window).find()) {
						return true;
					}
				}
			}
		}
		// The C language uses standard labels such as C11, C17, and C23.
		if (queryTokens.contains("c") && containsCStandard(text) && currentnessPattern.matcher(text).find() && releasePattern.matcher(text).find()) {
			return true;
		}
		return false;
	}

	private boolean isGenericCurrentVersionQuery(String query) {
		String normalized = normalizeText(Objects.requireNonNullElse(query, ""));
		boolean current = containsToken(normalized, "latest") || containsToken(normalized, "current") || containsToken(normalized, "newest") || normalized.contains("most recent")
				|| normalized.contains("as of today") || normalized.contains("as of now") || containsToken(normalized, "stable");
		boolean versionIntent = containsToken(normalized, "version") || containsToken(normalized, "release") || containsToken(normalized, "edition") || containsToken(normalized, "build")
				|| containsToken(normalized, "revision") || containsToken(normalized, "standard") || containsToken(normalized, "lts") || containsToken(normalized, "os");
		return current && versionIntent;
	}

	private boolean isFifaWorldCupResultQuery(String query) {
		String normalized = normalizeText(Objects.requireNonNullElse(query, ""));
		boolean fifa = containsToken(normalized, "fifa");
		boolean year = Pattern.compile("\\b(?:19|20)\\d{2}\\b").matcher(normalized).find();
		boolean resultIntent = Set.of("winner", "winners", "champion", "champions", "won", "result", "results", "final", "score", "scores").stream()
				.anyMatch(token -> containsQueryToken(normalized, token));
		return fifa && year && resultIntent;
	}

	private boolean isAuthoritativeFifaResult(SearchResult result, String query) {
		String url = Objects.requireNonNullElse(result.url(), "");
		String host = hostOf(url);
		if (host.isBlank() || isSocialMediaHost(host)) {
			return false;
		}
		String searchable = normalizeText(Objects.requireNonNullElse(result.title(), "") + " " + url + " " + Objects.requireNonNullElse(result.snippet(), ""));
		boolean tournamentContext = searchable.contains("world cup") || searchable.contains("worldcup");
		Matcher yearMatcher = Pattern.compile("\\b(?:19|20)\\d{2}\\b").matcher(Objects.requireNonNullElse(query, ""));
		String requestedYear = yearMatcher.find() ? yearMatcher.group() : "";
		boolean requestedYearPresent = !requestedYear.isBlank() && Pattern.compile("\\b" + Pattern.quote(requestedYear) + "\\b").matcher(searchable).find();
		String lowerUrl = url.toLowerCase(Locale.ROOT);
		boolean resultPath = lowerUrl.matches(".*(?:/final(?:/|$)" + "|/final-tournament-standings(?:/|$)" + "|/standings(?:/|$)" + "|/articles/.*(?:final|winner|champion|standings)).*");
		boolean outcomeContext = Set.of("winner", "winners", "champion", "champions", "won", "result", "results", "final", "score", "scores", "standings").stream()
				.anyMatch(token -> containsQueryToken(searchable, token));
		boolean officialFifaDomain = host.equals("fifa.com") || host.endsWith(".fifa.com");
		/*
		 * An official FIFA result page can qualify through explicit tournament and
		 * outcome information, or through a requested-year-specific result path. The
		 * fetched content must still support the eventual answer.
		 */
		if (officialFifaDomain) {
			return (tournamentContext && outcomeContext) || (requestedYearPresent && resultPath);
		}
		/*
		 * Permit a non-social, page-specific source when its title, URL, or snippet
		 * identifies the requested year's World Cup.
		 *
		 * Do not admit generic homepages merely because they belong to a sports
		 * organization. A page-specific candidate is still not proof that the claimed
		 * winner is correct.
		 */
		boolean pageSpecificUrl = !lowerUrl.matches("(?i)^https?://(?:www\\.)?[^/]+/?(?:\\?.*)?$");
		return requestedYearPresent && tournamentContext && pageSpecificUrl;
	}

	/**
	 * The product a query is about, by the same subject rule the answer guard
	 * uses. "spring boot latest version for java 21" is a Spring Boot query, so it
	 * must not be filtered with the Java rules. Search operators are ignored.
	 */
	private static VersionSubject versionSubject(String query) {
		return VersionProfiles.detect(Objects.requireNonNullElse(query, "").replaceAll("(?i)\\bsite:\\S+", " "));
	}

	private boolean isCurrentJavaVersionQuery(String query) {
		String normalized = normalizeText(Objects.requireNonNullElse(query, ""));
		boolean javaTopic = versionSubject(query).is("java");
		boolean current = containsToken(normalized, "latest") || containsToken(normalized, "current") || containsToken(normalized, "newest") || normalized.contains("most recent")
				|| normalized.contains("as of today") || normalized.contains("stable version");
		boolean versionIntent = containsToken(normalized, "version") || containsToken(normalized, "release") || containsToken(normalized, "jdk") || containsToken(normalized, "jre");
		return javaTopic && current && versionIntent;
	}

	private boolean isCurrentSpringBootVersionQuery(String query) {
		String normalized = normalizeText(Objects.requireNonNullElse(query, ""));
		boolean topic = versionSubject(query).is("spring-boot");
		boolean current = containsToken(normalized, "latest") || containsToken(normalized, "current") || containsToken(normalized, "newest") || normalized.contains("most recent")
				|| normalized.contains("as of today") || normalized.contains("stable version");
		boolean versionIntent = containsToken(normalized, "version") || containsToken(normalized, "release");
		return topic && current && versionIntent;
	}

	private boolean isCurrentPythonVersionQuery(String query) {
		String normalized = normalizeText(Objects.requireNonNullElse(query, ""));
		boolean pythonTopic = versionSubject(query).is("python");
		boolean current = containsToken(normalized, "latest") || containsToken(normalized, "current") || containsToken(normalized, "newest") || normalized.contains("most recent")
				|| normalized.contains("as of today") || normalized.contains("stable version");
		boolean versionIntent = containsToken(normalized, "version") || containsToken(normalized, "release");
		return pythonTopic && current && versionIntent;
	}

	private boolean isAuthoritativePythonReleaseResult(SearchResult result) {
		String url = Objects.requireNonNullElse(result.url(), "");
		String host = hostOf(url);
		String path = "";
		try {
			path = Objects.requireNonNullElse(URI.create(url).getPath(), "").toLowerCase(Locale.ROOT);
		} catch (IllegalArgumentException ignored) {
			return false;
		}
		if (!VersionProfiles.require("python").isVersionSource(url) || !path.startsWith("/downloads")) {
			return false;
		}
		String searchable = normalizeText(Objects.requireNonNullElse(result.title(), "") + " " + url + " " + Objects.requireNonNullElse(result.snippet(), ""));
		boolean releaseContext = searchable.contains("download") || searchable.contains("release") || searchable.contains("python 3.");
		return releaseContext;
	}

	private boolean isAuthoritativeSpringBootReleaseResult(SearchResult result) {
		String url = Objects.requireNonNullElse(result.url(), "");
		String host = hostOf(url);
		String lowerUrl = url.toLowerCase(Locale.ROOT);
		String title = normalizeText(Objects.requireNonNullElse(result.title(), ""));
		String snippet = normalizeText(Objects.requireNonNullElse(result.snippet(), ""));
		String searchable = title + " " + normalizeText(url) + " " + snippet;
		if (host.equals("start.spring.io") || host.endsWith(".start.spring.io")) {
			return false;
		}
		boolean mavenReleaseMetadata = host.equals("repo.maven.apache.org") && lowerUrl.contains("/org/springframework/boot/spring-boot/maven-metadata.xml");
		if (mavenReleaseMetadata) {
			return true;
		}
		boolean officialSpring = VersionProfiles.require("spring-boot").isVersionSource(url);
		if (!officialSpring || !searchable.contains("spring boot")) {
			return false;
		}
		if ((host.equals("spring.io") || host.endsWith(".spring.io")) && lowerUrl.matches("^https?://[^/]+/projects/spring-boot/?(?:[#?].*)?$")) {
			// The project page lists every supported line and marks the newest "CURRENT GA".
			return true;
		}
		boolean releaseContext = lowerUrl.contains("/blog/") || lowerUrl.contains("/releases/") || lowerUrl.contains("maven-metadata.xml") || title.contains("release") || title.contains("what s new")
				|| title.contains("highlights") || snippet.contains("latest stable") || snippet.contains("current stable") || snippet.contains("release notes");
		return releaseContext;
	}

	private boolean isWinnerSynonym(String token) {
		return Set.of("winner", "winners", "champion", "champions", "won", "victory", "victories", "championship").contains(token);
	}

	private boolean containsQueryToken(String searchable, String token) {
		if (containsToken(searchable, token)) {
			return true;
		}
		if (isWinnerSynonym(token)) {
			for (String synonym : List.of("winner", "winners", "champion", "champions", "won", "victory", "victories", "championship")) {
				if (containsToken(searchable, synonym)) {
					return true;
				}
			}
		}
		return false;
	}

	private boolean isJavaArchiveResult(SearchResult result) {
		String title = normalizeText(Objects.requireNonNullElse(result.title(), ""));
		String url = normalizeText(Objects.requireNonNullElse(result.url(), ""));
		return title.contains("archive") || url.contains("/archive") || url.contains("archive/");
	}

	/**
	 * A current-Java-version query needs a current release/download page, not
	 * merely any official Java page. Java API documentation and tutorials must not
	 * be mistaken for evidence of the latest JDK release.
	 */
	private boolean isAuthoritativeJavaReleaseResult(SearchResult result) {
		String url = Objects.requireNonNullElse(result.url(), "");
		String host = hostOf(url);
		boolean officialJdkHost = VersionProfiles.require("java").officialHosts().stream().anyMatch(domain -> host.equals(domain) || host.endsWith("." + domain));
		if (!officialJdkHost) {
			return false;
		}
		String title = normalizeText(Objects.requireNonNullElse(result.title(), ""));
		String lowerUrl = url.toLowerCase(Locale.ROOT);
		String normalizedUrl = normalizeText(url);
		String snippet = normalizeText(Objects.requireNonNullElse(result.snippet(), ""));
		String searchable = title + " " + normalizedUrl + " " + snippet;
		boolean apiOrTutorial = lowerUrl.contains("/api/") || lowerUrl.contains("javadoc") || title.contains("api documentation") || title.contains("tutorial");
		if (apiOrTutorial) {
			return false;
		}
		boolean explicitVersionInResult = Pattern.compile("(?i)\\bjdk\\s+\\d{1,2}\\b").matcher(searchable).find();
		boolean oracleReleaseIndex = (host.equals("oracle.com") || host.endsWith(".oracle.com")) && lowerUrl.contains("/jdk-relnotes-index.html");
		boolean jdkFeatureReleasePage = (host.equals("jdk.java.net") || host.endsWith(".jdk.java.net"))
				&& (lowerUrl.matches("(?i).*/\\d{1,2}/?(?:[?#].*)?$") || title.contains("jdk releases") || explicitVersionInResult);
		boolean versionSpecificDownloads = lowerUrl.contains("downloads") && explicitVersionInResult;
		/*
		 * Oracle's Java downloads landing page and the jdk.java.net home page state
		 * which JDK is the current/LTS release, even though their titles and snippets
		 * usually carry no version number. Rejecting them (as before) threw away the
		 * best Bing results and left only a stale local SearXNG index.
		 */
		boolean oracleDownloadsLanding = (host.equals("oracle.com") || host.endsWith(".oracle.com")) && lowerUrl.matches("^https?://[^/]+/java/technologies/downloads/?(?:[#?].*)?$");
		boolean jdkJavaNetHome = (host.equals("jdk.java.net") || host.endsWith(".jdk.java.net")) && lowerUrl.matches("^https?://[^/]+/?(?:[#?].*)?$");
		if (oracleDownloadsLanding || jdkJavaNetHome) {
			return true;
		}
		return lowerUrl.contains("release-notes") || lowerUrl.contains("/releases/") || oracleReleaseIndex || jdkFeatureReleasePage || title.contains("release notes") || title.contains("jdk releases")
				|| explicitVersionInResult || versionSpecificDownloads;
	}

	private int matchingTokens(SearchResult result, List<String> queryTokens) {
		String searchable = normalizeText(result.title() + " " + result.url() + " " + result.snippet());
		int matched = 0;
		for (String token : queryTokens) {
			if (containsToken(searchable, token) || (token.equals("c") && containsCStandard(searchable))) {
				matched++;
			}
		}
		return matched;
	}

	private boolean containsCStandard(String searchable) {
		return Pattern.compile("(?i)\\bc(?:11|17|23|2y)\\b|\\bc\\s+(?:programming\\s+)?language\\b|\\bc\\s+standard\\b|\\b9899\\b|\\bwg14\\b").matcher(searchable).find();
	}

	private List<String> meaningfulTokens(String query) {
		if (query == null || query.isBlank()) {
			return List.of();
		}
		String normalized = SearchQueryNormalizer.normalize(query).toLowerCase(Locale.ROOT);
		/*
		 * Users and small local models often write compound product names without the
		 * space used by official result titles ("springboot" vs "Spring Boot").
		 * Canonicalize the common spelling before tokenization so relevance scoring
		 * compares the same two topic tokens on both sides.
		 */
		normalized = normalized.replaceAll("(?i)\\bspringboot\\b", "spring boot");
		normalized = normalized.replaceAll("(?i)\\bfifas?\\b", "fifa");
		normalized = normalized.replaceAll("(?i)\\bfifa['’]s\\b", "fifa");
		normalized = normalized.replaceAll("(?i)\\bworldcup\\b", "world cup");
		// Search operators and their domains are query syntax, not topic keywords.
		normalized = normalized.replaceAll("(?i)(?:^|\\s)-?site\\s*:\\s*\\S+", " ");
		normalized = normalized.replaceAll("(?i)https?://\\S+", " ");
		normalized = normalized.replaceAll("(?i)\\b(?:[a-z0-9-]+\\.)+(?:com|org|net|edu|gov|io|dev)\\b", " ");
		var matcher = TOKEN_PATTERN.matcher(normalizeText(normalized));
		Set<String> tokens = new LinkedHashSet<>();
		while (matcher.find()) {
			String token = matcher.group();
			boolean yearOnly = token.matches("(?:19|20)\\d{2}");
			boolean singleLetterC = token.equals("c") && isGenericCurrentVersionQuery(query);
			if ((token.length() < 2 && !singleLetterC) || yearOnly || STOP_WORDS.contains(token)) {
				continue;
			}
			tokens.add(token);
		}
		return List.copyOf(tokens);
	}

	/**
	 * Records why raw results were rejected when the relevance filter removes all
	 * of them. The concise summary is included in fallback failures so callers can
	 * distinguish "provider returned no results" from "provider returned results
	 * that did not match the query".
	 *
	 * @return a concise rejection summary, or an empty string when no diagnostics
	 *         are applicable
	 */
	private String logRejectedResults(SearchResponse response, String query) {
		if (response.results().isEmpty()) {
			return "";
		}
		List<String> tokens = meaningfulTokens(query);
		if (tokens.isEmpty()) {
			String summary = "all " + response.results().size() + " raw result(s) were rejected because the query " + "had no meaningful tokens";
			LOGGER.info("Search relevance filter: engine=" + response.engine() + "; " + summary);
			return summary;
		}
		List<String> examples = new ArrayList<>();
		int rejectedCount = 0;
		for (SearchResult result : response.results()) {
			double score = relevanceScore(result, tokens);
			boolean relevant = isRelevant(result, tokens, score, query);
			if (relevant) {
				continue;
			}
			rejectedCount++;
			String details = describeRejectedResult(result, tokens, score, query);
			if (examples.size() < 3) {
				examples.add(details);
			}
			if (LOGGER.isLoggable(Level.FINE)) {
				LOGGER.fine("Rejected search result: engine=" + response.engine() + "; " + details);
			}
		}
		if (rejectedCount == 0) {
			return "";
		}
		String summary = "rejected " + rejectedCount + "/" + response.results().size() + " raw result(s); query tokens=" + tokens.size() + "; examples: " + String.join(" | ", examples);
		// This is an important diagnostic event, so make the summary visible
		// at INFO level instead of requiring FINE logging.
		LOGGER.info("Search relevance filter: engine=" + response.engine() + "; " + summary);
		return summary;
	}

	private String describeRejectedResult(SearchResult result, List<String> queryTokens, double score, String query) {
		List<String> matched = new ArrayList<>();
		List<String> missing = new ArrayList<>();
		String searchable = normalizeText(result.title() + " " + result.url() + " " + result.snippet());
		for (String token : queryTokens) {
			if (containsToken(searchable, token)) {
				matched.add(token);
			} else {
				missing.add(token);
			}
		}
		double coverage = (double) matched.size() / queryTokens.size();
		List<String> reasons = new ArrayList<>();
		if (queryTokens.size() == 1) {
			if (matched.size() != 1) {
				reasons.add("query token did not match");
			}
		} else if (coverage < 0.50) {
			reasons.add("token coverage below 50%");
		}
		if (score < 0.30) {
			reasons.add("score below 0.30");
		}
		if (reasons.isEmpty()) {
			/*
			 * Token scoring passed, so an intent-specific source rule rejected it.
			 * Say which one instead of logging an empty reason list.
			 */
			if (SearchQueryNormalizer.isBirthDateQuery(query)) {
				reasons.add("not a biography/reference page for the requested person");
			} else if (isFifaWorldCupResultQuery(query)) {
				reasons.add("not a page about the requested tournament result");
			} else if (isCurrentJavaVersionQuery(query) || isCurrentSpringBootVersionQuery(query) || isCurrentPythonVersionQuery(query)) {
				reasons.add("not an official release/download page for a current-version question");
			} else if (isGenericCurrentVersionQuery(query)) {
				reasons.add("no official release page or explicit current-version statement");
			} else {
				reasons.add("token coverage too low for query length");
			}
		}
		String title = singleLine(result.title());
		if (title.length() > 90) {
			title = title.substring(0, 87) + "...";
		}
		String host = hostOf(result.url());
		return "title=\"" + title + "\", host=" + host + ", score=" + String.format(Locale.ROOT, "%.3f", score) + ", matched=" + matched.size() + "/" + queryTokens.size() + ", missingTokens=" + missing
				+ ", reasons=" + reasons;
	}

	private String hostOf(String value) {
		try {
			String host = URI.create(value).getHost();
			return host == null ? "[invalid-url]" : host.toLowerCase(Locale.ROOT);
		} catch (IllegalArgumentException exception) {
			return "[invalid-url]";
		}
	}

	private String normalizeText(String value) {
		if (value == null) {
			return "";
		}
		String normalized = value.toLowerCase(Locale.ROOT);
		normalized = normalized.replaceAll("(?i)\\bfifas?\\b", "fifa");
		normalized = normalized.replaceAll("(?i)\\bfifa['’]s\\b", "fifa");
		normalized = normalized.replaceAll("(?i)\\bspringboot\\b", "spring boot");
		normalized = normalized.replaceAll("(?i)\\bworldcup\\b", "world cup");
		return normalized.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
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

	private String singleLine(String value) {
		return value == null ? "" : value.replaceAll("[\\r\\n\\t]+", " ").trim();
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

	private boolean isBirthDateCandidate(SearchResult result, String query) {
		String url = Objects.requireNonNullElse(result.url(), "");
		String host = hostOf(url);
		if (isSocialMediaHost(host)) {
			return false;
		}
		String searchable = normalizeText(Objects.requireNonNullElse(result.title(), "") + " " + url + " " + Objects.requireNonNullElse(result.snippet(), ""));
		List<String> names = meaningfulTokens(query).stream().filter(token -> !Set.of("birthday", "birth", "date", "born", "jayanti", "anniversary").contains(token)).toList();
		if (names.isEmpty()) {
			return false;
		}
		if (names.contains("netaji")) {
			/*
			 * "Netaji" alone is not a unique identity. Require the full name rather than
			 * accepting a page about Netaji Subhas Open University or another institution.
			 */
			return containsToken(searchable, "subhas") && containsToken(searchable, "chandra") && containsToken(searchable, "bose");
		}
		return names.stream().allMatch(token -> containsToken(searchable, token));
	}

	private boolean isSocialMediaHost(String host) {
		return host.equals("instagram.com") || host.endsWith(".instagram.com") || host.equals("facebook.com") || host.endsWith(".facebook.com") || host.equals("linkedin.com")
				|| host.endsWith(".linkedin.com") || host.equals("tiktok.com") || host.endsWith(".tiktok.com") || host.equals("x.com") || host.endsWith(".x.com") || host.equals("twitter.com")
				|| host.endsWith(".twitter.com") || host.equals("youtube.com") || host.endsWith(".youtube.com") || host.equals("youtu.be");
	}

	/**
	 * Official pages are fetch candidates even when their snippet shows no
	 * version: a registered product's release/download pages, or for any other
	 * product a page that plausibly belongs to it (own domain, GitHub repository,
	 * package registry).
	 */
	private boolean isOfficialVersionCandidate(String query, SearchResult result) {
		String url = Objects.requireNonNullElse(result.url(), "");
		VersionSubject subject = versionSubject(query);
		if (subject.isKnown()) {
			return subject.profile().isReleasePage(url);
		}
		return VersionProfiles.isPlausiblyOfficial(url, subject);
	}
}