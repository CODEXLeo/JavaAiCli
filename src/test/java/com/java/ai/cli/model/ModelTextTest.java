package com.java.ai.cli.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

/** D-63: the 2026-11-28 17:04 run printed "... on 19 July 2026. citeturn?" */
class ModelTextTest {

	@Test
	void removesHostedWebToolCitationMarkers() {
		assertEquals("Spain won the 2026 FIFA World Cup on 19 July 2026.",
				ModelText.clean("Spain won the 2026 FIFA World Cup on 19 July 2026. citeturn0search0"));
		assertEquals("A. B.", ModelText.clean("A. citeturn0search0turn1view0B."));
		assertEquals("Spain won.", ModelText.clean("Spain won. citeturn0search3"));
	}

	@Test
	void leavesOrdinaryWordsAlone() {
		String text = "That was exciting; cite the source and recite the turn order.";
		assertEquals(text, ModelText.clean(text));
	}

	@Test
	void keepsToolCallsAndDropsPrivateUseCharactersFromChunks() {
		ModelResponse response = new ModelResponse("x citeturn0search0", List.of(new ToolCall("1", "web_search", "{}")));
		ModelResponse cleaned = ModelText.clean(response);
		assertEquals("x", cleaned.content());
		assertEquals(response.toolCalls(), cleaned.toolCalls());
		assertEquals("citeturn0search0", ModelText.cleanChunk("citeturn0search0"));
	}
}
