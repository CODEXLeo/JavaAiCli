package com.java.ai.cli.security;

import java.util.Objects;
import java.util.regex.Pattern;

import com.java.ai.cli.security.PrivacyConfig;

public final class PrivacyFilter {

	private static final Pattern PRIVATE_KEY_PATTERN = Pattern.compile("(?s)-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----.*?" + "-----END [A-Z0-9 ]*PRIVATE KEY-----");
	private static final Pattern BEARER_TOKEN_PATTERN = Pattern.compile("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]+");
	private static final Pattern JWT_PATTERN = Pattern.compile("\\beyJ[A-Za-z0-9_-]{5,}\\." + "[A-Za-z0-9_-]{5,}\\." + "[A-Za-z0-9_-]{5,}\\b");
	private static final Pattern SECRET_ASSIGNMENT_PATTERN = Pattern.compile("(?i)\\b(" + "api[_-]?key" + "|access[_-]?token" + "|auth[_-]?token" + "|refresh[_-]?token" + "|token" + "|password" + "|passwd"
			+ "|secret" + "|private[_-]?key" + ")\\b" + "\\s*[:=]\\s*" + "(?:" + "\"[^\"\\r\\n]*\"" + "|'[^'\\r\\n]*'" + "|[^\\s,;]+" + ")");
	private static final Pattern AWS_ACCESS_KEY_PATTERN = Pattern.compile("\\bAKIA[0-9A-Z]{16}\\b");
	private static final Pattern GENERIC_SECRET_PREFIX_PATTERN = Pattern.compile("\\b(?:sk|pk)_[A-Za-z0-9_-]{20,}\\b");
	private final boolean enabled;
	private final String redactionText;

	public PrivacyFilter() {
		this(true, "[REDACTED]");
	}

	public PrivacyFilter(PrivacyConfig configuration) {
		Objects.requireNonNull(configuration, "configuration must not be null");
		this.enabled = configuration.enabled();
		this.redactionText = configuration.redactionText();
	}

	public PrivacyFilter(boolean enabled, String redactionText) {
		Objects.requireNonNull(redactionText, "redactionText must not be null");
		if (redactionText.isBlank()) {
			throw new IllegalArgumentException("redactionText must not be blank");
		}

		this.enabled = enabled;
		this.redactionText = redactionText.trim();
	}

	public boolean enabled() {
		return enabled;
	}

	public String redactionText() {
		return redactionText;
	}

	public String filter(String value) {
		Objects.requireNonNull(value, "value must not be null");
		if (!enabled || value.isEmpty()) {
			return value;
		}
		/*
		 * Bearer authentication headers should preserve their surrounding structure
		 * while replacing only the credential itself.
		 *
		 * Example:
		 *
		 * Authorization: Bearer abc.def.ghi
		 *
		 * becomes:
		 *
		 * Authorization: [REDACTED]
		 */
		if (BEARER_TOKEN_PATTERN.matcher(value).find()) {
			return BEARER_TOKEN_PATTERN.matcher(value).replaceAll(java.util.regex.Matcher.quoteReplacement(redactionText));
		}
		/*
		 * The following forms are treated as sensitive values at the complete message
		 * boundary. This prevents surrounding text from accidentally preserving
		 * information associated with a secret.
		 */
		if (contains(PRIVATE_KEY_PATTERN, value) || contains(JWT_PATTERN, value) || contains(SECRET_ASSIGNMENT_PATTERN, value) || contains(AWS_ACCESS_KEY_PATTERN, value)
				|| contains(GENERIC_SECRET_PREFIX_PATTERN, value)) {
			return redactionText;
		}

		return value;
	}

	public boolean containsSensitiveData(String value) {
		Objects.requireNonNull(value, "value must not be null");
		if (!enabled || value.isEmpty()) {
			return false;
		}

		return contains(PRIVATE_KEY_PATTERN, value) || contains(BEARER_TOKEN_PATTERN, value) || contains(JWT_PATTERN, value) || contains(SECRET_ASSIGNMENT_PATTERN, value)
				|| contains(AWS_ACCESS_KEY_PATTERN, value) || contains(GENERIC_SECRET_PREFIX_PATTERN, value);
	}

	private boolean contains(Pattern pattern, String value) {

		return pattern.matcher(value).find();
	}
}