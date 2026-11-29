# Java AI CLI

[![CI](https://github.com/CODEXLeo/JavaAiCli/actions/workflows/ci.yml/badge.svg)](https://github.com/CODEXLeo/JavaAiCli/actions/workflows/ci.yml)

**A command-line AI agent in plain Java that answers current facts only from pages it has actually read, and says "I couldn't verify" instead of guessing.**

Language models state stale or invented facts with confidence: last year's version number, a wrong birth date. This agent searches the web, fetches the pages, and lets an answer through only when a fetched page states it. The check is done by the application, not by the model, so it is the same check for a 3-billion-parameter model on a laptop as for GPT: a weaker model refuses more often, but its answers are held to the same evidence.

```text
> latest kotlin version
Kotlin 2.4.21 is the latest current release, the highest dated release on the official release page.
Source: https://kotlinlang.org/docs/releases.html

> latest maven version          (the page also lists Maven 4.0.0-rc-7, a release candidate)
Apache Maven 3.10.2 is the latest current release, labelled as the latest release on the official release page.
Source: https://maven.apache.org/download.cgi
```

## Why it is interesting

- **The application, not the model, decides what is true.** In the first held-out run, a local `qwen2.5-coder:3b`, `glm-5.3-flash` and `gpt-6-luna` each scored exactly 10 of 17 and missed the same seven questions: the failures were in the application, not the models. The model chooses what to search for and writes the answer; the agent checks every version, date and number against the fetched pages.
- **Private by design.** With the local model and a local SearXNG, no conversation is sent to a model provider; only search queries and page requests leave the machine.
- **Measured, not claimed.** A graded question set runs against every model; runs are recorded and replayed offline in CI, so a change that makes an answer worse fails the build. Held-out question sets, written after the fixes and not used to make them, give the honest score.
- **Every rule has a reason.** [docs/decisions.md](docs/decisions.md) records each rule added because of a real failure (79 so far), with the run that exposed it, and many have a regression test built from that run.
- **No framework.** The agent loop, tool calling, search adapters (Tavily, Brave, Google, Bing, DuckDuckGo, SearXNG) and the providers (Ollama, Ollama Cloud, OpenAI) are plain Java 25, with package layering enforced by a test.

## Results

Live runs on 2026-11-28 and 2026-11-29, graded automatically. *Refused* means the agent said it could not verify the answer: the safe failure.

| Question set | qwen2.5-coder:3b (local) | glm-5.3-flash (Ollama Cloud) | gpt-6-luna (OpenAI) |
|---|---|---|---|
| Development set, 14 questions (used for fixing) | 14 correct | 14 correct | 14 correct |
| Second held-out set, 17 questions, one run | 10 correct, 4 refused, 3 wrong | 15 correct, 2 refused, 0 wrong | 15 correct, 0 refused, 2 wrong |

The five wrong answers in the held-out run were investigated and fixed (D-78, D-79). Two were Docker versions read from a forum post and from a different Docker project; three were the small model replying with a tool call instead of an answer. Re-run after the fixes on the two models that had got them wrong, the same five questions gave 0 wrong answers (3 correct and 2 refused on each). The full history, including the first held-out score of 10 of 17 for every model, is in [docs/evaluation.md](docs/evaluation.md).

## Limits

- The strict checks cover current versions, birth and event dates, and recent results. Other questions get web research and a looser grounding check, like any search-grounded assistant.
- The checks are hand-written rules over page text. Where no rule fits a page, the agent refuses rather than guesses, but a missing or too-broad rule can still let a wrong answer through; the held-out runs exist to find those.
- For package versions, a registry API (Maven Central, npm, PyPI) is more reliable than reading web pages. This project is about verifying answers from the open web.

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
./mvnw -q test                                # optional: run the tests
./mvnw -q compile exec:java                   # start the CLI
./mvnw -q compile exec:java -Djava-ai-cli.agent.debug=true   # with the research log
scripts/demo.sh                               # a guided demo (add "live" for real questions)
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
/eval                  Grade the active model on the evaluation question set
/eval <model,model>    Grade the named models
/clear                 Clear the conversation
/help                  Show help
/exit                  Exit
```

Adding "search web" to a question (typos such as "serch web" work too) forces a fresh search.

## How research works

- **Search order.** Tavily, then Brave, when their keys are set; then the default engine and the other free engines (Google, Bing and DuckDuckGo often block automated requests); SearXNG last. Plain factual questions on the local model use SearXNG only, so they cost no API credits.
- **Evidence.** The agent fetches only URLs that came from search results, the user, or a version profile. Numbers, dates and versions in an answer must appear on a fetched page, or the answer is replaced by a statement that it could not be verified.
- **Current versions.** `src/main/resources/version-profiles.json` lists, per product (Java, Python, Emacs, Android, ...), its official pages, the sentences those pages use to state the current release, how to rank and order search results, and which URLs belong to old releases. No product has its own code path.
- **Trusted sites.** `src/main/resources/trusted-sources.json` lists the sites trusted for biographies, sports results and tech news. If the official pages do not state a version, two agreeing reports from trusted sites are needed; Wikipedia's "Latest release" field alone is a labelled last resort.
- **Rate limits.** A page fetched in the last 10 minutes is reused. When a site answers HTTP 429 or 503 and Tavily has read that page, Tavily's copy is used and the answer says so.

## Files the CLI writes

- `~/.java-ai-cli/fact-cache.tsv`: verified answers to facts that do not change (dates of past events, inventors). Answers that change (office holders, ages, distances, populations) are never saved, and entries older than a year are ignored. Delete the file to clear it.
- `target/fetched-pages/<date-time>/`: every search result and fetched page of a run, with `index.tsv`. Useful for checking an answer, and as test fixtures.

## Evaluation

`/eval`, or `EvalMain` from the shell, asks a fixed question set and grades each answer correct, refused (could not verify) or wrong, per model. Live runs can record every model response and tool result as cassettes; replaying them runs the application offline and repeatably, which is what CI does. See [docs/evaluation.md](docs/evaluation.md).

```bash
./mvnw -q compile exec:java -Dexec.mainClass=com.java.ai.cli.eval.EvalMain -Dexec.args="--models ollama-local,openai"
./mvnw -q compile exec:java -Dexec.mainClass=com.java.ai.cli.eval.EvalMain -Dexec.args="--replay src/test/resources/eval-cassettes"
```

## Tests

The tests run offline: no model, no API keys. Many replay real runs from the pages saved under `target/fetched-pages`, copied into `src/test/resources`. `ArchitectureTest` checks the package layering. GitHub Actions runs the tests and the evaluation replay on every push (`.github/workflows/ci.yml`).

## Documentation

- [Architecture](docs/architecture/architecture.md): layers, one turn as a sequence diagram, design decisions, adding a product
- [Agent loop](docs/architecture/agent-loop.md): the phases of a turn and the order of the answer checks
- [Tool system](docs/architecture/tool-system.md) and [model routing](docs/architecture/model-routing.md)
- [Evaluation](docs/evaluation.md): question set, grading, record and replay
- [Decision records](docs/decisions.md): every rule added because of a real failure, with the run that needed it
- [Presenting the project](docs/interview.md): pitch, walkthrough, expected questions

## Project layout

```text
src/main/java/com/java/ai/cli/
  AiAgent.java        CLI entry point and commands
  eval/               evaluation: question set, grading, record/replay cassettes
  agent/              the agent loop, tool execution, research policy and recovery
    question/ query/ evidence/ answer/ log/   pure rules the loop calls
  search/  web/  tool/          search engines, page fetching, tools
  version/  source/             product profiles, trusted-site lists
  provider/  routing/           Ollama and OpenAI clients, model routing
  model/  config/  security/  json/  exception/   core types
src/main/resources/   application.properties, version-profiles.json, trusted-sources.json, eval/questions.json, prompts/
```

## License

MIT. See [LICENSE](LICENSE).
