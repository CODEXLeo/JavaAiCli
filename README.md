# Java AI CLI

A standalone Java command-line AI agent. It answers questions with a local Ollama model, Ollama Cloud or OpenAI, and for current facts it searches the web, fetches pages and answers only from what those pages say. When the pages do not support an answer, it says so instead of guessing.

## Requirements

- Java 25 and Maven (or the bundled `./mvnw`)
- [Ollama](https://ollama.com) with `qwen2.5-coder:3b` for the local model (`ollama pull qwen2.5-coder:3b`)
- Optional: a local [SearXNG](https://docs.searxng.org) on `http://localhost:8080` with the JSON format enabled
- Optional: Tavily and Brave Search API keys

## Setup

Copy `.env.example` to `.env` and fill in the keys you have. `.env` is gitignored; never commit it.

| Variable | Used for |
|---|---|
| `OPENAI_API_KEY` | the `openai` model |
| `OLLAMA_API_KEY` | the `ollama-cloud` model |
| `TAVILY_API_KEY` | Tavily search (tried first) |
| `BRAVE_SEARCH_API_KEY` | Brave search (tried second) |
| `JAVA_AI_CLI_CONTACT_EMAIL` | contact address sent with page fetches, as some sites (Wikipedia) ask |

Settings such as model names, the local model's context length (`ollama.local.num-ctx`) and the SearXNG address are in `src/main/resources/application.properties`.

## Run

```bash
./mvnw -q test                    # optional: run the tests
./mvnw -q exec:java               # start the CLI
./mvnw -q exec:java -Djava-ai-cli.agent.debug=true   # with the research log
```

To use the local model only:

```text
/model ollama-local
/route manual
```

## Commands

```text
/model                 Show the active model
/model <provider>      Switch model: ollama-local, ollama-cloud, openai
/search                Show the default search engine
/search <engine>       Set it: google, bing, duckduckgo, searxng
/route                 Show the routing mode
/route auto            Automatic model and search routing (the default)
/route manual          Use the active model and search engine as set
/clear                 Clear the conversation
/help                  Show help
/exit                  Exit
```

Adding "search web" to a question (typos such as "serch web" work too) forces a fresh search.

## How research works

- **Search order.** Tavily, then Brave, when their keys are set; then the default engine and the other free engines (Google, Bing and DuckDuckGo often block automated requests); SearXNG last. Plain factual questions on the local model use SearXNG only, so they cost no API credits.
- **Evidence.** The agent fetches only URLs that came from search results, the user, or a version profile. Numbers, dates and versions in an answer must appear on a fetched page, or the answer is replaced by a statement that it could not be verified.
- **Current versions.** `src/main/resources/version-profiles.json` lists, per product (Java, Python, Emacs, Android, ...), its official pages, how to read the version from them, and which URLs belong to old releases. If the official pages do not state a version, two agreeing reports from trusted sites are needed; Wikipedia's "Latest release" field alone is a labelled last resort.
- **Rate limits.** A page fetched in the last 10 minutes is reused. When a site answers HTTP 429 or 503 and Tavily has read that page, Tavily's copy is used and the answer says so.

## Files the CLI writes

- `~/.java-ai-cli/fact-cache.tsv`: verified answers to facts that do not change (dates of past events, inventors). Answers that change (office holders, ages, distances, populations) are never saved, and entries older than a year are ignored. Delete the file to clear it.
- `target/fetched-pages/<date-time>/`: every search result and fetched page of a run, with `index.tsv`. Useful for checking an answer, and as test fixtures.

## Tests

The tests run offline. Many replay real runs from the pages saved under `target/fetched-pages`, copied into `src/test/resources`.
