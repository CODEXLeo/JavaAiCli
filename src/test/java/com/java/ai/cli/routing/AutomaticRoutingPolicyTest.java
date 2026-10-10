package com.java.ai.cli.routing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

class AutomaticRoutingPolicyTest {

	private static final List<String> MODELS = List.of(ModelPolicy.OLLAMA_LOCAL, ModelPolicy.OLLAMA_CLOUD, ModelPolicy.OPENAI);
	private static final List<String> ENGINES = List.of(SearchPolicy.GOOGLE, SearchPolicy.BING, SearchPolicy.SEARXNG);

	@Test
	void explicitLocalOrOfflineRequestShouldPreferLocalModel() {
		assertEquals(ModelPolicy.OLLAMA_LOCAL, AutomaticRoutingPolicy.selectModel("Please keep this local and offline", "openai", MODELS));
	}

	@Test
	void complexCodingRequestShouldPreferOpenAi() {
		assertEquals(ModelPolicy.OPENAI, AutomaticRoutingPolicy.selectModel("Debug this stack trace and design a production-ready fix", "ollama-local", MODELS));
	}

	@Test
	void shortSimpleRequestShouldPreferLocalModel() {
		assertEquals(ModelPolicy.OLLAMA_LOCAL, AutomaticRoutingPolicy.selectModel("Hello", "openai", MODELS));
	}

	@Test
	void unclassifiedRequestShouldKeepConfiguredDefault() {
		assertEquals(ModelPolicy.OLLAMA_CLOUD, AutomaticRoutingPolicy.selectModel("Tell me a story about a dragon in a forest", "ollama-cloud", MODELS));
	}

	@Test
	void currentNewsShouldPreferBing() {
		assertEquals(SearchPolicy.BING, AutomaticRoutingPolicy.selectSearchEngine("Find the latest news today", "google", ENGINES));
	}

	@Test
	void technicalQueryShouldPreferGoogle() {
		assertEquals(SearchPolicy.GOOGLE, AutomaticRoutingPolicy.selectSearchEngine("Spring Boot API documentation", "bing", ENGINES));
	}

	@Test
	void generalQueryShouldKeepConfiguredDefault() {
		assertEquals(SearchPolicy.SEARXNG, AutomaticRoutingPolicy.selectSearchEngine("Best way to organize a bookshelf", "searxng", ENGINES));
	}

	@Test
	void unavailablePreferredModelShouldFallBackToConfiguredDefault() {

		assertEquals("openai", AutomaticRoutingPolicy.selectModel("Hello", "openai", List.of("openai")));
	}
}