# Presenting Java AI CLI

## The 30-second version

> I built a command-line AI agent in plain Java 25, with no framework. It answers with a local 3-billion-parameter model, Ollama Cloud or OpenAI, and for anything that can change it searches the web and answers only from pages it actually fetched; otherwise it says "I couldn't verify". The model is treated as untrusted: the application decides what may be fetched, which sources count and whether every version, date and number is on a fetched page. I measured it on questions I had not tuned for: in the first held-out run all three models scored exactly 10 of 17 and missed the same seven, which showed the failures were in my application, not in the models. I fixed those from the recorded runs, wrote a second held-out set, and reported that score as it came out, five wrong answers included.

## The two-minute version

1. **Problem.** Language models state stale or invented facts with confidence. Small local models, which companies run when data may not leave the building, are the worst at it: asked for the latest Java, qwen2.5-coder:3b answered from 2023 memory and cited URLs it never opened.
2. **Approach.** Treat the model as an untrusted component. It proposes searches, fetches and answers; the application checks each one against explicit rules and the evidence fetched in this turn, and fails closed with "I couldn't verify" when the evidence is missing.
3. **Architecture.** Layered: entry points, the agent loop, pure rule packages, infrastructure (search engines, web client, tools, providers), core types. A test enforces the dependency direction on every build.
4. **Measurement.** A graded question set (correct, refused, wrong) runs against every model. Runs are recorded and replayed offline in CI, so a change that makes a correct answer wrong fails the build. Held-out sets, written after the fixes and not used to make them, give the honest score.
5. **The finding.** First held-out run: 10 of 17 for all three models, the same seven misses. Correctness was decided by the application. The causes were general bugs: official pages that state a version in a table without the product's name next to it, an https-only check that blocked the Government of India's pages, a typo filter that never corrected product names.
6. **Honesty.** On the second held-out set the result was 10, 15 and 15 of 17 with five wrong answers, two of them caused by one of my own fixes. Each was traced, fixed and given a test that fails without the fix; 79 decision records tie every rule to the run that needed it.

## Numbers

| | |
|---|---|
| Language, build | Java 25, Maven, JUnit; no framework, no LLM library |
| Size | 117 main classes, about 20,000 lines; 97 test classes, 508 tests |
| Models | Ollama local (qwen2.5-coder:3b), Ollama Cloud, OpenAI; automatic routing |
| Search | Tavily and Brave APIs when keyed; Google, Bing, DuckDuckGo, SearXNG |
| Product profiles | 16 (Java, Spring Boot, Python, Android, Windows, Node, Ollama, Maven, Gradle, Kotlin, Rust, Go, Docker, Kubernetes, C, Emacs) |
| Research budget | 2 searches and 2 fetches per question, plus named one-off grants |
| Refactoring | `AgentLoop` from 4,813 lines to about 1,290, split into a turn state, a tool executor, a recovery component and four rule packages |
| Decision records | 79, each tied to the run that needed it ([decisions.md](decisions.md)) |
| CI | GitHub Actions: tests and the evaluation replay on every push, about 40 seconds |

## Evaluation results (2026-11-28)

Fourteen questions: nine current versions (Java, Java LTS, Python, Spring Boot, Android, Emacs, C, Go, Rust), a recent event (FIFA World Cup 2026), two dates the small model gets wrong from memory, a plain fact and a question that needs no research. Graded correct, refused ("I couldn't verify") or wrong.

| Model | First run | After the fixes |
|---|---|---|
| qwen2.5-coder:3b, local, 4 GB GPU | 8 correct, 5 refused, 1 wrong | **14 / 14** |
| glm-5.3-flash, Ollama Cloud | 12 correct, 2 refused | **14 / 14** |
| gpt-6-luna, OpenAI | 12 correct, 2 graded wrong | **14 / 14** |

The two "wrong" OpenAI answers were the question set's fault, not the model's: Rust 1.100.1 had been released the day before, and the India question demanded a year it does not ask for. Both were fixed in the question set, not the application.

What the runs exposed and how each was fixed, each found by replaying the recorded run and each with a test that fails without it (D-63 changed no score; the others turned refusals into correct answers):

