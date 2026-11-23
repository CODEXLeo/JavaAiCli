package com.java.ai.cli.web;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.WebFetchConfig;

/**
 * Tests the bounded body-reader and decompression limits without external
 * network access.
 */
class WebClientResponseLimitTest {

	@Test
	void acceptsAResponseExactlyAtTheConfiguredByteLimit() throws Exception {
		WebClient client = client(8);
		byte[] body = "12345678".getBytes(StandardCharsets.UTF_8);
		assertArrayEquals(body, readLimited(client, new ByteArrayInputStream(body), 8));
	}

	@Test
	void rejectsAResponseThatExceedsTheConfiguredByteLimit() throws Exception {
		WebClient client = client(8);
		byte[] body = "123456789".getBytes(StandardCharsets.UTF_8);

		IllegalStateException exception = assertThrows(IllegalStateException.class, () -> readLimited(client, new ByteArrayInputStream(body), 8));
		assertTrue(exception.getMessage().contains("maximum allowed size of 8 bytes"));
	}

	@Test
	void rejectsGzipPayloadWhoseDecodedBodyExceedsTheConfiguredLimit() throws Exception {
		WebClient client = client(32);
		byte[] oversizedText = ("oversized decoded response ".repeat(20)).getBytes(StandardCharsets.UTF_8);
		ByteArrayOutputStream compressed = new ByteArrayOutputStream();
		try (GZIPOutputStream gzip = new GZIPOutputStream(compressed)) {
			gzip.write(oversizedText);
		}
		IllegalStateException exception = assertThrows(IllegalStateException.class, () -> decode(client, compressed.toByteArray(), "gzip"));
		assertTrue(exception.getMessage().toLowerCase().contains("exceeds"));
	}

	private static WebClient client(int maximumBytes) {
		return new WebClient(new WebFetchConfig("JavaAiCli-test", 2, maximumBytes, 1000, 0));
	}

	private static byte[] readLimited(WebClient client, InputStream input, int maximumBytes) throws Exception {
		Method method = WebClient.class.getDeclaredMethod("readLimited", InputStream.class, int.class, String.class);
		method.setAccessible(true);
		try {
			return (byte[]) method.invoke(client, input, maximumBytes, "Web response");
		} catch (InvocationTargetException exception) {
			throwCause(exception);
			throw new AssertionError("unreachable");
		}
	}

	private static byte[] decode(WebClient client, byte[] body, String encoding) throws Exception {
		Method method = WebClient.class.getDeclaredMethod("decodeContentEncoding", byte[].class, String.class);
		method.setAccessible(true);
		try {
			return (byte[]) method.invoke(client, body, encoding);
		} catch (InvocationTargetException exception) {
			throwCause(exception);
			throw new AssertionError("unreachable");
		}
	}

	private static void throwCause(InvocationTargetException exception) throws Exception {
		Throwable cause = exception.getCause();
		if (cause instanceof RuntimeException runtimeException) {
			throw runtimeException;
		}
		if (cause instanceof Error error) {
			throw error;
		}
		if (cause instanceof Exception checkedException) {
			throw checkedException;
		}
		throw exception;
	}
}
