package com.java.ai.cli.web;

import java.util.List;
import java.util.Objects;

public record WebPage(String requestedUrl, String finalUrl, int statusCode, String contentType, String title, String text, List<String> links) {

	public WebPage {

		Objects.requireNonNull(requestedUrl, "requestedUrl must not be null");
		Objects.requireNonNull(finalUrl, "finalUrl must not be null");
		Objects.requireNonNull(contentType, "contentType must not be null");
		Objects.requireNonNull(title, "title must not be null");
		Objects.requireNonNull(text, "text must not be null");
		Objects.requireNonNull(links, "links must not be null");
		if (statusCode < 200 || statusCode >= 300) {
			throw new IllegalArgumentException("statusCode must represent " + "a successful HTTP response");
		}

		links = List.copyOf(links);
	}
}