| Record | Cause | Fix |
|---|---|---|
| D-63 | OpenAI printed its own hosted-tool citation markers ("citeturn?") | Strip model markup from every response |
| D-64, D-65 | iso.org blocks the fetcher (HTTP 403); the search API's copy runs table cells together | Use the search API's extracted copy; read the run-together status text |
| D-66 | The 3B model asked for one search result at a time, so it never saw the official page | The model may raise the result count, never lower it |
| D-67 | Oracle's support roadmap lists the LTS releases instead of saying "latest LTS" | Read the list, take the highest version |
| D-68 | Both fetches went to stale pages before the release page turned up | One more fetch, once, for an official release page |
| D-69 | The Emacs development manual's FAQ calls a development build "current" | Manuals and API docs are not release evidence |

The point to make: the small model's score came up by changing the application, not the model, and the recordings prove each change.

## Held-out results (2026-11-29)

The 14-question set above was used to find fixes, so its 14 of 14 says little about unseen questions. Two held-out sets were written later and not used to make the fixes they measured.

**First held-out set** (17 questions: Kotlin, Gradle, Maven, Node.js, Kubernetes, typos, new people and events, plain facts):

| Model | Correct | Refused | Wrong |
|---|---:|---:|---:|
| qwen2.5-coder:3b | 10 | 7 | 0 |
| glm-5.3-flash | 10 | 7 | 0 |
| gpt-6-luna | 10 | 7 | 0 |

The same seven misses on every model meant the causes were in the application. Fixes D-70 to D-77, each from a recorded run; the set then counted as a development set.

