package com.java.ai.cli.config;

import com.java.ai.cli.security.PrivacyConfig;

import com.java.ai.cli.security.SecretConfig;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import com.java.ai.cli.exception.ConfigurationException;

public final class Configuration {

	private static final String CONFIGURATION_FILE = "application.properties";
	private final Properties properties;

	public Configuration() {
		this.properties = loadProperties();
	}

	public String applicationName() {
		return requiredProperty("application.name");
	}

	public ModelConfig model() {
		return new ModelConfig(requiredProperty("model.default"));
	}

	public OllamaConfig ollama() {
		String contextLength = properties.getProperty("ollama.local.num-ctx");
		int numCtx = 0;
		if (contextLength != null && !contextLength.isBlank()) {
			numCtx = integerProperty("ollama.local.num-ctx");
		}
		return new OllamaConfig(requiredProperty("ollama.local.base-url"), requiredProperty("ollama.local.model"), numCtx);
	}

	public OllamaCloudConfig ollamaCloud() {
		return new OllamaCloudConfig(requiredProperty("ollama.cloud.base-url"), requiredProperty("ollama.cloud.model"));
	}

	public OpenAIConfig openai() {
		return new OpenAIConfig(requiredProperty("openai.base-url"), requiredProperty("openai.model"));
	}

	public SearchConfig search() {
		return new SearchConfig(requiredProperty("search.default"), requiredProperty("search.google.url"), requiredProperty("search.bing.url"), requiredProperty("search.searxng.url"),
				requiredProperty("search.http.user-agent"), integerProperty("search.http.timeout-seconds"), integerProperty("search.max-results"));
	}

	public WebFetchConfig webFetch() {
		String contact = new com.java.ai.cli.security.SecretManager(secret()).find("web-fetch.contact").orElse(null);
		return new WebFetchConfig(requiredProperty("web.fetch.user-agent"), integerProperty("web.fetch.timeout-seconds"), integerProperty("web.fetch.max-response-bytes"),
				integerProperty("web.fetch.max-extracted-characters"), integerProperty("web.fetch.max-redirects"), contact);
	}

	public WebCrawlerConfig webCrawler() {
		return new WebCrawlerConfig(integerProperty("web.crawler.default-max-pages"), integerProperty("web.crawler.max-pages"), integerProperty("web.crawler.max-links-per-page"),
				integerProperty("web.crawler.max-total-characters"));
	}

	public AgentConfig agent() {
		return new AgentConfig(requiredProperty("agent.system-prompt.resource"), toolSetProperty("agent.tools.enabled"));
	}

	public PrivacyConfig privacy() {
		return new PrivacyConfig(booleanProperty("privacy.enabled"), requiredProperty("privacy.redaction-text"));
	}

	public SecretConfig secret() {
		return new SecretConfig(requiredProperty("secret.provider"), prefixedProperties("secret.environment."));
	}

	public String searchDefault() {
		return search().defaultEngine();
	}

	private Properties loadProperties() {

		Properties loadedProperties = new Properties();
		try (InputStream inputStream = Configuration.class.getClassLoader().getResourceAsStream(CONFIGURATION_FILE)) {
			if (inputStream == null) {
				throw new ConfigurationException("Configuration file not found: " + CONFIGURATION_FILE);
			}

			loadedProperties.load(inputStream);
			return loadedProperties;
		} catch (IOException exception) {

			throw new ConfigurationException("Failed to load configuration file: " + CONFIGURATION_FILE, exception);
		}
	}

	private String requiredProperty(String key) {
		String value = properties.getProperty(key);
		if (value == null || value.isBlank()) {

			throw new ConfigurationException("Required configuration property " + "is missing or blank: " + key);
		}
		return value.trim();
	}

	private Set<String> toolSetProperty(String key) {
		String value = requiredProperty(key);
		if ("*".equals(value)) {

			return Set.of();
		}

		LinkedHashSet<String> tools = new LinkedHashSet<>();
		for (String part : value.split(",")) {
			String tool = part.trim();
			if (tool.isBlank()) {
				throw new ConfigurationException("Configuration property contains " + "an empty tool name: " + key);
			}

			tools.add(tool);
		}

		if (tools.isEmpty()) {
			throw new ConfigurationException("Configuration property must contain " + "at least one tool or '*': " + key);
		}
		return Set.copyOf(tools);
	}

	private int integerProperty(String key) {
		String value = requiredProperty(key);
		try {
			return Integer.parseInt(value);

		} catch (NumberFormatException exception) {
			throw new ConfigurationException("Configuration property must be " + "an integer: " + key, exception);
		}
	}

	private boolean booleanProperty(String key) {
		String value = requiredProperty(key);
		if ("true".equalsIgnoreCase(value)) {
			return true;
		}
		if ("false".equalsIgnoreCase(value)) {
			return false;
		}
		throw new ConfigurationException("Configuration property must be " + "true or false: " + key);
	}

	private Map<String, String> prefixedProperties(String prefix) {
		LinkedHashMap<String, String> values = new LinkedHashMap<>();
		for (String propertyName : properties.stringPropertyNames()) {
			if (!propertyName.startsWith(prefix)) {
				continue;
			}
			String name = propertyName.substring(prefix.length()).trim();
			if (name.isBlank()) {
				throw new ConfigurationException("Configuration property contains " + "an empty secret name: " + propertyName);
			}
			String value = properties.getProperty(propertyName);
			if (value == null || value.isBlank()) {
				throw new ConfigurationException("Configuration property is missing " + "or blank: " + propertyName);
			}
			values.put(name, value.trim());
		}
		return Map.copyOf(values);
	}
}