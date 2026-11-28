# Evaluation

A fixed question set, asked of one or more models, with every answer graded automatically. It answers two questions: how good is each model with this application, and did a code change make any answer worse?

## Latest results

2026-11-28, all 14 questions: qwen2.5-coder:3b (local), glm-5.3-flash (Ollama Cloud) and gpt-6-luna (OpenAI) each 14 of 14. The first live runs scored 8, 12 and 12; the fixes are records D-63 to D-69 in [decisions.md](decisions.md), and the before-and-after is in [interview.md](interview.md#evaluation-results-2026-11-28). The recordings are in `src/test/resources/eval-cassettes/` and CI replays them on every push.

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
