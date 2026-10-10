package com.java.ai.cli.config;

public record WebCrawlerConfig(int defaultMaxPages, int maxPages, int maxLinksPerPage, int maxTotalCharacters) {

	public WebCrawlerConfig {
		if (defaultMaxPages < 1) {
			throw new IllegalArgumentException("defaultMaxPages must be at least 1");
		}
		if (maxPages < 1) {
			throw new IllegalArgumentException("maxPages must be at least 1");
		}
		if (defaultMaxPages > maxPages) {
			throw new IllegalArgumentException("defaultMaxPages must not exceed maxPages");
		}
		if (maxLinksPerPage < 1) {
			throw new IllegalArgumentException("maxLinksPerPage must be at least 1");
		}

		if (maxTotalCharacters < 1) {
			throw new IllegalArgumentException("maxTotalCharacters must be at least 1");
		}
	}
}