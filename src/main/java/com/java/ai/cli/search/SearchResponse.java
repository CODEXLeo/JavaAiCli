package com.java.ai.cli.search;

import java.util.List;
import java.util.Objects;

public record SearchResponse(String engine, String query, List<SearchResult> results) {

	public SearchResponse {
		Objects.requireNonNull(engine, "engine must not be null");
		Objects.requireNonNull(query, "query must not be null");
		Objects.requireNonNull(results, "results must not be null");

		results = List.copyOf(results);
	}

	public boolean isEmpty() {
		return results.isEmpty();
	}
}