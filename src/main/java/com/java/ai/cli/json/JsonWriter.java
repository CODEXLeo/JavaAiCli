package com.java.ai.cli.json;

import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Writes maps, lists, strings, numbers, booleans and null as indented JSON: the
 * counterpart of {@link JsonParser} for files the application saves.
 */
public final class JsonWriter {

	private JsonWriter() {
	}

	public static String write(Object value) {
		StringBuilder out = new StringBuilder();
		write(value, out, 0);
		return out.append('\n').toString();
	}

	private static void write(Object value, StringBuilder out, int depth) {
		switch (value) {
		case null -> out.append("null");
		case String text -> quote(text, out);
		case Boolean flag -> out.append(flag);
		case Number number -> out.append(number);
		case Map<?, ?> map -> {
			if (map.isEmpty()) {
				out.append("{}");
				return;
			}
			out.append("{\n");
			Iterator<? extends Map.Entry<?, ?>> entries = map.entrySet().iterator();
			while (entries.hasNext()) {
				Map.Entry<?, ?> entry = entries.next();
				indent(out, depth + 1);
				quote(String.valueOf(entry.getKey()), out);
				out.append(": ");
				write(entry.getValue(), out, depth + 1);
				out.append(entries.hasNext() ? ",\n" : "\n");
			}
			indent(out, depth);
			out.append('}');
		}
		case List<?> list -> {
			if (list.isEmpty()) {
				out.append("[]");
				return;
			}
			out.append("[\n");
			for (int i = 0; i < list.size(); i++) {
				indent(out, depth + 1);
				write(list.get(i), out, depth + 1);
				out.append(i + 1 < list.size() ? ",\n" : "\n");
			}
			indent(out, depth);
			out.append(']');
		}
		default -> throw new IllegalArgumentException("Cannot write " + value.getClass().getName() + " as JSON");
		}
	}

	private static void indent(StringBuilder out, int depth) {
		out.append("  ".repeat(depth));
	}

	private static void quote(String text, StringBuilder out) {
		out.append('"');
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			switch (c) {
			case '"' -> out.append("\\\"");
			case '\\' -> out.append("\\\\");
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
}
