package com.java.ai.cli.web;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;

public final class UrlPolicy {

	private UrlPolicy() {
	}

	public static URI validate(String value) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException("URL must not be blank");
		}

		final URI uri;

		try {
			uri = URI.create(value.trim());
		} catch (IllegalArgumentException exception) {
			throw new IllegalArgumentException("URL is invalid", exception);
		}
		String scheme = uri.getScheme();
		if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
			throw new IllegalArgumentException("Only http and https URLs are allowed");
		}

		if (uri.getUserInfo() != null) {
			throw new IllegalArgumentException("URLs containing user credentials " + "are not allowed");
		}
		String host = uri.getHost();
		if (host == null || host.isBlank()) {
			throw new IllegalArgumentException("URL must contain a valid host");
		}

		validateHost(host);

		return uri;
	}

	public static void validateResolvedAddresses(URI uri) {
		String host = uri.getHost();
		if (host == null || host.isBlank()) {
			throw new IllegalArgumentException("URL must contain a valid host");
		}

		final InetAddress[] addresses;

		try {
			addresses = InetAddress.getAllByName(host);
		} catch (UnknownHostException exception) {
			throw new IllegalArgumentException("Unable to resolve host: " + host, exception);
		}

		if (addresses.length == 0) {
			throw new IllegalArgumentException("Host did not resolve to an address: " + host);
		}
		for (InetAddress address : addresses) {
			if (isBlockedAddress(address)) {
				throw new IllegalArgumentException("Access to private or local " + "network addresses is not " + "allowed: " + host);
			}
		}
	}

	private static void validateHost(String host) {
		String normalized = host.toLowerCase(Locale.ROOT);
		if (normalized.equals("localhost") || normalized.endsWith(".localhost") || normalized.equals("localhost.localdomain")) {
			throw new IllegalArgumentException("Access to localhost is not allowed");
		}

		if (isIpLiteral(normalized)) {

			try {
				InetAddress address = InetAddress.getByName(normalized);
				if (isBlockedAddress(address)) {
					throw new IllegalArgumentException("Access to private or local " + "network addresses is " + "not allowed");
				}

			} catch (UnknownHostException exception) {
				throw new IllegalArgumentException("Invalid IP address", exception);
			}
		}
	}

	private static boolean isIpLiteral(String host) {
		if (host.contains(":")) {
			return true;
		}
		String[] parts = host.split("\\.", -1);
		if (parts.length != 4) {
			return false;
		}

		for (String part : parts) {

			if (part.isEmpty()) {
				return false;
			}

			try {
				int value = Integer.parseInt(part);
				if (value < 0 || value > 255) {
					return false;
				}

			} catch (NumberFormatException exception) {

				return false;
			}
		}

		return true;
	}

	private static boolean isBlockedAddress(InetAddress address) {
		if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isSiteLocalAddress() || address.isMulticastAddress()) {
			return true;
		}
		byte[] bytes = address.getAddress();
		if (bytes.length == 4) {
			return isBlockedIpv4(bytes);
		}

		if (address instanceof Inet6Address) {
			return isBlockedIpv6(bytes);
		}

		return false;
	}

	private static boolean isBlockedIpv4(byte[] bytes) {
		int first = bytes[0] & 0xFF;
		int second = bytes[1] & 0xFF;

		if (first == 10) {
			return true;
		}
		if (first == 172 && second >= 16 && second <= 31) {
			return true;
		}
		if (first == 192 && second == 168) {
			return true;
		}
		if (first == 169 && second == 254) {
			return true;
		}
		if (first == 100 && second >= 64 && second <= 127) {
			return true;
		}

		if (first == 0) {
			return true;
		}

		if (first == 127) {
			return true;
		}

		return false;
	}

	private static boolean isBlockedIpv6(byte[] bytes) {
		if (bytes.length != 16) {
			return false;
		}
		int first = bytes[0] & 0xFF;
		/*
		 * fc00::/7 — IPv6 unique-local addresses.
		 */
		if ((first & 0xFE) == 0xFC) {
			return true;
		}

		/*
		 * fe80::/10 — link-local.
		 */
		if (first == 0xFE && (bytes[1] & 0xC0) == 0x80) {
			return true;
		}

		return false;
	}
}