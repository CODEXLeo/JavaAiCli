package com.java.ai.cli.web;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whether fetched page text is readable at all.
 *
 * <p>
 * Pages built by JavaScript (fifa.com match pages, for example) return HTTP 200
 * with only metadata in their HTML. The app's fetcher does not run JavaScript,
 * so such a page carries no evidence, however relevant its URL looks.
 */
public final class PageText {

	/** Fewer words than this is not a readable page (a cookie banner or meta tags). */
	public static final int MIN_READABLE_WORDS = 40;

	private static final Pattern WORD = Pattern.compile("\\p{L}{2,}");

	private PageText() {
	}

	/** True when the text has fewer than {@link #MIN_READABLE_WORDS} words. */
	public static boolean isUnreadable(String text) {
		if (text == null || text.isBlank()) {
			return true;
		}
		Matcher matcher = WORD.matcher(text);
		int words = 0;
		while (matcher.find()) {
			if (++words >= MIN_READABLE_WORDS) {
				return false;
			}
		}
		return true;
	}

	/** The page text of a web_fetch tool output: everything after the header lines. */
	public static String bodyOfToolOutput(String toolOutput) {
		if (toolOutput == null) {
			return "";
		}
		int blank = toolOutput.indexOf("\n\n");
		return blank < 0 ? "" : toolOutput.substring(blank + 2);
	}
}
