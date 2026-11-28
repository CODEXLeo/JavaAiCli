package com.java.ai.cli.tool.crawler;

import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;

import com.java.ai.cli.config.Configuration;
import com.java.ai.cli.config.WebCrawlerConfig;
import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.tool.Tool;
import com.java.ai.cli.model.ToolResult;
import com.java.ai.cli.web.UrlPolicy;
import com.java.ai.cli.web.WebClient;
import com.java.ai.cli.web.WebPage;
import com.java.ai.cli.web.WebPageFetcher;

public final class WebCrawlerTool implements Tool {

	public static final String NAME = "web_crawler";

	private final WebPageFetcher pageFetcher;
	private final WebCrawlerConfig configuration;

	public WebCrawlerTool() {
		this(createDefaultPageFetcher(), new Configuration().webCrawler());
	}

	private static WebClient createDefaultPageFetcher() {
		Configuration configuration = new Configuration();
		return new WebClient(configuration.webFetch());
	}

	public WebCrawlerTool(WebPageFetcher pageFetcher, WebCrawlerConfig configuration) {
		this.pageFetcher = Objects.requireNonNull(pageFetcher, "pageFetcher must not be null");
		this.configuration = Objects.requireNonNull(configuration, "configuration must not be null");
	}

	@Override
	public String name() {
		return NAME;
	}

	@Override
	public String description() {
		return """
				Crawl public web pages starting from a URL and
				collect readable content from pages on the same
				origin. The crawl is breadth-first and bounded by
				the configured page, link, and output limits.
				Local, private, loopback, and link-local network
				addresses are blocked.
				""";
	}

