# Evaluation

A fixed question set, asked of one or more models, with every answer graded automatically. It answers two questions: how good is each model with this application, and did a code change make any answer worse?

## Latest results

2026-11-28, all 14 questions: qwen2.5-coder:3b (local), glm-5.3-flash (Ollama Cloud) and gpt-6-luna (OpenAI) each 14 of 14. The first live runs scored 8, 12 and 12; the fixes are records D-63 to D-69 in [decisions.md](decisions.md), and the before-and-after is in [interview.md](interview.md#evaluation-results-2026-11-28). The recordings are in `src/test/resources/eval-cassettes/` and CI replays them on every push.

### Held-out set

The 14-question set was used to find and fix failures, so a perfect score on it says little about questions the application has never seen. `src/main/resources/eval/heldout-questions.json` holds 17 questions written after those fixes and not used to make them: new products (Kotlin, Gradle, Maven, Node.js, Kubernetes, two with a preview release as a trap), new phrasing and typos, new people and events, plain facts and two questions that need no research.

2026-11-29, first run: **10 of 17 for every model, 0 wrong, 7 refused**. The three models failed the same seven questions, so every miss was in the application:

| Miss | Cause | Record |
|---|---|---|
| Kotlin, Gradle, Maven, Node.js, Kubernetes | The official pages label or date the version without the product name beside it; no structural rule read them. The fallback sentence extractor produced wrong numbers, which the final guard rejected. | D-70 |
| APJ Abdul Kalam's birthday | The Government of India's pages came back as `http://` URLs, and the birth-date source check required https. | D-71 |
| "latset jva verison" | The product name was not corrected, so every search query carried "jva". | D-72 |

After the fixes, the five version questions replay correct from their recordings (`src/test/resources/heldout-1129/`, `Run1129HeldoutReplayTest`).

Second live run, the same day: **ollama-local 14, ollama-cloud 16, openai 16 of 17**. It exposed one wrong answer, the first in any run: qwen2.5-coder:3b was told "Gradle 2.2" from gradle.org/whats-new/gradle-9/, a page about one release line whose sentence "embeds the latest stable release of the Kotlin 2.2.x runtime" names Kotlin's version (D-73, D-74). Abdul Kalam was still refused everywhere, because the name matcher could not see that "APJ" is "A. P. J." and "Avul Pakir Jainulabdeen", and the sentence splitter cut "Dr." (D-75). The remaining local miss (Python) was the small model fetching a news article instead of python.org.

Third live run: **ollama-local 16, ollama-cloud 16, openai 15 of 17, 0 wrong**; Abdul Kalam and the Java typo now pass on every model. Ada Lovelace, right in the run before, was refused by two models: this time the search returned no trusted reference at all, and the reference-site search only ran after a successful fetch (D-76). Search results differ from run to run, so one live run can pass by luck; that is why each fix also gets a test built from the recorded failure. The first D-76 test scripted the search tool's output and so skipped the filter that was actually dropping the results (D-77): a test must run the real component that failed. Because the misses are now known, this set has become a development set too, and a fresh held-out set is needed for the next unbiased score.

### Second held-out set

`src/main/resources/eval/heldout-2-questions.json`: 17 questions written on 2026-11-29 after the fixes above and not used to make them: Docker (also with a typo), PostgreSQL and Git (no product profile), Microsoft's CEO (no dedicated checker), four birth dates, two event dates, four plain facts and two questions that need no research. PostgreSQL 19.0 had been released ten days earlier, so model memory and most pages said 18.

2026-11-29, its one run, reported as it came out:

| Model | Correct | Refused | Wrong |
|---|---:|---:|---:|
| qwen2.5-coder:3b (local) | 10 | 4 | 3 |
| glm-5.3-flash (Ollama Cloud) | 15 | 2 | 0 |
| gpt-6-luna (OpenAI) | 15 | 0 | 2 |

Every model got Git, Microsoft's CEO, all four birth dates (including "C V Raman" without dots), Canada, *Pride and Prejudice*, the percentage and the Python function. The two larger models also got PostgreSQL 19.0.

The five wrong answers, investigated as the rule requires:

- **gpt-6-luna, Docker (2):** "Docker 26.1.1" from a Docker forum thread and "Docker 5.8.1" from the Docker Compose releases page. Both came from D-70, a rule added that morning: it read versions without the product's name beside them on any page the profile counted as official, and the profile counted every docker.com subdomain and every repository of the Docker organisation. The final guard uses the same rule, so it did not catch them. Fixed in D-78; the lesson is that a check sharing its rule with the code it checks fails with it.
- **qwen2.5-coder:3b, Apollo 11, the 2011 final, penicillin (3):** not false facts but no answer at all: the reply was a tool call written as text, returned with the source list. Fixed in D-79.

The refusals (Docker on two models, PostgreSQL and Everest on the local model) are recorded and not chased. The score above stays as the honest result; this set is now a development set, and the next unbiased score needs a third.

## Grades

| Grade | Meaning |
|---|---|
| ✓ correct | The answer contains an expected value (`expected` patterns in the question set). |
| – refused | The answer says it could not verify or does not know. For this application a refusal is the safe failure: worse than a right answer, better than a wrong one. |
| ✗ wrong | Anything else, including a confident wrong value or a release candidate given as the release. |
| ! error | The run threw, for example a provider that is not configured. |

A `*` after a mark means a replay asked for something its recording does not hold (see below).

## Question set

`src/main/resources/eval/questions.json`. Each question has an `id`, the `question` as a user types it, a `category`, and `expected` regexes. The set covers current versions (Java, Java LTS, Python, Spring Boot, Android, Emacs, C, Go, Rust), a recent event (FIFA World Cup 2026), dates the small model gets wrong from memory (Netaji's birth date, India's independence), a plain fact, and a question that needs no research at all.

The expected values were confirmed from official pages captured on the `asOf` date. **When a product releases a new version, a live run grades the new, correct answer as wrong** until the pattern and `asOf` are updated. That is deliberate: the alternative, accepting any version, would not catch a wrong one.

## Live runs

```bash
# inside the CLI
/eval                          # the active model
/eval ollama-local,openai      # several models

# from the shell
./mvnw -q compile exec:java -Dexec.mainClass=com.java.ai.cli.eval.EvalMain \
    -Dexec.args="--models ollama-local,ollama-cloud,openai"
```

Each question runs in a fresh agent, so earlier answers cannot help later ones. The report is printed and written to `target/eval/report-<date-time>.md`:

```text
| Model        | Correct | Refused | Wrong | Error | Accuracy | Mean time |
|--------------|--------:|--------:|------:|------:|---------:|----------:|
| ollama-local |      .. |      .. |    .. |    .. |      ..% |    .. s   |
| openai       |      .. |      .. |    .. |    .. |      ..% |    .. s   |
```

followed by a question-by-model grid and every answer that was not correct.

Options: `--only id,id` (a subset), `--questions FILE` (another set), `--out FILE`, `--fail-on-wrong` (exit status 1 on any wrong or error).

## Record and replay

A live run with `--record DIR` saves one **cassette** per question and model, `DIR/<model>/<id>.json`, holding everything the application received from outside: each model response in order, and each tool result keyed by tool and arguments.

```bash
./mvnw -q compile exec:java -Dexec.mainClass=com.java.ai.cli.eval.EvalMain \
    -Dexec.args="--models ollama-local --record src/test/resources/eval-cassettes"
```

`--replay DIR` runs the same questions against the cassettes: no network, no model, no API keys, and the same result every time. Everything between the model and the tools is the real application (classification, the research policy, ranking, evidence checks, answers built from pages), so a change to that code that alters an answer changes the grade.

```bash
./mvnw -q compile exec:java -Dexec.mainClass=com.java.ai.cli.eval.EvalMain \
    -Dexec.args="--replay src/test/resources/eval-cassettes --fail-on-wrong"
```

A replay **diverges** when the application asks for something the cassette does not hold: a model call beyond the recorded ones, or a tool call with different arguments (for example because the query builder changed). The replay continues (an unrecorded model call returns empty text, an unrecorded tool call fails) and the report marks the result with `*` and names the unrecorded call. Re-record the cassette when the change was intended.

A cassette also stores the expected answers as they were when it was recorded, and a replay is graded against those, not the current question set. A recording made when Rust 1.100.0 was the latest release stays correct after the question set moves to 1.100.1; only live runs use the new expectation.

Replays depend on today's date in one place: pages older than about a year count as stale. A cassette recorded long ago can therefore start to diverge or refuse; re-record it.

## What CI checks

- **Seed cassettes** (`scripted/`) must replay correct and stay on their recording.
- **Recordings of real models** (`ollama-local/`, `ollama-cloud/`, `openai/`, ...) must not **regress**: an answer that was correct when recorded must still be correct. Their wrong and refused answers are expected and only reported; when a fix turns one into a correct answer, re-record it so it is protected too. `--fail-on-regression` applies the same rule from the command line, and CI uses it.

## The cassettes in the repository

`src/test/resources/eval-cassettes/scripted/` holds seed cassettes made by `SeedCassettes` (under `src/test/java`): a scripted model searches the question, fetches the page and gives a short answer, while the tools return pages captured from real runs. They test the application's pipeline, not a model. `EvalTest.seedCassettesReplayCorrectly` replays them in every `mvn test`, and CI runs the replay report.

Cassettes recorded from real models with `--record` test the models too; add them under a directory named after the model.

## Code

| Class | Role |
|---|---|
| `EvalCase` | A question and its expected patterns; loads the set. |
| `Grade` | Correct, refused, wrong, error; the refusal phrases. |
| `Cassette` | Recording wrappers around a `ChatModel` and a `ToolRegistry`; replay model and tools; JSON load and save. |
| `EvalRunner` | Live and replay runs; totals; the Markdown report. |
| `EvalMain` | Command-line options. |
