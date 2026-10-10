package com.java.ai.cli.search;

public interface SearchEngine {
	String name();
	SearchResponse search(SearchRequest request);
}
