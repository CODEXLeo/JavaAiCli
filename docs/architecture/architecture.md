# Architecture

Java AI CLI is a command-line agent that answers questions with a local or hosted language model. For anything that can change after the model was trained (current versions, recent events, dates the model might misremember) it searches the web, fetches pages, and answers only from what those pages say. When the pages do not support an answer, it says it could not verify one.

The design goal is a **small local model (qwen2.5-coder:3b, 4 GB VRAM) that is still dependable**. A 3B model is a poor judge of evidence, so the application does the judging: which URLs may be fetched, which pages count as official, whether a version or date in the answer appears on a fetched page, and, for current-version questions, the answer itself.

## Layers

Dependencies point downwards only. `ArchitectureTest` checks this against the source on every build.

```mermaid
flowchart TD
    subgraph entry["Entry points"]
        CLI["AiAgent<br/>interactive CLI"]
        EVAL["eval<br/>EvalMain · EvalRunner · Cassette"]
    end
    subgraph agent["agent — orchestration"]
        LOOP["AgentLoop · TurnState"]
        EXEC["ToolExecutor"]
        REC["ResearchRecovery"]
        POL["ResearchBudget · ResearchEnforcementState<br/>ResearchAnswerGuard"]
    end
    subgraph inner["agent.* — pure rules"]
        Q["question<br/>QuestionClassifier"]
        QU["query<br/>ResearchQueries"]
        EV["evidence<br/>ClaimVerifier · SourceRanking · FetchedPages"]
        AN["answer<br/>EvidenceAnswers · ReleaseDates · SourceCitations"]
    end
    subgraph infra["Infrastructure"]
        SEARCH["search<br/>SearchManager + engines"]
        TOOL["tool<br/>ToolRegistry · web_search · web_fetch"]
        WEB["web<br/>WebClient · HTML text"]
        VER["version<br/>VersionProfiles · StructuredVersionEvidence"]
        SRC["source<br/>TrustedSources"]
        PROV["provider + routing<br/>Ollama · OpenAI · ModelRouter"]
    end
    subgraph core["Core"]
        MODEL["model<br/>Message · ToolCall · ToolResult · ChatModel"]
        CFG["config · security · json · exception"]
    end
    entry --> agent
    agent --> inner
    agent --> infra
    inner --> infra
    infra --> core
    agent --> core
```

| Layer | Packages | Responsibility |
|---|---|---|
| Entry points | root (`AiAgent`), `eval` | Wire the application together; the CLI loop; the evaluation command. |
| Orchestration | `agent` | One turn of the conversation: call the model, run tools, decide when research is finished, check the answer. |
| Rules | `agent.question`, `agent.query`, `agent.evidence`, `agent.answer`, `agent.log` | Stateless functions the loop calls: classify a question, build a search query, judge a page or a claim, build an answer from evidence. They never call back into the loop. |
| Infrastructure | `search`, `tool`, `web`, `version`, `source`, `provider`, `routing` | Talk to the outside world (search APIs, web pages, model APIs) and hold the data-driven product knowledge. Never imports `agent`. |
| Core | `model`, `config`, `security`, `json`, `exception` | Message and tool-call types shared by everything; configuration and secrets. Depends on nothing above it. |

Two package cycles are accepted, both the same shape: a parent package holds an interface and the factory that builds its adapters (`SearchManager` constructs the engines in `search.engine`; `DefaultToolRegistry` constructs the tools in `tool.search` and `tool.crawler`). Any other cycle fails the build.

## One turn

```mermaid
sequenceDiagram
    participant U as User
    participant L as AgentLoop
    participant M as ChatModel
    participant X as ToolExecutor
    participant P as Research policy<br/>(Budget · Enforcement)
    participant W as Search / web
    participant A as Answer checks

    U->>L: question
    L->>L: classify (needs research? version? date? event?)
    loop up to maxIterations
        L->>M: messages + tool definitions
        alt model asks for tools
            M-->>L: tool calls
            L->>X: execute
            X->>P: allowed? (budget, URL came from a search, trusted site)
            P-->>X: yes / blocked with a reason the model reads
            X->>W: web_search / web_fetch
            W-->>X: results / page text
            X-->>L: tool results appended to the conversation
        else model answers
            M-->>L: final text
            L->>A: evidence-built answer available? claims on a fetched page?
            A-->>L: accept / replace / retry with a correction / refuse
        end
    end
    L-->>U: answer with sources, or "could not verify"
```

