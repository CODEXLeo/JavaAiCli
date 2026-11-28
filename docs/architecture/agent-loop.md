# Agent loop

`AgentLoop.runTurn` runs one user turn. It is a loop of model calls with two handlers, one for each kind of model response, and a fallback when the loop ends without an answer.

```java
for (int iteration = 1; iteration <= maxIterations; iteration++) {
    ModelResponse response = requestModel(messagesForIteration(turn), toolsForIteration(turn), handler);
    ModelResponse outcome = response.hasToolCalls()
            ? handleToolCalls(turn, iteration, response)
            : handleFinalAnswer(turn, iteration, response);
    if (outcome == STOP_RESEARCH) break;                       // research is finished or stalled
    if (outcome != null && outcome != CONTINUE) return outcome; // the turn's answer
}                                                               // null / CONTINUE: next iteration
return finishTurn(turn);
```

Each phase returns one of three things: the turn's answer, `CONTINUE` (call the model again), or `STOP_RESEARCH` (leave the loop and let `finishTurn` answer from what was fetched). `null` means "this check has nothing to say", so the next check runs. The sentinels are private constant `ModelResponse` instances compared by identity.

## State

`TurnState` holds everything one turn needs: the conversation, the stream handler, the tool calls already made, where the turn starts in the history, the research question, and the three policy objects:

| Object | Holds |
|---|---|
| `ResearchBudget` | searches and fetches used and allowed; per-page evidence assessment; which one-off grants were used |
| `ResearchEnforcementState` | whether research is required; URLs returned by searches; which fetches were blocked and why; whether a successful fetch happened |
| `ResearchFailureState` | consecutive search failures and duplicate retries |

It also carries the loop's flags: whether the single grounding retry and synthesis retry were used, how many premature answers in a row, whether research stalled.

## Tool calls: `handleToolCalls`

1. `ResearchRecovery.normalizeSearchToolCall` rewrites a search the model garbled (the app's own instruction text pasted into the query, a typo the classifier corrected).
2. `ToolExecutor.executeToolCalls` runs each call, or blocks it with a message the model reads:
   - no research allowed for this question, or a crawl when a focused fetch is needed;
   - a fetch of a URL no search returned (guessed URLs);
   - a fetch of an untrusted site for a birth date, or of a non-official site for an official-source request. This also marks the last search as failed, so one different search is allowed (D-62);
   - over budget, or an exact duplicate.
3. If the calls made no progress (only blocked searches, or research calls that could not run), the loop stops instead of letting a small model repeat itself (D-04, D-05, D-06).
4. For a current-version question with pages fetched, the answer built from the pages is tried right away (`EvidenceAnswers`), and then the independent-reports stage (`ResearchRecovery.independentReportsStage`).

## Final answers: `handleFinalAnswer`

The model wrote text. Each check either returns the turn's response, returns `CONTINUE` after adding a correction for the model, or passes. In order:

| Check | What it does |
|---|---|
| `recoverResearchBeforeAnswer` | Research is required and nothing qualifying was fetched: the application searches and fetches itself (birth dates, versions, events) before the model may answer. |
| `answerVersionFromFetchedPages` | A current-version question with fetched pages: the answer built from the official page wins over the model's text. |
| `answerEventFromFetchedPages` | A tournament result: answer from an explicit result on a fetched page. |
| `recoverFromEmptyAnswer` | Empty text or an empty JSON value: retry or research. |
| `escalateKnowledgeGap` | "I don't have current information": turn it into guarded research. |
| `rejectFabricatedSources` | Cites sources although no web tool ran this turn. |
| `retryGenericRefusal` | Refused although a page was fetched: one retry with the evidence in the prompt. |
| `enforceGroundedClaims` | Every number, date and version in a time-sensitive answer must appear on a fetched page: one retry with the relevant passages, then fail closed. |
| `rejectPrematureAnswer` | The user required a fetched source and none succeeded yet. |
| `rejectUnsupportedOfficialClaims` | Claims official verification, or cites URLs that were not fetched. |
| `acceptFinalAnswer` | Attach the generated source list and store the answer. |

## End of the loop: `finishTurn`

Reached when the loop stopped (`STOP_RESEARCH`) or used every iteration. It tries the independent-reports stage, then an answer written from the fetched pages, and otherwise returns a specific refusal ("I couldn't verify …", naming what was missing).

## Collaborators

| Class | Role |
|---|---|
| `ToolExecutor` | Runs tool calls, enforces the policy, logs each call and its outcome. |
| `ResearchRecovery` | Research the application drives itself when the model does not: recovery searches, birth-date lookups, independent reports, the Wikipedia infobox last resort. |
| `ResearchPrompts` | Correction and synthesis prompts sent to the model. |
| `EvidenceAnswers` | Answers built from fetched pages. |
| `ClaimVerifier` | Whether the claims in an answer are on a fetched page. |
| `ResearchAnswerGuard` | Birth-date and current-version claim checks. |
| `ToolCallLog` | Readable descriptions of tool calls for the debug log. |

The loop owns no rules of its own: each decision is in one of these classes or in `agent.question`, `agent.evidence` and `agent.answer`, which can be tested without a model.
