package com.java.ai.cli.search;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Page text that a search API extracted for its result URLs (Tavily's
 * raw_content). Search APIs render pages server-side, so they can read pages
 * whose text is built by JavaScript, which the app's own fetcher cannot.
 *
 * <p>
 * web_fetch uses an entry only for the same URL, and only when its own fetch of
 * that URL came back without readable text. The output then says plainly that
 * the text is the search provider's copy. Bounded and in memory only.
 */
public final class ExtractedPageText {

	public record Entry(String url, String title, String text, String provider) {
	}

	private static final int MAX_ENTRIES = 50;
	private static final int MAX_TEXT_CHARS = 30_000;

	private static final Map<String, ExtractedPageText.Entry> ENTRIES = new LinkedHashMap<>(64, 0.75f, true) {
		private static final long serialVersionUID = 1L;

		@Override
		protected boolean removeEldestEntry(Map.Entry<String, ExtractedPageText.Entry> eldest) {
			return size() > MAX_ENTRIES;
		}
	};

	private ExtractedPageText() {
	}

	public static void put(String url, String title, String text, String provider) {
		if (url == null || text == null || text.isBlank()) {
			return;
		}
		String key = key(url);
		if (key == null) {
			return;
		}
		String trimmed = text.length() > MAX_TEXT_CHARS ? text.substring(0, MAX_TEXT_CHARS) : text;
		synchronized (ENTRIES) {
			ENTRIES.put(key, new Entry(url, Objects.requireNonNullElse(title, ""), trimmed, Objects.requireNonNull(provider, "provider")));
		}
	}

	public static Optional<Entry> find(String url) {
		String key = key(url);
		if (key == null) {
			return Optional.empty();
		}
		synchronized (ENTRIES) {
			return Optional.ofNullable(ENTRIES.get(key));
		}
	}

	/** For tests. */
	public static void clear() {
		synchronized (ENTRIES) {
			ENTRIES.clear();
		}
	}

	/** Scheme and host lower-cased, fragment and trailing slash removed. */
	static String key(String url) {
		try {
			URI uri = URI.create(url.trim());
			if (uri.getHost() == null || uri.getScheme() == null) {
				return null;
			}
			String path = Objects.requireNonNullElse(uri.getRawPath(), "");
			if (path.endsWith("/")) {
				path = path.substring(0, path.length() - 1);
			}
			String query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();
			return uri.getScheme().toLowerCase(Locale.ROOT) + "://" + uri.getHost().toLowerCase(Locale.ROOT) + path + query;
		} catch (RuntimeException exception) {
			return null;
		}
	}
}
