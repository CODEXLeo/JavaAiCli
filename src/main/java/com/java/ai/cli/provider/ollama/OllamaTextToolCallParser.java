package com.java.ai.cli.provider.ollama;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.model.ToolDefinition;

/**
 * Fallback parser for models that emit tool requests as assistant-text JSON
 * instead of Ollama's native structured tool_calls.
 *
 * Supports the schema features used here: types, properties, required,
 * additionalProperties=false, items, enum, length limits and numeric bounds.
 */
final class OllamaTextToolCallParser {

	private static final Set<String> REQUEST_KEYS = Set.of("name", "arguments");

	private OllamaTextToolCallParser() {
	}

	static ToolCall parse(String content, List<ToolDefinition> advertisedTools) {
		Objects.requireNonNull(advertisedTools, "advertisedTools must not be null");
		if (content == null || content.isBlank() || advertisedTools.isEmpty()) {
			return null;
		}
		final Map<String, Object> request;
		try {
			request = JsonParser.parseObject(stripCodeFence(content.trim()));
		} catch (RuntimeException ignored) {
			return null;
		}
		Object nameValue = request.get("name");
		if (!(nameValue instanceof String name) || name.isBlank()) {
			return null;
		}
		ToolDefinition definition = advertisedTools.stream().filter(tool -> tool.name().equals(name)).findFirst().orElse(null);
		if (definition == null) {
			return null;
		}
		final Map<?, ?> rawArguments;
		if (request.containsKey("arguments")) {
			// Standard text-form tool call:
			// {"name":"web_search","arguments":{"query":"..."}}
			if (!request.keySet().equals(REQUEST_KEYS) || !(request.get("arguments") instanceof Map<?, ?> map)) {
				return null;
			}
			rawArguments = map;
		} else {
			// Some models emit arguments at the top level:
			// {"name":"web_search","query":"..."}
			if (request.size() < 2) {
				return null;
			}
			Map<String, Object> flatArguments = new LinkedHashMap<>(request);
			flatArguments.remove("name");
			rawArguments = flatArguments;
		}
		final Map<String, Object> arguments;
		final Map<String, Object> schema;
		try {
			arguments = normalizeObject(rawArguments);
			schema = JsonParser.parseObject(definition.parametersJson());
		} catch (RuntimeException ignored) {
			return null;
		}
		// Never execute a tool call that violates its advertised schema.
		if (!matchesSchema(arguments, schema)) {
			return null;
		}
		return new ToolCall("ollama-text-" + UUID.randomUUID(), name, writeJson(arguments));
	}

	private static boolean matchesSchema(Object value, Map<String, Object> schema) {
		if (!matchesType(value, schema.get("type"))) {
			return false;
		}
		Object enumValue = schema.get("enum");
		if (enumValue instanceof List<?> choices && choices.stream().noneMatch(choice -> jsonEquals(choice, value))) {
			return false;
		}
		if (value instanceof Map<?, ?> object) {
			Object propertiesValue = schema.get("properties");
			Map<?, ?> properties = propertiesValue instanceof Map<?, ?> map ? map : Map.of();
			if (schema.get("required") instanceof List<?> required) {
				for (Object key : required) {
					if (!(key instanceof String stringKey) || !object.containsKey(stringKey)) {
						return false;
					}
				}
			}
			if (Boolean.FALSE.equals(schema.get("additionalProperties"))) {
				for (Object key : object.keySet()) {
					if (!(key instanceof String stringKey) || !properties.containsKey(stringKey)) {
						return false;
					}
				}
			}
			for (Map.Entry<?, ?> entry : object.entrySet()) {
				if (!(entry.getKey() instanceof String key)) {
					return false;
				}
				Object propertySchema = properties.get(key);
				if (propertySchema instanceof Map<?, ?> map) {
					if (!matchesSchema(entry.getValue(), stringKeyMap(map))) {
						return false;
					}
				} else if (Boolean.FALSE.equals(propertySchema)) {
					return false;
				}
			}
		}
		if (value instanceof List<?> array) {
			if (schema.get("items") instanceof Map<?, ?> itemSchema) {
				Map<String, Object> normalizedSchema = stringKeyMap(itemSchema);
				for (Object item : array) {
					if (!matchesSchema(item, normalizedSchema)) {
						return false;
					}
				}
			}
			if (!withinBounds(array.size(), schema.get("minItems"), schema.get("maxItems"))) {
				return false;
			}
		}
		if (value instanceof String string && !withinBounds(string.length(), schema.get("minLength"), schema.get("maxLength"))) {
			return false;
		}
		if (value instanceof Number number && !withinBounds(number, schema.get("minimum"), schema.get("maximum"))) {
			return false;
		}
		return true;
	}

	private static boolean matchesType(Object value, Object typeValue) {
		if (typeValue == null) {
			return true;
		}
		if (typeValue instanceof List<?> types) {
			return types.stream().anyMatch(type -> matchesSingleType(value, type));
		}
		return matchesSingleType(value, typeValue);
	}

