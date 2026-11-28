package com.java.ai.cli.agent;

import com.java.ai.cli.security.PrivacyFilter;
import com.java.ai.cli.model.ToolResult;
import java.util.Objects;
import java.util.regex.Pattern;

final class ResearchFailureState {

	static final Pattern URL_PATTERN = Pattern.compile("(?i)https?://\\S+");
	static final int MAX_FAILURE_DETAIL_LENGTH = 240;
	final PrivacyFilter privacyFilter;
	String firstFailureDetail;
	boolean duplicateRetryBlocked;
	boolean duplicateRetryExecuted;
	boolean successfulSearchWithResults;
	Integer latestSuccessfulResultCount;

	ResearchFailureState(PrivacyFilter privacyFilter) {
		this.privacyFilter = Objects.requireNonNull(privacyFilter, "privacyFilter must not be null");
	}

	void record(ToolResult result, String resultCount) {
		if (!result.success()) {
			if (firstFailureDetail == null) {
				firstFailureDetail = sanitizeFailureDetail(result.content());
			}
			return;
		}
		if (!"unavailable".equals(resultCount)) {
			try {
				latestSuccessfulResultCount = Integer.parseInt(resultCount);
				if (latestSuccessfulResultCount > 0) {
					successfulSearchWithResults = true;
				}
			} catch (NumberFormatException ignored) {
				// A malformed count is not evidence of usable results.
			}
		}
	}

	void markDuplicateRetryBlocked() {
		duplicateRetryBlocked = true;
	}

	void markRetryExecuted() {
		duplicateRetryExecuted = true;
	}

	String disclosure() {
		if (firstFailureDetail == null || successfulSearchWithResults) {
			return "";
		}
		String resultCount = latestSuccessfulResultCount == null ? "unavailable" : latestSuccessfulResultCount.toString();
		String sourceStatus = latestSuccessfulResultCount != null && latestSuccessfulResultCount == 0 ? "No source URLs were returned."
				: "Source URLs are unavailable because no usable search results were collected.";
		StringBuilder disclosure = new StringBuilder();
		disclosure.append("Research status: The web search could not be completed successfully, " + "so no usable search results were verified.");
		disclosure.append("\nFailure detail: ").append(firstFailureDetail);
		if (duplicateRetryExecuted) {
			disclosure.append("\nRetry status: One retry of the same normalized search target " + "was executed after the initial search failed or returned no usable results.");
		} else if (duplicateRetryBlocked) {
			disclosure.append("\nRetry status: A retry of the same normalized search target was blocked " + "because the permitted retry had already been used or the previous search had not failed.");
		}
		disclosure.append("\nResult count: ").append(resultCount).append(". ").append(sourceStatus);
		return disclosure.toString();
	}

	String logFailureDetail(String detail) {
		return sanitizeFailureDetail(detail);
	}

	String sanitizeFailureDetail(String detail) {
		String safe = privacyFilter.filter(Objects.requireNonNullElse(detail, ""));
		safe = URL_PATTERN.matcher(safe).replaceAll("[URL REDACTED]");
		safe = safe.replaceAll("[\\r\n\\t]+", " ").replaceAll("\\s+", " ").trim();
		if (safe.length() > MAX_FAILURE_DETAIL_LENGTH) {
			safe = safe.substring(0, MAX_FAILURE_DETAIL_LENGTH) + "...";
		}
		return safe.isBlank() ? "The search provider returned an unspecified error." : safe;
	}
}
