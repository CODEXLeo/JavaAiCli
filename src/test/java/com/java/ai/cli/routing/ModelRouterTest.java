package com.java.ai.cli.routing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.java.ai.cli.config.Configuration;
import com.java.ai.cli.exception.ConfigurationException;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.provider.ollama.OllamaCloudModel;
import com.java.ai.cli.provider.ollama.OllamaLocalModel;
import com.java.ai.cli.provider.openai.OpenAIModel;

class ModelRouterTest {

	@Test
	void defaultModelShouldResolveFromConfiguration() {
		Configuration configuration = new Configuration();
		ModelRouter modelRouter = new ModelRouter(configuration);
		ChatModel chatModel = modelRouter.defaultModel();
		String configuredProvider = configuration.model().defaultModel();
		assertEquals(configuredModelType(configuredProvider), chatModel.getClass());
		assertEquals(configuredModelName(configuration, configuredProvider), chatModel.info().model());
	}

	@Test
	void ollamaLocalShouldResolveToOllamaLocalModel() {
		Configuration configuration = new Configuration();
		ModelRouter modelRouter = new ModelRouter(configuration);
		ChatModel chatModel = modelRouter.route(ModelPolicy.OLLAMA_LOCAL);
		assertInstanceOf(OllamaLocalModel.class, chatModel);
		assertEquals(configuration.ollama().localModel(), chatModel.info().model());
	}

	@Test
	void openAIShouldResolveToOpenAIModel() {
		Configuration configuration = new Configuration();
		ModelRouter modelRouter = new ModelRouter(configuration);
		ChatModel chatModel = modelRouter.route(ModelPolicy.OPENAI);
		assertInstanceOf(OpenAIModel.class, chatModel);
		assertEquals(configuration.openai().model(), chatModel.info().model());
	}

	@Test
	void ollamaCloudShouldBeSupported() {
		Configuration configuration = new Configuration();
		ModelRouter modelRouter = new ModelRouter(configuration);
		assertTrue(modelRouter.supports(ModelPolicy.OLLAMA_CLOUD));
	}

	@Test
	void supportedModelsShouldContainAllConfiguredProviders() {
		Configuration configuration = new Configuration();
		ModelRouter modelRouter = new ModelRouter(configuration);
		assertEquals(new ModelPolicy(configuration.model()).supportedModels().size(), modelRouter.supportedModels().size());
		assertTrue(modelRouter.supports(ModelPolicy.OLLAMA_LOCAL));
		assertTrue(modelRouter.supports(ModelPolicy.OLLAMA_CLOUD));
		assertTrue(modelRouter.supports(ModelPolicy.OPENAI));
	}

	@Test
	void modelIdentifiersShouldBeCaseInsensitive() {
		Configuration configuration = new Configuration();
		ModelRouter modelRouter = new ModelRouter(configuration);
		ChatModel chatModel = modelRouter.route("OPENAI");
		assertInstanceOf(OpenAIModel.class, chatModel);
		assertEquals(configuration.openai().model(), chatModel.info().model());
	}

	@Test
	void unsupportedModelShouldFail() {
		Configuration configuration = new Configuration();
		ModelRouter modelRouter = new ModelRouter(configuration);
		ConfigurationException exception = assertThrows(ConfigurationException.class, () -> modelRouter.route("unknown-model"));
		assertEquals("Unsupported model provider: unknown-model", exception.getMessage());
	}

	private static String configuredModelName(Configuration configuration, String provider) {
		return switch (ModelPolicy.normalize(provider)) {
		case ModelPolicy.OLLAMA_LOCAL -> configuration.ollama().localModel();
		case ModelPolicy.OLLAMA_CLOUD -> configuration.ollamaCloud().model();
		case ModelPolicy.OPENAI -> configuration.openai().model();
		default -> throw new ConfigurationException("Unsupported model provider: " + provider);
		};
	}

	private static Class<? extends ChatModel> configuredModelType(String provider) {
		return switch (ModelPolicy.normalize(provider)) {
		case ModelPolicy.OLLAMA_LOCAL -> OllamaLocalModel.class;
		case ModelPolicy.OLLAMA_CLOUD -> OllamaCloudModel.class;
		case ModelPolicy.OPENAI -> OpenAIModel.class;
		default -> throw new ConfigurationException("Unsupported model provider: " + provider);
		};
	}
}
