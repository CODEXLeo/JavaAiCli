package com.java.ai.cli.web;

public interface WebPageFetcher {

	WebPage fetchPage(String url, int maxLinks);
}