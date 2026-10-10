package com.java.ai.cli.search;

import java.util.Objects;

public record SearchResult(String title, String url, String snippet) {

	public SearchResult {
		Objects.requireNonNull(title, "title must not be null");
		Objects.requireNonNull(url, "url must not be null");
		Objects.requireNonNull(snippet, "snippet must not be null");
		if (title.isBlank()) {
			throw new IllegalArgumentException("title must not be blank");
		}

		if (url.isBlank()) {
			throw new IllegalArgumentException("url must not be blank");
		}
	}
}