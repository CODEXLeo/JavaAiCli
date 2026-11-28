package com.java.ai.cli.tool.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.model.ToolResult;
import com.java.ai.cli.web.WebFetchResult;

/** gnu.org, 2026-11-27: the same page fetched twice in 25 seconds; the second got HTTP 429. */
class WebFetchToolRecentPageTest {

	private static final String HISTORY = "https://www.gnu.org/software/emacs/history.html";

	private static ToolResult fetch(WebFetchTool tool, String url) {
		return tool.execute(new ToolCall("f", "web_fetch", "{\"url\":\"" + url + "\"}"));
	}

	private static WebFetchTool tool(AtomicInteger serverCalls, AtomicLong clock) {
		return new WebFetchTool(url -> {
			if (serverCalls.incrementAndGet() > 1) {
				throw new IllegalStateException("Web server returned HTTP 429 for " + url);
			}
			return new WebFetchResult(url, url, 200, "text/html", "GNU Emacs Release History", "Emacs 31.1 released Aug 24, 2026");
		}, clock::get);
	}

	@Test
	void aPageFetchedMinutesAgoIsReusedInsteadOfAskingTheServerAgain() {
		AtomicInteger serverCalls = new AtomicInteger();
		AtomicLong clock = new AtomicLong(1_000_000);
		WebFetchTool tool = tool(serverCalls, clock);
		assertTrue(fetch(tool, HISTORY).success());
		clock.addAndGet(25_000);
		ToolResult again = fetch(tool, HISTORY);
		assertTrue(again.success(), again.toString());
		assertTrue(again.content().contains("Emacs 31.1 released"), again.content());
		assertEquals(1, serverCalls.get());
	}

	@Test
	void anOldCopyIsNotReused() {
		AtomicInteger serverCalls = new AtomicInteger();
		AtomicLong clock = new AtomicLong(1_000_000);
		WebFetchTool tool = tool(serverCalls, clock);
		fetch(tool, HISTORY);
		clock.addAndGet(WebFetchTool.RECENT_PAGE_MILLIS + 1);
		fetch(tool, HISTORY);
		assertEquals(2, serverCalls.get());
	}
}
