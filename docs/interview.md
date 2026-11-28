# Presenting Java AI CLI

## The 30-second version

> I built a command-line AI agent in plain Java 25, with no framework. It answers questions with a local 3-billion-parameter model on a 4 GB GPU, or with OpenAI or Ollama Cloud, and for anything that can change after training it searches the web and answers only from pages it actually fetched. A model that small invents versions, dates and URLs, so the application does the judging: what may be fetched, which sources are official, whether every number in the answer is on a fetched page. For version questions it builds the answer from the official page itself. It has an evaluation command that grades models on a fixed question set, with record-and-replay so CI can run the same evaluation offline.

## The two-minute version

1. **Problem.** Small local models are cheap and private but unreliable on facts: asked for the latest Java, qwen2.5-coder:3b answered from 2023 memory and cited URLs it never opened.
2. **Approach.** Treat the model as an untrusted component. It proposes searches, fetches and answers; the application checks each one against explicit rules and the evidence fetched in this turn, and fails closed with "I couldn't verify" when the evidence is missing.
3. **Architecture.** Layered: entry points, the agent loop, pure rule packages (classify, query, evidence, answer), infrastructure (search engines, web client, tools, providers), core types. An architecture test enforces the dependency direction on every build.
4. **Generalization.** Product knowledge is data: 16 product profiles in JSON (official sites, the sentences official pages use, ranking rules) and trusted-site lists in a second JSON file. Adding a product is a JSON edit plus a replay test.
5. **Evidence of quality.** 458 offline tests, many replaying real runs from captured pages; an evaluation command with correct/refused/wrong grading per model; 62 decision records linking each defensive rule to the run that needed it.

## Numbers

| | |
|---|---|
| Language, build | Java 25, Maven, JUnit; no framework, no LLM library |
| Size | 113 main classes, about 19,500 lines; 80 test classes, 458 tests |
| Models | Ollama local (qwen2.5-coder:3b), Ollama Cloud, OpenAI; automatic routing |
| Search | Tavily and Brave APIs when keyed; Google, Bing, DuckDuckGo, SearXNG |
| Product profiles | 16 (Java, Spring Boot, Python, Android, Windows, Node, Ollama, Maven, Gradle, Kotlin, Rust, Go, Docker, Kubernetes, C, Emacs) |
| Research budget | 2 searches and 2 fetches per question, plus named one-off grants |
| Refactoring | `AgentLoop` from 4,813 lines to about 1,250, split into a turn state, a tool executor, a recovery component and four rule packages |

## Walkthrough for a screen share

1. `scripts/demo.sh`: tests, architecture rules, offline evaluation.
2. [Architecture](architecture/architecture.md): the layer diagram and the sequence of one turn.
3. `AgentLoop.runTurn` and `handleFinalAnswer`: the loop is a list of named checks, each returning an answer, a retry or "pass".
4. `version-profiles.json`, Java entry: `statements`, `resultScores`, `officialQuery`.
5. A replay test, for example `Run1128cReplayTest`, next to its record in [decisions.md](decisions.md).
6. `scripts/demo.sh live`: three live questions with the research log on.

## Questions you should expect

**Why not LangChain4j or Spring AI?**
I wanted to own the control loop. The interesting part of this project is the policy between the model and the tools (what may be fetched, when research is finished, whether an answer is supported), and a framework's agent loop would hide exactly that. The provider clients are small: one HTTP call each, with streaming and tool-call parsing. With a framework, the policy would sit in its interceptor or advisor hooks; the rules themselves would not change.

**Why not use a bigger model and skip all the rules?**
Two reasons. Cost and privacy: the local model runs on a 4 GB laptop GPU with no API bill. And a bigger model does not remove the problem, only makes it rarer: any model can state a version released after its training as if it knew. The checks run for every provider; the evaluation shows what each model gets right with them.

**How do you stop hallucinated URLs?**
A fetch is allowed only for a URL that a search returned this turn, that the user typed, or that a product profile names. Anything else is blocked, with a message telling the model to fetch from the results. Sources in the final answer are generated from the pages actually fetched, not taken from the model's text.

