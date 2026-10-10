package com.java.ai.cli.json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class JsonParser {

	private final String json;
	private int position;

	private JsonParser(String json) {
		this.json = json;
	}

	public static Object parse(String json) {
		if (json == null) {
			throw new IllegalArgumentException("JSON must not be null");
		}
		JsonParser parser = new JsonParser(json);
		Object value = parser.parseValue();
		parser.skipWhitespace();
		if (parser.position != json.length()) {
			throw parser.error("Unexpected characters after JSON value");
		}
		return value;
	}

	@SuppressWarnings("unchecked")
	public static Map<String, Object> parseObject(String json) {
		Object value = parse(json);
		if (!(value instanceof Map<?, ?> map)) {
			throw new IllegalArgumentException("Expected JSON object");
		}
		return (Map<String, Object>) map;
	}

	private Object parseValue() {
		skipWhitespace();
		if (position >= json.length()) {
			throw error("Unexpected end of JSON");
		}
		char current = json.charAt(position);
		return switch (current) {
		case '{' -> parseObjectValue();
		case '[' -> parseArray();
		case '"' -> parseString();
		case 't' -> parseLiteral("true", Boolean.TRUE);
		case 'f' -> parseLiteral("false", Boolean.FALSE);
		case 'n' -> parseLiteral("null", null);
		default -> {
			if (current == '-' || Character.isDigit(current)) {
				yield parseNumber();
			}
			throw error("Unexpected character: " + current);
		}
		};
	}

	private Map<String, Object> parseObjectValue() {
		expect('{');
		Map<String, Object> object = new LinkedHashMap<>();
		skipWhitespace();
		if (peek('}')) {
			position++;
			return object;
		}
		while (true) {
			skipWhitespace();
			if (!peek('"')) {
				throw error("Expected JSON object key");
			}
			String key = parseString();
			skipWhitespace();
			expect(':');
			Object value = parseValue();
			object.put(key, value);
			skipWhitespace();
			if (peek('}')) {
				position++;
				return object;
			}
			expect(',');
		}
	}

	private List<Object> parseArray() {
		expect('[');
		List<Object> array = new ArrayList<>();
		skipWhitespace();
		if (peek(']')) {
			position++;
			return array;
		}
		while (true) {
			array.add(parseValue());
			skipWhitespace();
			if (peek(']')) {
				position++;
				return array;
			}
			expect(',');
		}
	}

	private String parseString() {
		expect('"');
		StringBuilder result = new StringBuilder();
		while (position < json.length()) {
			char current = json.charAt(position++);
			if (current == '"') {
				return result.toString();
			}
			if (current != '\\') {
				result.append(current);
				continue;
			}
			if (position >= json.length()) {
				throw error("Unterminated escape sequence");
			}
			char escaped = json.charAt(position++);
			switch (escaped) {
			case '"' -> result.append('"');
			case '\\' -> result.append('\\');
			case '/' -> result.append('/');
			case 'b' -> result.append('\b');
			case 'f' -> result.append('\f');
			case 'n' -> result.append('\n');
			case 'r' -> result.append('\r');
			case 't' -> result.append('\t');
			case 'u' -> result.append(parseUnicodeEscape());
			default -> throw error("Invalid escape sequence: \\" + escaped);
			}
		}
		throw error("Unterminated JSON string");
	}

	private char parseUnicodeEscape() {
		if (position + 4 > json.length()) {
			throw error("Incomplete unicode escape");
		}
		String hex = json.substring(position, position + 4);
		position += 4;
		try {
			return (char) Integer.parseInt(hex, 16);
		} catch (NumberFormatException exception) {
			throw error("Invalid unicode escape: " + hex);
		}
	}

	private Object parseNumber() {
		int start = position;
		if (peek('-')) {
			position++;
		}

		if (position >= json.length()) {
			throw error("Invalid number");
		}
		if (peek('0')) {
			position++;
		} else {
			if (!Character.isDigit(json.charAt(position))) {
				throw error("Invalid number");
			}
			while (position < json.length() && Character.isDigit(json.charAt(position))) {
				position++;
			}
		}
		boolean decimal = false;
		if (peek('.')) {
			decimal = true;
			position++;
			if (position >= json.length() || !Character.isDigit(json.charAt(position))) {
				throw error("Invalid decimal number");
			}
			while (position < json.length() && Character.isDigit(json.charAt(position))) {
				position++;
			}
		}
		if (peek('e') || peek('E')) {
			decimal = true;
			position++;
			if (peek('+') || peek('-')) {
				position++;
			}
			if (position >= json.length() || !Character.isDigit(json.charAt(position))) {
				throw error("Invalid exponent");
			}
			while (position < json.length() && Character.isDigit(json.charAt(position))) {
				position++;
			}
		}
		String number = json.substring(start, position);
		try {
			if (decimal) {
				return Double.parseDouble(number);
			}
			return Long.parseLong(number);
		} catch (NumberFormatException exception) {
			throw error("Invalid number: " + number);
		}
	}

	private Object parseLiteral(String literal, Object value) {
		if (!json.startsWith(literal, position)) {
			throw error("Expected: " + literal);
		}
		position += literal.length();
		return value;
	}

	private void skipWhitespace() {
		while (position < json.length() && Character.isWhitespace(json.charAt(position))) {
			position++;
		}
	}

	private boolean peek(char expected) {
		return position < json.length() && json.charAt(position) == expected;
	}

	private void expect(char expected) {
		if (!peek(expected)) {
			throw error("Expected '" + expected + "'");
		}
		position++;
	}

	private IllegalArgumentException error(String message) {

		return new IllegalArgumentException(message + " at position " + position);
	}
}