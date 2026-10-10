package com.java.ai.cli.search;

import java.util.Objects;

public record SearchRequest(
		String query,
		int maxResults) {

	public SearchRequest {

		Objects.requireNonNull(
				query,
				"query must not be null");

		query = query.trim();

		if (query.isBlank()) {
			throw new IllegalArgumentException(
					"query must not be blank");
		}

		if (maxResults < 1 || maxResults > 20) {
			throw new IllegalArgumentException(
					"maxResults must be between 1 and 20");
		}
	}
}