**How do you know an answer is supported?**
`ClaimVerifier` extracts the numbers, dates and versions from a time-sensitive answer and requires each to appear on a page fetched in this turn. If one does not, the model gets one retry with the relevant passages of the pages; if it fails again, the answer is replaced by a refusal that says what was missing. For current versions the application does not trust the model at all: it reads the version from the official page's structure and writes the answer.

**That is lexical matching. What does it miss?**
It proves that a value is on the page, not that the page says it in the sense the answer uses. A page listing "Python 3.13.1" in a changelog would support "the latest Python is 3.13.1". That is why version answers are built from page structure instead, and why sources are restricted to official sites or two agreeing independent reports. A stronger check would be entailment: a second model, or the same model with a narrow prompt, asked whether the passage states the claim. I would add that as another check in the same chain.

**How do you evaluate it?**
`/eval` or `EvalMain` runs a fixed question set (current versions, a recent event, dates the small model gets wrong, a no-research control) against each model and grades every answer correct, refused or wrong. Refused is the safe failure, so it is counted separately from wrong. A live run can record a cassette per question (every model response and tool result), and a replay runs the real application code against it with no network. CI replays the cassettes and fails on any wrong answer.

**Isn't the replay testing nothing, if the model output is recorded?**
It tests everything between the model and the tools: question classification, the research policy, query building, ranking, the evidence checks and the answers built from pages. That is where my code is. If I change the ranking and the app fetches a different page, the replay diverges and says which call was not recorded; if I change an evidence rule and the answer changes, the grade changes. The seed cassettes in the repository use a scripted model over captured pages; cassettes recorded from real models test the models as well.

**What happens when Java 28 is released?**
Live answers say JDK 28, and the evaluation grades them wrong until the question set is updated. That is intended: a set that accepted any version would not catch a wrong one. The application itself needs no change, because the version comes from the official page.

**How is it structured, and how do you keep it that way?**
Entry points, then orchestration (`agent`), then pure rules (`agent.question`, `agent.query`, `agent.evidence`, `agent.answer`), then infrastructure (`search`, `web`, `tool`, `version`, `provider`), then core types (`model`, `config`, `security`). `ArchitectureTest` parses the sources and fails if infrastructure imports the agent, if a rule package calls back into the loop, or if a new package cycle appears. Two cycles are accepted on purpose: a package holding an interface and the factory for its adapters.

**What was the hardest bug?**
Pick one record from [decisions.md](decisions.md). A good one is D-62: in a local run, "Netaji birthday" ended with no answer although a second search would have found one. The only search result was on an untrusted site, so its fetch was blocked; the budget then refused the model's second search seven times, because it only allowed a retry after a fetch. The fix was one rule, that a fetch blocked for source quality marks the search as failed. The regression test fails on the old code and passes on the new.

**Why so many special rules? Isn't that overfitting?**
Each rule came from a real failure, and the generalization pass removed the product-specific ones. Java, Python and Spring Boot used to have their own code paths; now all products go through the same generic code, driven by profile data. What remains in code are general rules (a page about one release line cannot prove the newest release; a release candidate is not a release), each recorded with the run that needed it and covered by a replay test.

**What would you do next?**
- An entailment check for claims, as above.
- Record cassettes from all three models on a schedule, and track accuracy over time.
- Replace the scraped search engines, which break whenever their HTML changes, with API engines only.
- Split `AgentLoop` further: the final-answer checks could be a list of `AnswerCheck` objects instead of methods, which would make the order configurable and each check testable alone.
- Multilingual questions: the classifiers are English regexes today.

## Known weaknesses (say them before they are found)

- Much of the classification is regular expressions in English. It is fast and testable, but brittle with phrasing it has not seen.
- The claim check is lexical (see above).
- The scraped search engines are fragile. Tavily or Brave keys make research reliable.
- The seed evaluation is ten questions with a scripted model; it guards the pipeline, not model quality. Live and recorded runs measure the models.
- `AgentLoop` is still the largest class, at about 1,250 lines.
