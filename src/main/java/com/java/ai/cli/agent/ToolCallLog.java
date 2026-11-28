package com.java.ai.cli.agent;

import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.security.PrivacyFilter;
import java.net.URI;
import java.util.Locale;
import java.util.Objects;

/** Short, privacy-filtered descriptions of tool calls and their outcomes for the debug log and page capture. */
public final class ToolCallLog {

	private final PrivacyFilter privacyFilter;

	public ToolCallLog(PrivacyFilter privacyFilter) {
		this.privacyFilter = java.util.Objects.requireNonNull(privacyFilter, "privacyFilter must not be null");
	}

	public static final int MAX_LOG_QUERY_LENGTH = 120;

	public static final int MAX_LOG_PATH_LENGTH = 80;

	/** The URL of a fetch or the query of a search, in full (the debug log shortens it). */
	public String toolTargetForCapture(ToolCall call) {
		try {
			var arguments = JsonParser.parseObject(call.argumentsJson());
			Object value = "web_fetch".equals(call.name()) ? arguments.get("url") : arguments.get("query");
			return value == null ? call.name() : String.valueOf(value);
		} catch (RuntimeException exception) {
			return call.name();
		}
	}

	public String classifyToolOutcome(String toolName, boolean success, String resultCount) {
		if (!success) {
			return "tool_failure";
		}
		if (!"web_search".equals(toolName)) {
			return "success";
		}
		if ("unavailable".equals(resultCount)) {
			return "result_count_unavailable";
		}
		if ("0".equals(resultCount)) {
			return "zero_results";
		}
		return "results_returned";
	}

	/**
	 * Returns a shortened, sanitized description of the tool target. For web_fetch,
	 * query parameters, fragments, credentials, and URL values are excluded from
	 * logs.
	 */
	public String describeToolTarget(ToolCall toolCall) {
		try {
			var arguments = JsonParser.parseObject(toolCall.argumentsJson());
			if ("web_search".equals(toolCall.name())) {
				Object value = arguments.get("query");
				if (!(value instanceof String query) || query.isBlank()) {
					return "query=unavailable";
				}
				String safeQuery = privacyFilter.filter(query).replaceAll("\\s+", " ").trim();
				if (safeQuery.length() > MAX_LOG_QUERY_LENGTH) {
					safeQuery = safeQuery.substring(0, MAX_LOG_QUERY_LENGTH) + "...";
				}
				return "query=\"" + safeQuery + "\"";
			}
			if ("web_fetch".equals(toolCall.name())) {
				Object value = arguments.get("url");
				if (!(value instanceof String url) || url.isBlank()) {
					return "url=unavailable";
				}
				return describeUrlForLog(url);
			}
			if ("web_crawler".equals(toolCall.name())) {
				Object value = arguments.get("startUrl");
				if (!(value instanceof String url) || url.isBlank()) {
					value = arguments.get("url");
				}
				if (value instanceof String url && !url.isBlank()) {
					return describeUrlForLog(url);
				}
			}
			return "n/a";
		} catch (RuntimeException exception) {
			return "unavailable";
		}
	}

	public String describeUrlForLog(String value) {
		try {
			URI uri = URI.create(value.trim());
			String host = uri.getHost();
			if (host == null || host.isBlank()) {
				return "host=unavailable; path=unavailable";
			}
			host = host.toLowerCase(Locale.ROOT);
			// Never include user-info, query, fragment, or the full URL.
			String path = uri.getRawPath();
			if (path == null || path.isBlank()) {
				path = "/";
			}
			path = path.replaceAll("[\\r\n\\t]", "");
			if (path.length() > MAX_LOG_PATH_LENGTH) {
				path = path.substring(0, MAX_LOG_PATH_LENGTH) + "...";
			}
			String safeTarget = privacyFilter.filter(host + path);
			return "hostPath=\"" + safeTarget + "\"";
		} catch (IllegalArgumentException exception) {
			return "hostPath=unavailable";
		}
	}
}
