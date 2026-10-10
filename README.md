# Java AI CLI

A standalone Java-based AI agent CLI.

## Goals

- Local Ollama model support
- Ollama Cloud model support
- OpenAI model support
- Tool calling
- Web search
- Multiple search engines
- Web fetching
- Web crawling
- Model routing
- Privacy and security controls

## Technology

- Java 25
- Maven
- Ollama

## Automatic routing

The CLI starts in automatic routing mode.

- **Model routing:** short/simple prompts prefer `ollama-local`; explicit offline/local/privacy requests prefer `ollama-local`; complex coding, debugging, architecture, and research requests prefer `openai`. If a preferred provider is not configured/supported, the configured default model is used.
- **Search routing:** queries about current events, recent information, or news prefer Bing; technical/programming documentation queries prefer Google; other queries use the configured default search engine.
- The search router selects from registered engines only. It does not assume that a local SearXNG instance is reachable.

Commands:

```text
/route                 Show current routing mode
/route auto            Enable automatic model and search routing
/route manual          Disable automatic routing
/model                 Show the active model
/model openai          Switch the active model
/search                Show the configured default search engine
/search google         Set the default search engine