	private static boolean matchesSingleType(Object value, Object typeValue) {
		if (!(typeValue instanceof String type)) {
			return false;
		}
		return switch (type) {
		case "object" -> value instanceof Map<?, ?>;
		case "array" -> value instanceof List<?>;
		case "string" -> value instanceof String;
		case "integer" -> value instanceof Number number && isInteger(number);
		case "number" -> value instanceof Number;
		case "boolean" -> value instanceof Boolean;
		case "null" -> value == null;
		default -> false;
		};
	}

	private static boolean isInteger(Number value) {
		try {
			return new BigDecimal(value.toString()).stripTrailingZeros().scale() <= 0;
		} catch (NumberFormatException ignored) {
			return false;
		}
	}

	private static boolean withinBounds(Number value, Object minimum, Object maximum) {
		return meetsBound(value, minimum, true) && meetsBound(value, maximum, false);
	}

	private static boolean meetsBound(Number value, Object boundValue, boolean minimum) {
		if (!(boundValue instanceof Number bound)) {
			return true;
		}
		try {
			int comparison = new BigDecimal(value.toString()).compareTo(new BigDecimal(bound.toString()));
			return minimum ? comparison >= 0 : comparison <= 0;
		} catch (NumberFormatException ignored) {
			return false;
		}
	}

	private static boolean jsonEquals(Object left, Object right) {
		if (left instanceof Number a && right instanceof Number b) {
			try {
				return new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString())) == 0;
			} catch (NumberFormatException ignored) {
				return false;
			}
		}
		return Objects.equals(left, right);
	}

	private static Map<String, Object> stringKeyMap(Map<?, ?> source) {
		Map<String, Object> result = new LinkedHashMap<>();
		for (Map.Entry<?, ?> entry : source.entrySet()) {
			if (!(entry.getKey() instanceof String key)) {
				throw new IllegalArgumentException("JSON object keys must be strings");
			}
			result.put(key, entry.getValue());
		}
		return result;
	}

	private static Map<String, Object> normalizeObject(Map<?, ?> source) {
		Map<String, Object> result = new LinkedHashMap<>();
		for (Map.Entry<?, ?> entry : source.entrySet()) {
			if (!(entry.getKey() instanceof String key)) {
				throw new IllegalArgumentException("Tool argument keys must be strings");
			}
			result.put(key, normalizeValue(entry.getValue()));
		}
		return result;
	}

	private static Object normalizeValue(Object value) {
		if (value instanceof Map<?, ?> map) {
			// Preserve legitimate data objects, including objects with
			// "type" and "value" keys.
			return normalizeObject(map);
		}
		if (value instanceof List<?> list) {
			List<Object> result = new ArrayList<>(list.size());
			for (Object item : list) {
				result.add(normalizeValue(item));
			}
			return result;
		}
		return value;
	}

	private static String writeJson(Object value) {
		StringBuilder out = new StringBuilder();
		appendJson(out, value);
		return out.toString();
	}

	private static void appendJson(StringBuilder out, Object value) {
		if (value == null) {
			out.append("null");
		} else if (value instanceof String string) {
			appendString(out, string);
		} else if (value instanceof Boolean || value instanceof Number) {
			out.append(value);
		} else if (value instanceof Map<?, ?> map) {
			out.append('{');
			boolean first = true;
			for (Map.Entry<?, ?> entry : map.entrySet()) {
				if (!first) {
					out.append(',');
				}
				first = false;
				if (!(entry.getKey() instanceof String key)) {
					throw new IllegalArgumentException("JSON object keys must be strings");
				}
				appendString(out, key);
				out.append(':');
				appendJson(out, entry.getValue());
			}
			out.append('}');
		} else if (value instanceof List<?> list) {
			out.append('[');
			for (int i = 0; i < list.size(); i++) {
				if (i > 0) {
					out.append(',');
				}
				appendJson(out, list.get(i));
			}
			out.append(']');
		} else {
			throw new IllegalArgumentException("Unsupported JSON value type: " + value.getClass().getSimpleName());
		}
	}

	private static void appendString(StringBuilder out, String value) {
		out.append('"');
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			switch (c) {
			case '"' -> out.append("\\\"");
			case '\\' -> out.append("\\\\");
			case '\b' -> out.append("\\b");
			case '\f' -> out.append("\\f");
			case '\n' -> out.append("\\n");
			case '\r' -> out.append("\\r");
			case '\t' -> out.append("\\t");
			default -> {
				if (c < 0x20) {
					out.append(String.format("\\u%04x", (int) c));
				} else {
					out.append(c);
				}
			}
			}
		}
		out.append('"');
	}

	private static String stripCodeFence(String content) {
		if (!content.startsWith("```")) {
			return content;
		}
		int firstNewline = content.indexOf('\n');
		int closingFence = content.lastIndexOf("```");
		if (firstNewline < 0 || closingFence <= firstNewline) {
			return content;
		}
		return content.substring(firstNewline + 1, closingFence).trim();
	}
}
