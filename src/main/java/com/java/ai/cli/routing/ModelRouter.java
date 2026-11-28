
package com.java.ai.cli.routing;

import java.util.List;
import java.util.Objects;

import com.java.ai.cli.config.Configuration;
import com.java.ai.cli.exception.ConfigurationException;
import com.java.ai.cli.model.ChatModel;
import com.java.ai.cli.provider.ollama.OllamaCloudModel;
import com.java.ai.cli.provider.ollama.OllamaLocalModel;
import com.java.ai.cli.provider.openai.OpenAIModel;
import com.java.ai.cli.security.SecretManager;

public final class ModelRouter {

    private final Configuration configuration;
    private final ModelPolicy modelPolicy;
    private final SecretManager secretManager;

    public ModelRouter(Configuration configuration) {
        this.configuration = Objects.requireNonNull(
                configuration,
                "configuration must not be null");

        this.modelPolicy =
                new ModelPolicy(configuration.model());

        this.secretManager =
                new SecretManager(configuration.secret());
    }

    public ChatModel defaultModel() {
        return route(modelPolicy.defaultModel());
    }

    /**
     * Selects a provider for a request using the automatic
     * routing policy.
     *
     * The configured default remains the fallback for
     * unclassified requests.
     */
    public String modelIdForRequest(String input) {
        return AutomaticRoutingPolicy.selectModel(
                input,
                modelPolicy.defaultModel(),
                supportedModels());
    }

    public ChatModel routeForRequest(String input) {
        return route(modelIdForRequest(input));
    }

    public ChatModel route(String modelId) {
        Objects.requireNonNull(
                modelId,
                "modelId must not be null");

        String normalizedModelId =
                ModelPolicy.normalize(modelId);

        return switch (normalizedModelId) {
            case ModelPolicy.OLLAMA_LOCAL ->
                    createOllamaLocalModel();

            case ModelPolicy.OLLAMA_CLOUD ->
                    createOllamaCloudModel();

            case ModelPolicy.OPENAI ->
                    createOpenAIModel();

            default -> throw new ConfigurationException(
                    "Unsupported model provider: "
                            + normalizedModelId);
        };
    }

    public boolean supports(String modelId) {
        return modelPolicy.supports(modelId);
    }

    public List<String> supportedModels() {
        return modelPolicy.supportedModels();
    }

    public String defaultModelId() {
        return modelPolicy.defaultModel();
    }

    private ChatModel createOllamaLocalModel() {
        return new OllamaLocalModel(
                configuration.ollama());
    }

    private ChatModel createOllamaCloudModel() {
        return new OllamaCloudModel(
                configuration.ollamaCloud(),
                secretManager);
    }

    private ChatModel createOpenAIModel() {
        return new OpenAIModel(
                configuration.openai(),
                secretManager);
    }
}