	@Override
	public String parametersJson() {
		return """
				{
				  "type": "object",
				  "properties": {
				    "url": {
				      "type": "string",
				      "description": "The starting HTTP or HTTPS URL for the crawl."
				    },
				    "maxPages": {
				      "type": "integer",
				      "minimum": 1,
				      "description": "Maximum number of pages to crawl. The configured crawler limit still applies."
				    }
				  },
				  "required": [
				    "url"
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
			String url = requiredString(arguments, "url");
			Integer requestedMaxPages = optionalInteger(arguments, "maxPages");
			int maxPages = requestedMaxPages == null ? configuration.defaultMaxPages() : requestedMaxPages;
			if (maxPages > configuration.maxPages()) {
				throw new IllegalArgumentException("Argument 'maxPages' must not exceed " + "the configured crawler limit of " + configuration.maxPages() + ".");
			}
			return ToolResult.success(toolCall.id(), name(), crawl(url, maxPages));
		} catch (RuntimeException exception) {
			return ToolResult.failure(toolCall.id(), name(), safeMessage(exception));
		}
	}

	private String crawl(String startUrl, int maxPages) {
		URI startUri = UrlPolicy.validate(startUrl);
		String normalizedStart = removeFragment(startUri).toString();
		Queue<String> pending = new ArrayDeque<>();
		Set<String> discovered = new HashSet<>();
		List<CrawledPage> pages = new ArrayList<>();
		List<CrawlFailure> failures = new ArrayList<>();
		pending.add(normalizedStart);
		discovered.add(normalizedStart);

		int totalCharacters = 0;
		while (!pending.isEmpty() && pages.size() < maxPages) {
			String currentUrl = pending.remove();
			try {
				WebPage page = pageFetcher.fetchPage(currentUrl, configuration.maxLinksPerPage());
				int remainingCharacters = configuration.maxTotalCharacters() - totalCharacters;
				if (remainingCharacters <= 0) {
					break;
				}
				String pageText = page.text();
				if (pageText.length() > remainingCharacters) {
					pageText = pageText.substring(0, remainingCharacters);
				}
				pages.add(new CrawledPage(page.finalUrl(), page.title(), pageText));
				totalCharacters += pageText.length();
				if (totalCharacters >= configuration.maxTotalCharacters()) {
					break;
				}
				for (String link : page.links()) {
					String normalized = normalizeCrawlLink(link, startUri);
					if (normalized == null) {
						continue;
					}
					if (discovered.add(normalized)) {
						pending.add(normalized);
					}
				}

			} catch (RuntimeException exception) {
				failures.add(new CrawlFailure(currentUrl, safeMessage(exception)));
			}
		}
		return formatResult(startUrl, maxPages, pages, failures, totalCharacters);
	}

	private String normalizeCrawlLink(String link, URI startUri) {
		URI uri;

		try {
			uri = URI.create(link);
		} catch (IllegalArgumentException exception) {

			return null;
		}
		String scheme = uri.getScheme();
		if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
			return null;
		}
		if (uri.getHost() == null || uri.getHost().isBlank()) {
			return null;
		}

		/*
		 * The crawler is intentionally restricted to the same origin as the starting
		 * URL.
		 */
		if (!sameOrigin(uri, startUri)) {
			return null;
		}

		URI normalized;

		try {
			normalized = removeFragment(uri);
		} catch (RuntimeException exception) {

			return null;
		}

		try {
			UrlPolicy.validate(normalized.toString());
		} catch (IllegalArgumentException exception) {

			return null;
		}

		return normalized.toString();
	}

	private boolean sameOrigin(URI first, URI second) {
		if (!first.getScheme().equalsIgnoreCase(second.getScheme())) {
			return false;
		}
		if (!first.getHost().equalsIgnoreCase(second.getHost())) {
			return false;
		}
		return effectivePort(first) == effectivePort(second);
	}

	private int effectivePort(URI uri) {
		if (uri.getPort() != -1) {
			return uri.getPort();
		}
		if ("https".equalsIgnoreCase(uri.getScheme())) {
			return 443;
		}

		return 80;
	}

	private URI removeFragment(URI uri) {
		try {
			return new URI(uri.getScheme(), uri.getUserInfo(), uri.getHost(), uri.getPort(), uri.getPath(), uri.getQuery(), null);
		} catch (Exception exception) {
			throw new IllegalArgumentException("Unable to normalize URL: " + uri, exception);
		}
	}

	private String formatResult(String startUrl, int maxPages, List<CrawledPage> pages, List<CrawlFailure> failures, int totalCharacters) {
		StringBuilder output = new StringBuilder();
		output.append("Crawl start: ").append(startUrl).append('\n');
		output.append("Pages crawled: ").append(pages.size()).append('\n');
		output.append("Pages failed: ").append(failures.size()).append('\n');
		output.append("Page limit: ").append(maxPages).append('\n');
		output.append("Characters: ").append(totalCharacters).append(" / ").append(configuration.maxTotalCharacters()).append('\n');
		if (!pages.isEmpty()) {

			output.append('\n');
			output.append("PAGES\n");
			output.append("-----\n");

			int index = 1;
			for (CrawledPage page : pages) {
				output.append(index++).append(". ");
				if (!page.title().isBlank()) {
					output.append(page.title());
				} else {
					output.append(page.url());
				}

				output.append('\n');
				output.append("URL: ").append(page.url()).append('\n');
				if (!page.text().isBlank()) {
					output.append(page.text()).append('\n');
				}

				output.append('\n');
			}
		}

		if (!failures.isEmpty()) {

			output.append('\n');
			output.append("CRAWL FAILURES\n");
			output.append("--------------\n");
			for (CrawlFailure failure : failures) {
				output.append("- ").append(failure.url()).append(": ").append(failure.message()).append('\n');
			}
		}

		return output.toString().trim();
	}

	private String requiredString(Map<String, Object> arguments, String key) {
		Object value = arguments.get(key);
		if (!(value instanceof String string) || string.isBlank()) {
			throw new IllegalArgumentException("Argument '" + key + "' must be a non-blank string.");
		}

		return string.trim();
	}

	private Integer optionalInteger(Map<String, Object> arguments, String key) {
		Object value = arguments.get(key);
		if (value == null) {
			return null;
		}

		if (!(value instanceof Number number)) {
			throw new IllegalArgumentException("Argument '" + key + "' must be an integer.");
		}
		long longValue = number.longValue();
		if (number.doubleValue() != longValue) {
			throw new IllegalArgumentException("Argument '" + key + "' must be an integer.");
		}

		if (longValue < 1) {
			throw new IllegalArgumentException("Argument '" + key + "' must be at least 1.");
		}
		if (longValue > configuration.maxPages()) {
			throw new IllegalArgumentException("Argument '" + key + "' must not exceed " + "the configured crawler limit of " + configuration.maxPages() + ".");
		}

		return (int) longValue;
	}

	private String safeMessage(RuntimeException exception) {
		String message = exception.getMessage();
		if (message == null || message.isBlank()) {
			return exception.getClass().getSimpleName();
		}

		return message;
	}

	private record CrawledPage(String url, String title, String text) {}

	private record CrawlFailure(String url, String message) {
	}
}