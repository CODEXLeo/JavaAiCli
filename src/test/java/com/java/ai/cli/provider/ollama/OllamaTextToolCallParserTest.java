package com.java.ai.cli.provider.ollama;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.json.JsonParser;
import com.java.ai.cli.model.ToolCall;
import com.java.ai.cli.model.ToolDefinition;

class OllamaTextToolCallParserTest {

	private static final ToolDefinition WEB_SEARCH = new ToolDefinition("web_search", "Search the web", """
			{
			  "type": "object",
			  "properties": {
			    "query": {
			      "type": "string"
			    },
			    "maxResults": {
			      "type": "integer"
			    }
			  },
			  "required": ["query"],
			  "additionalProperties": false
			}
			""");
	private static final ToolDefinition NESTED_OBJECT_TOOL = new ToolDefinition("inspect_payload", "Inspect a payload", """
			{
			  "type": "object",
			  "properties": {
			    "payload": {
			      "type": "object",
			      "properties": {
			        "type": {
			          "type": "string"
			        },
			        "value": {
			          "type": "string"
			        }
			      },
			      "required": ["type", "value"],
			      "additionalProperties": false
			    }
			  },
			  "required": ["payload"],
			  "additionalProperties": false
			}
			""");

	@Test
	void parsesValidToolCall() {
		String content = """
				{
				  "name": "web_search",
				  "arguments": {
				    "query": "Java 25 release notes",
				    "maxResults": 5
				  }
				}
				""";
		ToolCall result = OllamaTextToolCallParser.parse(content, List.of(WEB_SEARCH));
		assertNotNull(result);
		assertEquals("web_search", result.name());
		assertEquals("Java 25 release notes", JsonParser.parseObject(result.argumentsJson()).get("query"));
		assertEquals(5L, JsonParser.parseObject(result.argumentsJson()).get("maxResults"));
	}

	@Test
	void parsesToolCallInsideJsonCodeFence() {
		String content = """
				```json
				{
				  "name": "web_search",
				  "arguments": {
				    "query": "current date"
				  }
				}
				```
				""";
		ToolCall result = OllamaTextToolCallParser.parse(content, List.of(WEB_SEARCH));
		assertNotNull(result);
		assertEquals("web_search", result.name());
	}

	@Test
	void rejectsUnadvertisedTool() {
		String content = """
				{
				  "name": "delete_files",
				  "arguments": {}
				}
				""";
		assertNull(OllamaTextToolCallParser.parse(content, List.of(WEB_SEARCH)));
	}

	@Test
	void rejectsUndeclaredArgumentWhenAdditionalPropertiesAreFalse() {
		String content = """
				{
				  "name": "web_search",
				  "arguments": {
				    "query": "Java",
				    "unexpected": true
				  }
				}
				""";
		assertNull(OllamaTextToolCallParser.parse(content, List.of(WEB_SEARCH)));
	}

	@Test
	void rejectsMissingRequiredArgument() {
		String content = """
				{
				  "name": "web_search",
				  "arguments": {
				    "maxResults": 5
				  }
				}
				""";
		assertNull(OllamaTextToolCallParser.parse(content, List.of(WEB_SEARCH)));
	}

	@Test
	void rejectsQueryWithWrongType() {
		String content = """
				{
				  "name": "web_search",
				  "arguments": {
				    "query": 123
				  }
				}
				""";
		assertNull(OllamaTextToolCallParser.parse(content, List.of(WEB_SEARCH)));
	}

	@Test
	void rejectsIntegerArgumentWithStringValue() {
		String content = """
				{
				  "name": "web_search",
				  "arguments": {
				    "query": "Java",
				    "maxResults": "5"
				  }
				}
				""";
		assertNull(OllamaTextToolCallParser.parse(content, List.of(WEB_SEARCH)));
	}

	@Test
	void preservesLegitimateNestedObjectWithTypeAndValueKeys() {
		String content = """
				{
				  "name": "inspect_payload",
				  "arguments": {
				    "payload": {
				      "type": "literal",
				      "value": "keep-this-value"
				    }
				  }
				}
				""";
		ToolCall result = OllamaTextToolCallParser.parse(content, List.of(NESTED_OBJECT_TOOL));
		assertNotNull(result);
		assertEquals(JsonParser.parseObject("""
				{"payload":{"type":"literal","value":"keep-this-value"}}
				"""), JsonParser.parseObject(result.argumentsJson()));
	}

	@Test
	void rejectsWrongTypeInsideNestedObject() {
		String content = """
				{
				  "name": "inspect_payload",
				  "arguments": {
				    "payload": {
				      "type": "literal",
				      "value": 42
				    }
				  }
				}
				""";
		assertNull(OllamaTextToolCallParser.parse(content, List.of(NESTED_OBJECT_TOOL)));
	}

	@Test
	void rejectsOrdinaryJsonResponse() {
		String content = """
				{
				  "answer": "Java 25 is available."
				}
				""";
		assertNull(OllamaTextToolCallParser.parse(content, List.of(WEB_SEARCH)));
	}

	@Test
	void rejectsMalformedJson() {
		assertNull(OllamaTextToolCallParser.parse("{ invalid json", List.of(WEB_SEARCH)));
	}

	@Test
	void rejectsNonObjectArguments() {
		String content = """
				{
				  "name": "web_search",
				  "arguments": ["Java"]
				}
				""";
		assertNull(OllamaTextToolCallParser.parse(content, List.of(WEB_SEARCH)));
	}

	@Test
	void parsesFlatToolCallEmittedBySomeModels() {
		String content = """
				{
				  "name": "web_search",
				  "query": "Oracle JDK latest version"
				}
				""";
		ToolCall result = OllamaTextToolCallParser.parse(content, List.of(WEB_SEARCH));
		assertNotNull(result);
		assertEquals("web_search", result.name());
		assertEquals("Oracle JDK latest version", JsonParser.parseObject(result.argumentsJson()).get("query"));
	}
}
