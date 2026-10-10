
# Model Routing

The model routing layer is responsible for selecting the ChatModel implementation
used by the agent.

## Architecture

```text
application.properties
        |
        v
Configuration
        |
        v
ModelConfig
        |
        v
ModelPolicy
        |
        v
ModelRouter
        |
        +--------------------+
        |                    |
        v                    v
ollama-local          future providers
        |              /           \
        v             v             v
OllamaLocalModel  OllamaCloud    OpenAI
```

## Automatic routing

`AutomaticRoutingPolicy` makes deterministic decisions from the request text:

- Explicit local/offline/privacy requests prefer `ollama-local`.
- Short/simple requests prefer `ollama-local`.
- Complex coding, debugging, architecture, and research requests prefer `openai`.
- Unclassified requests use the configured default model.
- Search queries about current/recent information prefer Bing; technical/programming queries prefer Google; otherwise the configured default is retained.

`/route auto` enables both automatic model and search selection. `/route manual` disables both and preserves the selected model and configured default search engine.

This is a rule-based policy, so adding Groq and Claude later should involve adding provider IDs and explicit preferences rather than changing the agent loop.