**Second held-out set** (17 questions: Docker, PostgreSQL 19.0 released ten days earlier, Git, Microsoft's CEO, four birth dates, two event dates, plain facts, two no-research questions), one run, reported as it came out:

| Model | Correct | Refused | Wrong |
|---|---:|---:|---:|
| qwen2.5-coder:3b | 10 | 4 | 3 |
| glm-5.3-flash | 15 | 2 | 0 |
| gpt-6-luna | 15 | 0 | 2 |

The five wrong answers: two Docker versions read from a forum post and from Docker Compose's release page, through a rule I had added that morning (D-70, tightened in D-78); and three replies from the small model that were a tool call written as text instead of an answer (D-79). Re-run on the two models that had failed them, the five questions gave 0 wrong answers.

The point to make: measuring on questions you did not tune for found real bugs, including one of my own fixes, and the bad numbers are published next to the good ones.

## Walkthrough for a screen share

1. `scripts/demo.sh`: tests, architecture rules, offline evaluation.
2. [Architecture](architecture/architecture.md): the layer diagram and the sequence of one turn.
3. `AgentLoop.runTurn` and `handleFinalAnswer`: the loop is a list of named checks, each returning an answer, a retry or "pass".
4. `version-profiles.json`, Java entry: `statements`, `resultScores`, `officialQuery`.
5. A replay test, for example `Run1128cReplayTest`, next to its record in [decisions.md](decisions.md).
6. [Held-out results](#held-out-results-2026-11-29): the identical 10 of 17, then one fix (D-74, Gradle 2.2) in code and its test, `VersionOfAnotherProductTest`.
7. `scripts/demo.sh live`: three live questions with the research log on.

## Questions you should expect

**Why not LangChain4j or Spring AI?**
I wanted to own the control loop. The interesting part of this project is the policy between the model and the tools (what may be fetched, when research is finished, whether an answer is supported), and a framework's agent loop would hide exactly that. The provider clients are small: one HTTP call each, with streaming and tool-call parsing. With a framework, the policy would sit in its interceptor or advisor hooks; the rules themselves would not change.

**Why not use a bigger model and skip all the rules?**
Two reasons. Cost and independence: the local model runs on a 4 GB laptop GPU with no per-token bill and keeps working when cloud credits run out. And a bigger model does not remove the problem, only makes it rarer: any model can state a version released after its training as if it knew. The checks run for every provider; the evaluation shows what each model gets right with them.

**Why would anyone use this instead of ChatGPT, Claude or Gemini?**
An individual should not; for everyday questions those products are better. This is not a competitor to them, it is what you build when you are the one shipping an LLM feature and have to answer for its correctness. Four things a hosted chat product does not give you:
- **Control over when it refuses.** The rules for what counts as evidence are in code I own, so "I couldn't verify" is a designed outcome, not the model's mood.
- **An audit trail.** Every answer lists the pages actually fetched, and the run can be recorded and replayed: which search, which page, why that answer.
- **Regression testing.** A change to a prompt, a model or a rule is checked against recorded runs in CI. With a hosted assistant, a silent model update can change answers and nothing tells you.
- **Model choice.** The same checks run on a free local 3B model, a cloud open model and GPT-class models, and the evaluation says what each gets right. A team can pick the cheapest model that passes.

**Why not just search Google with history turned off?**
Google gives you links; you still read the pages and decide which one is official and current. That reading is exactly the part this automates and checks: it picks the official release page, reads the version from its structure, and refuses when the pages disagree or are stale. For one question a day, Google is fine. The point is the reading step done reliably and testably, which is what a product needs.

**It uses a local model, but it still needs the internet. So what is local about it?**
The model is local; the knowledge source is pluggable. Facts that change have to come from somewhere, so the agent never trusts the model's memory for them. Today the source is web search, so search queries do go to the search API and pages are fetched from their sites: the conversation and the reasoning stay on the machine, the research does not. Inside a company, `web_search` and `web_fetch` would point at the internal search (for example Elasticsearch over the wiki) instead. The evidence rules do not depend on where the pages come from, so the whole system would then run inside the network with no internet at all. Questions that need no research already run fully offline.

**How do you stop hallucinated URLs?**
A fetch is allowed only for a URL that a search returned this turn, that the user typed, or that a product profile names. Anything else is blocked, with a message telling the model to fetch from the results. Sources in the final answer are generated from the pages actually fetched, not taken from the model's text.

**How do you know an answer is supported?**
`ClaimVerifier` extracts the numbers, dates and versions from a time-sensitive answer and requires each to appear on a page fetched in this turn. If one does not, the model gets one retry with the relevant passages of the pages; if it fails again, the answer is replaced by a refusal that says what was missing. For current versions the application does not trust the model at all: it reads the version from the official page's structure and writes the answer.

**That is lexical matching. What does it miss?**
It proves that a value is on the page, not that the page says it in the sense the answer uses. A page listing "Python 3.13.1" in a changelog would support "the latest Python is 3.13.1". That is why version answers are built from page structure instead, and why sources are restricted to official sites or two agreeing independent reports. A stronger check would be entailment: a second model, or the same model with a narrow prompt, asked whether the passage states the claim. I would add that as another check in the same chain.

**How do you evaluate it?**
`/eval` or `EvalMain` runs a fixed question set (current versions, a recent event, dates the small model gets wrong, a no-research control) against each model and grades every answer correct, refused or wrong. Refused is the safe failure, so it is counted separately from wrong. A live run can record a cassette per question (every model response and tool result), and a replay runs the real application code against it with no network. CI replays the cassettes on every push. Practice cassettes must be correct; recordings of real models must not regress, so an answer that was correct when recorded must stay correct. All three models score 14 of 14 on that set and CI replays those 42 answers in about 40 seconds; the held-out sets, run live, are the honest measure (see [Held-out results](#held-out-results-2026-11-29)).

**Isn't the replay testing nothing, if the model output is recorded?**
It tests everything between the model and the tools: question classification, the research policy, query building, ranking, the evidence checks and the answers built from pages. That is where my code is. If I change the ranking and the app fetches a different page, the replay diverges and says which call was not recorded; if I change an evidence rule and the answer changes, the grade changes. The repository holds both: practice cassettes, where a scripted model works over captured pages, and recordings of all three real models. Each cassette also stores the expected answer as of the day it was recorded, so a replay stays correct after a newer release changes the question set.

**What happens when Java 28 is released?**
Live answers say JDK 28, and the evaluation grades them wrong until the question set is updated. That is intended: a set that accepted any version would not catch a wrong one. The application itself needs no change, because the version comes from the official page.

**How is it structured, and how do you keep it that way?**
Entry points, then orchestration (`agent`), then pure rules (`agent.question`, `agent.query`, `agent.evidence`, `agent.answer`), then infrastructure (`search`, `web`, `tool`, `version`, `provider`), then core types (`model`, `config`, `security`). `ArchitectureTest` parses the sources and fails if infrastructure imports the agent, if a rule package calls back into the loop, or if a new package cycle appears. Two cycles are accepted on purpose: a package holding an interface and the factory for its adapters.

**What was the hardest bug?**
Three short ones from the held-out runs, each with a test that fails on the old code:
- **Gradle 2.2 (D-73, D-74).** The answer "Gradle 2.2" passed every check. The page was "What's new in Gradle 9", and its sentence "Gradle 9 embeds the latest stable release of the Kotlin 2.2.x runtime" put the product name, "latest stable release" and a number close together. Two gaps: a page about one release line was accepted as evidence, and nothing asked whose version a number was. A version written right after another name now belongs to that name.
- **Ada Lovelace (D-76, D-77).** Refused twice. The fallback that searches Wikipedia ran only after a successful fetch; once it ran, a second filter in the search tool read "site", "en" and "org" from `site:en.wikipedia.org` as words of her name, so every `site:` search for a birth date had always come back empty. My first test for it passed because it faked the search tool's output and skipped that filter: a test must run the real component that failed.
- **My own fix made it worse (D-78).** A rule I added to read versions written without the product's name assumed the page could only be about the product. Docker's profile counted every docker.com subdomain and every repository of the Docker organisation as official, so a forum post and Docker Compose's releases gave two wrong answers, and the final check, which uses the same rule, accepted them. A check that shares its rule with the code it checks fails with it.

Older ones are in [decisions.md](decisions.md). The most instructive is D-66: the local model scored 8 of 14, and replaying its recordings showed it sent `"maxResults": 1` with nearly every search, so the official page was never among the results. One line (the model may raise the result count, never lower it) fixed three refusals, and the next run scored 14. It shows why recording runs matters: from the outside it looked like the model was bad at research.

Another is D-62: in a local run, "Netaji birthday" ended with no answer although a second search would have found one. The only search result was on an untrusted site, so its fetch was blocked; the budget then refused the model's second search seven times, because it only allowed a retry after a fetch. The fix was one rule, that a fetch blocked for source quality marks the search as failed. The regression test fails on the old code and passes on the new.

**Why so many special rules? Isn't that overfitting?**
The honest measure is the held-out sets: the first scored 10 of 17 before any fix for it, and after fixing against it I wrote a second one and reported its first run as it was. Each rule came from a real failure, and the generalization pass removed the product-specific ones. Java, Python and Spring Boot used to have their own code paths; now all products go through the same generic code, driven by profile data. What remains in code are general rules (a page about one release line cannot prove the newest release; a release candidate is not a release), each recorded with the run that needed it and covered by a replay test.

**Isn't this a pile of regular expressions?**
Largely, on purpose. Rules over page text are deterministic, testable and explainable: for any answer I can say which sentence on which page accepted it. The cost is brittleness: a page layout no rule knows ends in a refusal, and a rule that is too broad can let a wrong answer through, as D-78 showed. The next step would be structured sources first (package registries, Wikidata) and rules as the fallback.

**Why not query Maven Central or npm for versions?**
For packages, you should; a registry API is exact. Versions were a hard, checkable test of the general idea, which is verifying answers from the open web, where most facts have no API.

**Does it solve a real problem?**
The problem is real: confident wrong facts, worst in the small private models companies run when data may not leave the building. The project proves the approach and measures it; it is not a product. The useful version is the verification layer as a library (answer plus sources in, "verified with this sentence" or "unsupported" out) pointed at a company's own documents.

**What would you do next?**
- An entailment check for claims, as above.
- Record all three models on a schedule, track accuracy over time, and grow the question set beyond 14.
- Replace the scraped search engines, which break whenever their HTML changes, with API engines only.
- Split `AgentLoop` further: the final-answer checks could be a list of `AnswerCheck` objects instead of methods, which would make the order configurable and each check testable alone.
- Multilingual questions: the classifiers are English regexes today.

## Known weaknesses (say them before they are found)

- Much of the classification is regular expressions in English. It is fast and testable, but brittle with phrasing it has not seen.
- The claim check is lexical (see above).
- The scraped search engines are fragile. Tavily or Brave keys make research reliable.
- Research needs the internet, and search queries go to the search API: the model is local, the research is not. Keeping research inside a network means pointing the two tools at an internal search.
- For a person asking everyday questions, ChatGPT, Claude or Gemini are better tools. The value here is the checked, recorded, testable answer path, for whoever has to ship and stand behind an LLM feature.
- The question sets are small (14 development questions, two held-out sets of 17), and grading is by pattern: it checks that the expected value is in the answer, not that the rest of the answer is true. A local answer that gave the right day for India's Independence Day but wrongly said it marked the birth of the Republic would pass.
- Expected answers go stale: a new release makes a live run grade the new, correct answer as wrong until the question set is updated (Rust 1.100.1 did, one day after the set was written).
- `AgentLoop` is still the largest class, at about 1,290 lines.
- The strict checks cover versions, dates and recent results; other questions get ordinary grounded research.
- The final guard shares some rules with the answer builder, so a rule that is wrong in both passes (D-78). An independent check, such as an entailment model, would catch what they share.
- Search results and model choices vary between runs: the same question passed, failed and passed again with no code change. One live run proves little, which is why each fix gets a test built from the recorded failure.
