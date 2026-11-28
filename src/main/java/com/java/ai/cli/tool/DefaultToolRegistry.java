package com.java.ai.cli.tool;

import java.util.Objects;

import com.java.ai.cli.config.Configuration;
import com.java.ai.cli.search.SearchManager;
import com.java.ai.cli.tool.crawler.WebCrawlerTool;
import com.java.ai.cli.tool.search.WebFetchTool;
import com.java.ai.cli.tool.search.WebSearchTool;
import com.java.ai.cli.web.WebClient;

public final class DefaultToolRegistry {

	private DefaultToolRegistry() {
	}

	public static ToolRegistry create() {
		return create(new Configuration());
	}

	public static ToolRegistry create(Configuration configuration) {
		Objects.requireNonNull(configuration, "configuration must not be null");
		SearchManager searchManager = new SearchManager(configuration.search(), new com.java.ai.cli.security.SecretManager(configuration.secret()));
		WebClient webClient = new WebClient(configuration.webFetch());
		return create(searchManager, webClient, configuration);
	}

	public static ToolRegistry create(SearchManager searchManager) {
		Objects.requireNonNull(searchManager, "searchManager must not be null");
		Configuration configuration = new Configuration();
		WebClient webClient = new WebClient(configuration.webFetch());
		return create(searchManager, webClient, configuration);
	}

	public static ToolRegistry create(SearchManager searchManager, WebClient webClient) {
		Objects.requireNonNull(searchManager, "searchManager must not be null");
		Objects.requireNonNull(webClient, "webClient must not be null");
		Configuration configuration = new Configuration();

		return create(searchManager, webClient, configuration);
	}

	private static ToolRegistry create(SearchManager searchManager, WebClient webClient, Configuration configuration) {

		ToolRegistry registry = new ToolRegistry();

		registry.register(new WebSearchTool(searchManager));

		registry.register(new WebFetchTool(webClient));

		registry.register(new WebCrawlerTool(webClient, configuration.webCrawler()));

		return registry;
	}
}