Details of the loop's phases are in [agent-loop.md](agent-loop.md).

## Design decisions

**The application, not the model, decides what counts as evidence.** The model may only fetch URLs that a search returned, the user typed, or a version profile names. Numbers, dates and versions in a research answer must appear on a page fetched this turn (`ClaimVerifier`). A 3B model invents plausible URLs and numbers; these checks make that harmless.

**Answers to current-version questions are built from the page, not written by the model.** `StructuredVersionEvidence` and `EvidenceAnswers` read the version from an official page's structure (a "Current Java SE Versions" list, a download button, ISO's "Published" status, a release-news list) and write the answer with its source. The model's own text is used only when no rule applies, and is then checked like any other claim.

**Product knowledge is data.** `version-profiles.json` holds, per product, its official sites, the sentences an official page uses to state its current release, ranking adjustments, discovery and official searches, and which URLs describe old release lines. `trusted-sources.json` holds the lists of sites trusted for biographies, sports results and tech news. Adding a product is an edit to a JSON file; the code has no `if (java)` branches. A test (`ProfileResultRankingTest`) checks that ranking follows the profile.

**A hard research budget, with named exceptions.** Two searches and two fetches per question (`ResearchBudget`). A small model will otherwise search forever. Specific situations grant a little more, once: a confirmation fetch, a Wikipedia infobox lookup, a birth-date lookup, a retry when a search's only results were on untrusted sites (D-62).

**Every rule that exists because of an observed failure is recorded.** The code states the rule and cites a record such as `(D-17)`; [docs/decisions.md](../decisions.md) keeps the run, the date and what went wrong. Most records have a replay test built from the pages captured in that run.

**Repeatable evaluation.** `eval` runs a fixed question set against one or more models and grades each answer as correct, refused or wrong. A live run can record a cassette per question: every model response and tool result. Replaying the cassettes runs the application's own logic with no network and no model, so CI catches a change that alters an answer. See [evaluation.md](../evaluation.md).

## Adding a product

1. Add a profile to `src/main/resources/version-profiles.json`: `id`, `name`, `subject` (regex), `versionSources` (official hosts), and, if the official page states its release in a sentence, a `statements` entry whose group 1 is the version.
2. Optionally add `discoveryQueries`, `officialQuery`, `resultScores`, `fetchScores`, `scopedUrls` and `rejectUrlHints` when searches return the wrong pages.
3. Capture a real run (`target/fetched-pages/<run>/`), copy the official page into `src/test/resources/version-pages/`, and add a replay test.
4. Add the question to `src/main/resources/eval/questions.json`.

## Where things are

| Concern | Class |
|---|---|
| CLI and commands | `AiAgent` |
| Turn orchestration | `agent.AgentLoop`, `agent.TurnState` |
| Running tool calls, blocking disallowed ones | `agent.ToolExecutor`, `agent.ResearchEnforcementState` |
| Search and fetch limits | `agent.ResearchBudget` |
| Application-driven research when the model stalls | `agent.ResearchRecovery` |
| Claim checks against fetched pages | `agent.evidence.ClaimVerifier`, `agent.ResearchAnswerGuard` |
| Answers built from evidence | `agent.answer.EvidenceAnswers`, `version.StructuredVersionEvidence`, `version.IndependentReports` |
| Product profiles | `version.VersionProfiles`, `version-profiles.json` |
| Trusted-site lists | `source.TrustedSources`, `trusted-sources.json` |
| Search engines and ranking | `search.SearchManager`, `search.engine.*` |
| Page fetching, text extraction, caching, rate limits | `web.WebClient`, `tool.search.WebFetchTool` |
| Model providers and routing | `provider.*`, `routing.ModelRouter` |
| Evaluation | `eval.*` |
