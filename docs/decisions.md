# Decision records

Rules in this code base that exist because of a specific failure in a real run. The code keeps a short statement of the rule and a reference such as `(D-17)`; the record here keeps what happened, so the reason for a rule survives after the incident is forgotten and the code comments stay about the code.

Most records have a regression test that replays the run: the `Run*ReplayTest` classes and the tests named after the behaviour, under `src/test/java`. Add a record when a rule is added because of an observed failure; give it the next free number and cite it in the code.

| ID | Date | Where | Rule |
|---|---|---|---|
| [D-01](#d-01) | 2026-11-24 | `Agent` · `separateVersionQuestions` | "Java latest version. Python latest version. Rust latest version." asked in one message |
| [D-02](#d-02) | 2026-11-25 | `AgentLoop` · `factCache` | Plain factual questions on the local model |
| [D-03](#d-03) | 2026-11-25 | `AgentLoop` | Send the earlier conversation and the retry prompt alone |
| [D-04](#d-04) | 2026-11-24 | `AgentLoop` · `blockedSearchesOnly` | Repeating a blocked call never makes progress |
| [D-05](#d-05) | 2026-11-24 | `AgentLoop` · `blockedSearchesOnly` | A search that cannot run is just as wasted as a repeated one |
| [D-06](#d-06) | 2026-11-25 | `AgentLoop` · `researchCallsOnly` | A call that cannot run makes no progress |
| [D-07](#d-07) | 2026-11-24 | `AgentLoop` | The evidence-built answer must get its turn first, as it does after a fetch the model asked for |
| [D-08](#d-08) | 2026-11-24 | `AgentLoop` | Run the independent-reports stage whether the app or the model drove the research |
| [D-09](#d-09) | 2026-11-25 | `AgentLoop` | Log the rejected answer and the failed claim, so a rejection can be diagnosed from the log |
| [D-10](#d-10) | 2026-11-25 | `AgentLoop` | The recovery can stop after its search |
| [D-11](#d-11) | 2026-11-25 | `AgentLoop` | Send the earlier conversation plus one prompt holding the passages of each fetched page that bear on the… |
| [D-12](#d-12) | 2026-11-25 | `EvidenceExcerpt` | Picks the passages of a fetched page that bear on the question, so a size limit cuts navigation menus… |
| [D-13](#d-13) | 2026-11-28 | `FactCache` · `ALWAYS_CHANGING` | Questions whose answer changes over time are never cached, even when they look like plain facts |
| [D-14](#d-14) | 2026-11-27 | `GenericVersionEvidenceExtractor` · `isYearOfADate` | A year that ends a date is not a version |
| [D-15](#d-15) | 2026-11-25 | `IntentTypoCorrector` · `VOCABULARY` | "winner" and "champion" decide whether a dated question is about an event after the model's training period |
| [D-16](#d-16) | 2026-11-25 | `ResearchAnswerGuard` | Name each conflicting date and its page |
| [D-17](#d-17) | 2026-11-25 | `ResearchBudget` · `grantConfirmation` | One search and one fetch to confirm a version a trusted page already stated, granted once per question |
| [D-18](#d-18) | 2026-11-25 | `ResearchBudget` | Two fetches and one search for the product's main Wikipedia article, granted once per question |
| [D-19](#d-19) | 2026-11-28 | `ResearchBudget` · `grantBirthDateLookup` | One search and two fetches to find a page that states a full birth date, granted once per question |
| [D-20](#d-20) | 2026-11-24 | `ResearchBudget` · `grantExtraSearch` | One more search for this question, granted once, for the same reason as `grantExtraFetch()` |
| [D-21](#d-21) | 2026-11-24 | `ResearchEnforcementState` · `ANY_URL_PATTERN` | Trailing punctuation is removed with cleanSourceUrl, which keeps a closing parenthesis that has a matching… |
| [D-22](#d-22) | 2026-11-25 | `ResearchEnforcementState` | A fetched page that names its own newer edition on the same site (the "Newer version page:" line WebClient… |
| [D-23](#d-23) | 2026-11-26 | `ResearchRecovery` · `query` | Search the reference site whose infobox states the full date, then fetch from those results |
| [D-24](#d-24) | 2026-11-24 | `ResearchRecovery` | Official evidence first |
| [D-25](#d-25) | 2026-11-25 | `ResearchRecovery` | The independent-reports stage needs a search of its own, so grant one when the model has used both |
| [D-26](#d-26) | 2026-11-25 | `ResearchRecovery` | Never repeat a search whose results are already in the turn |
| [D-27](#d-27) | 2026-11-25 | `ResearchRecovery` · `escapeJson` | From the profile (Java |
| [D-28](#d-28) | 2026-11-25 | `EventResults` · `titleLine` | The page title first |
| [D-29](#d-29) | 2026-11-25 | `EvidenceAnswers` · `wikipediaInfoboxResponse` | Last resort when no second report agreed |
| [D-30](#d-30) | 2026-11-27 | `ReleaseDates` · `releaseDateNote` | The date is taken only from the same page, written next to that version |
| [D-31](#d-31) | 2026-11-28 | `ReleaseDates` · `reportsReleaseDateNote` | Only an explicit statement counts |
| [D-32](#d-32) | 2026-11-25 | `ClaimVerifier` · `numbersOnly` | Plain factual questions ("India Independence day", "Father of computer") get the number check alone |
| [D-33](#d-33) | 2026-11-26 | `ClaimVerifier` | A decimal is one number |
| [D-34](#d-34) | 2026-11-28 | `SourceRanking` · `subject` | Pages about a celebration of the person give the day, not the year |
| [D-35](#d-35) | 2026-11-25 | `SourceRanking` · `titlePriority` | Ranking from the search result's title, where the URL says nothing |
| [D-36](#d-36) | 2026-11-25 | `SourceRanking` | A social-media page yields one line of description, no figures |
| [D-37](#d-37) | 2026-11-28 | `ResearchQueries` · `subject` | A query naming the product the question was recognized as is on topic |
| [D-38](#d-38) | 2026-11-28 | `ResearchQueries` · `profiledVersionTopic` | For a registered product the recovery queries are built from its name instead of the user's wording |
| [D-39](#d-39) | 2026-11-25 | `QuestionClassifier` · `isDatedQuestionAfterCutoff` | "How far away is Voyager 1 from Earth on November 18 2026" |
| [D-40](#d-40) | 2026-11-25 | `QuestionClassifier` | A noun phrase counts too |
| [D-41](#d-41) | 2026-11-25 | `ResponseClassifier` | "I don't have current information about ..." |
| [D-42](#d-42) | 2026-11-25 | `WebFetchConfig` · `WIKIMEDIA_DOMAINS` | Wikimedia sites |
| [D-43](#d-43) | 2026-11-24 | `WebFetchConfig` · `userAgentWithContact` | "JavaAiCli/0.0.1" plus "(you@example.com)" when a contact email is set |
| [D-44](#d-44) | 2026-11-24 | `SearchManager` | The application's search manager |
| [D-45](#d-45) | 2026-11-25 | `WebSearchDirective` | A user's instruction to search the web ("search web", "web search", "search online"), including the typos… |
| [D-46](#d-46) | 2026-11-26 | `WebSearchDirective` · `SEARCH` | Common misspellings of "search", so the directive is removed from the query instead of searched for |
| [D-47](#d-47) | 2026-11-27 | `WebFetchTool` · `RECENT_PAGE_MILLIS` | A page fetched in the last few minutes is reused instead of asking the server again |
| [D-48](#d-48) | 2026-11-28 | `WebFetchTool` · `extractedCopyWhenRefused` | When the server refuses a fetch (HTTP 429/503) and the search API already extracted the page for its… |
| [D-49](#d-49) | 2026-11-24 | `IndependentReports` | The latest stable version as stated by independent, established tech sites, for products whose own pages… |
| [D-50](#d-50) | 2026-11-25 | `IndependentReports` · `NOT_STABLE_BEFORE` | "hit", "ahead of", "before", ... |
| [D-51](#d-51) | 2026-11-28 | `IndependentReports` · `FUTURE_AFTER` | Text saying a release will come later does not confirm that release as stable |
| [D-52](#d-52) | 2026-11-25 | `IndependentReports` | On Wikipedia only the infobox's "Latest release" field counts |
| [D-53](#d-53) | 2026-11-25 | `IndependentReports` · `wikipediaLatestRelease` | The prose on that page ("The latest version, released on June 16, 2026, is Android 17") matched none of… |
| [D-54](#d-54) | 2026-11-23 | `StructuredVersionEvidence` | Finds the current release from the structure of an official page when the page never states it in a sentence |
| [D-55](#d-55) | 2026-11-24 | `StructuredVersionEvidence` · `releaseNewsList` | Release news, in either form |
| [D-56](#d-56) | 2026-11-24 | `StructuredVersionEvidence` · `windowsServicingTable` | learn.microsoft.com/.../windows11-release-information |
| [D-57](#d-57) | 2026-11-25 | `StructuredVersionEvidence` · `title` | The page must BE the C standard |
| [D-58](#d-58) | 2026-11-28 | `VersionProfiles` · `SOURCE_PHRASE` | A leading "as per" / "according to" introduces the source, not the product |
| [D-59](#d-59) | 2026-11-28 | `VersionProfiles` · `misspelledProfile` | The subject, letters only, may differ from a profile's name by one letter (two for names of nine or more… |
| [D-60](#d-60) | 2026-11-25 | `VersionProfiles` · `isVersionScopedUrl` | As `isVersionScopedUrl(String)`, with a dated page more than twelve months older than `today` also counted |
| [D-61](#d-61) | 2026-11-26 | `WebClient` · `retriedAfterTooManyRequests` | Wait as asked (at most 8 s, 3 s when the server does not say) and ask once more |
| [D-62](#d-62) | 2026-11-28 | `ToolExecutor` · `executeToolCalls` | A fetch blocked because the URL is on a site the question cannot trust (not a biographical source for a… |
| [D-63](#d-63) | 2026-11-28 | `ModelText` · `clean` | Model-specific markup (the citation markers of OpenAI's hosted web tool, wrapped in private-use… |
| [D-64](#d-64) | 2026-11-28 | `WebFetchTool` · `extractedCopyWhenRefused` | When a fetch is blocked (HTTP 403) or returns a format this fetcher cannot read (such as a PDF), and the… |
| [D-65](#d-65) | 2026-11-28 | `StructuredVersionEvidence` · `ISO_PUBLISHED` | ISO status words are recognised where a search API joined table cells ("Status: PublishedPublication date:… |
| [D-66](#d-66) | 2026-11-28 | `WebSearchTool` · `execute` | The model may ask for more search results than the configured default, never fewer |
| [D-67](#d-67) | 2026-11-28 | `LtsEvidence` · `LTS_LIST` | A sentence listing the LTS releases ("Java SE 8, 11, 17, 21, and 25 are LTS releases") states the latest LTS |
| [D-68](#d-68) | 2026-11-28 | `ToolExecutor` · `earnsReleasePageFetch` | When the fetch budget is spent, no fetched page established the version, and a search returned the… |
| [D-69](#d-69) | 2026-11-28 | `EvidenceAnswers` · `genericCurrentVersionResponse` | A page on the product's own site that its profile rejects as version evidence (a manual, API docs, an… |
| [D-70](#d-70) | 2026-11-29 | `StructuredVersionEvidence` · `labelledOrDatedRelease` | On a page that is already an eligible official version source, a full x.y.z version that the page labels… |
| [D-71](#d-71) | 2026-11-29 | `ResearchAnswerGuard` · `isTrustedBirthDateSource` | Whether a page may prove a birth date depends on its host, as on every other path |
| [D-72](#d-72) | 2026-11-29 | `ProductTypoCorrector` · `correct` | In a current-version question that names no registered product literally, a word one edit from exactly one… |
| [D-73](#d-73) | 2026-11-29 | `VersionProfiles` · `isSeriesPageUrl` | A path segment "<product>-<N>" marks a page about one release line for registered products too, unless N… |
| [D-74](#d-74) | 2026-11-29 | `VersionOwner` · `belongsToAnotherName` | A version written right after another name, optionally with "language", "runtime", "plugin", "compiler",… |
| [D-75](#d-75) | 2026-11-29 | `NameMatching` · `containsName` | A name token of two to four letters also matches its letters written as initials ("A. P. J.") or as the… |
| [D-76](#d-76) | 2026-11-29 | `AgentLoop` · `recoverRequiredResearch` | When a birth-date question ends research with no page fetched, the reference-site search and its trusted… |
| [D-77](#d-77) | 2026-11-29 | `SearchQueryNormalizer` · `withoutOperators` | Search operators (site:, inurl:, intitle:, filetype:), URLs and domains are removed from a query before… |
| [D-78](#d-78) | 2026-11-29 | `VersionProfile` · `isOwnReleaseSite` | The D-70 rule (a labelled or dated version without the product name beside it) applies only to a page that… |
| [D-79](#d-79) | 2026-11-29 | `AgentLoop` · `withoutToolCallText` | A model reply that is only a tool call written as text is not an answer |

## D-01

**Date:** 2026-11-24  
**Where:** `Agent` · `separateVersionQuestions` — `src/main/java/com/java/ai/cli/agent/Agent.java`

**Rule.** "Java latest version. Python latest version. Rust latest version." asked in one message: each product needs its own research (its own searches, fetches and official pages), so each sentence becomes its own turn. Split only when every sentence is a research question that stands on its own: a current-version question about a product not asked earlier in the message, or a dated current-event question such as "Fifa 2026 worldcup winner". At least one sentence must be a version question. Anything else ("What is Java? Python latest version.") stays one message, because a sentence that is not a research question may depend on the others.

**What happened.** On 2026-11-24 the combined question was searched as one query and only Java was answered.

## D-02

**Date:** 2026-11-25  
**Where:** `AgentLoop` · `factCache` — `src/main/java/com/java/ai/cli/agent/AgentLoop.java`

**Rule.** Plain factual questions on the local model. Its memory gets dates and names wrong, so these are researched with the free search engine, and a verified answer is cached: asking again costs nothing.

**What happened.** Its memory gets dates and names wrong (2026-11-25: "26 August 1947", "Ada Lovelace"), so these are researched with the free search engine, and a verified answer is cached: asking again costs nothing.

## D-03

**Date:** 2026-11-25  
**Where:** `AgentLoop` — `src/main/java/com/java/ai/cli/agent/AgentLoop.java`

**Rule.** Send the earlier conversation and the retry prompt alone; it carries the evidence itself.

**What happened.** Voyager, 2026-11-25: the grounding retry prompt (holding the EarthSky passage with "16.1 billion miles") was appended to the whole turn: system prompt, search results, both pages and the rejected answer, about 35,000 characters, more than num_ctx 8192 holds.

## D-04

**Date:** 2026-11-24  
**Where:** `AgentLoop` · `blockedSearchesOnly` — `src/main/java/com/java/ai/cli/agent/AgentLoop.java`

**Rule.** Repeating a blocked call never makes progress; go straight to the end of the turn, where independent reports are tried.

**What happened.** "Android latest version", 2026-11-24: both searches returned no official page, then qwen2.5-coder:3b repeated the same blocked search for six iterations.

## D-05

**Date:** 2026-11-24  
**Where:** `AgentLoop` · `blockedSearchesOnly` — `src/main/java/com/java/ai/cli/agent/AgentLoop.java`

**Rule.** A search that cannot run is just as wasted as a repeated one.

**What happened.** "C latest version", 2026-11-24 23:54: the same happens with a new query once both searches are used ("search budget exhausted").

## D-06

**Date:** 2026-11-25  
**Where:** `AgentLoop` · `researchCallsOnly` — `src/main/java/com/java/ai/cli/agent/AgentLoop.java`

**Rule.** A call that cannot run makes no progress; write the answer from the fetched pages the first time this happens with the fetch budget spent, or the second time otherwise. Version questions keep their own stages above.

**What happened.** "How far away is Voyager 1 ...", 2026-11-25: after two good NASA fetches, qwen2.5-coder:3b asked to fetch the same page again five times (once blocked by the fetch budget, then as duplicates), until the iteration limit.

## D-07

**Date:** 2026-11-24  
**Where:** `AgentLoop` — `src/main/java/com/java/ai/cli/agent/AgentLoop.java`

**Rule.** The evidence-built answer must get its turn first, as it does after a fetch the model asked for.

**What happened.** Python on 2026-11-24: recovery fetched python.org/downloads (which states Python 3.15.2), but this path went straight back to the 3B model. The evidence step never ran, the model's answer was rejected, and the user got "couldn't verify".

## D-08

**Date:** 2026-11-24  
**Where:** `AgentLoop` — `src/main/java/com/java/ai/cli/agent/AgentLoop.java`

**Rule.** Run the independent-reports stage whether the app or the model drove the research.

**What happened.** Android on 2026-11-24: the model chose its own searches and fetches, fetched source.android.com/docs (no version) and answered from memory. The independent-reports stage only ran when the app drove the research.

## D-09

**Date:** 2026-11-25  
**Where:** `AgentLoop` — `src/main/java/com/java/ai/cli/agent/AgentLoop.java`

**Rule.** Log the rejected answer and the failed claim, so a rejection can be diagnosed from the log.

**What happened.** 2026-11-25: two Voyager answers were rejected and the log did not say what the model wrote or which claim failed, so the cause could not be found.

## D-10

**Date:** 2026-11-25  
**Where:** `AgentLoop` — `src/main/java/com/java/ai/cli/agent/AgentLoop.java`

**Rule.** The recovery can stop after its search: the new results count as evidence, so it never fetches one. Fetch from them now.

**What happened.** 2026-11-25: the search found FIFA's final report, CBS, BBC and NPR, and none was fetched.

## D-11

**Date:** 2026-11-25  
**Where:** `AgentLoop` — `src/main/java/com/java/ai/cli/agent/AgentLoop.java`

**Rule.** Send the earlier conversation plus one prompt holding the passages of each fetched page that bear on the question.

**What happened.** Voyager, 2026-11-25: the whole turn (every tool call, two full pages) does not fit a small local model's context, and Ollama silently drops the start.

## D-12

**Date:** 2026-11-25  
**Where:** `EvidenceExcerpt` — `src/main/java/com/java/ai/cli/agent/EvidenceExcerpt.java`

**Rule.** Picks the passages of a fetched page that bear on the question, so a size limit cuts navigation menus rather than the answer. The synthesis prompts kept the first 4,200 (retry: 3,000) characters, so the model saw only the menu: once it said it could not answer, once it guessed a number and the guard rejected it. The header lines (URL, HTTP status, Title, ...) are always kept. The body is cut into sentences (long runs without punctuation, such as menus, into windows); each scores by the distinct question words it contains, with extra weight for a number with a unit and less for text that does not read as a sentence. The best ones, each with the sentence after it, are returned in page order.

**What happened.** "How far away is Voyager 1 from Earth on November 18 2026", 2026-11-25: NASA's press release is 16,947 characters and its answer ("about 16.1 billion miles") starts at character 9,272, after the site menu.

## D-13

**Date:** 2026-11-28  
**Where:** `FactCache` · `ALWAYS_CHANGING` — `src/main/java/com/java/ai/cli/agent/FactCache.java`

**Rule.** Questions whose answer changes over time are never cached, even when they look like plain facts.

**What happened.** 2026-11-28 project review: "Who is the CEO of Netflix", "How far is Voyager 1 from Earth", "What is the population of India" and "How old is Sachin Tendulkar" all passed as plain facts and would have been replayed for ever.

## D-14

**Date:** 2026-11-27  
**Where:** `GenericVersionEvidenceExtractor` · `isYearOfADate` — `src/main/java/com/java/ai/cli/version/GenericVersionEvidenceExtractor.java`

**Rule.** A year that ends a date is not a version; year-named releases (Windows Server 2025) are not preceded by a month.

**What happened.** developer.android.com/latest-updates, 2026-11-27: "Stable Android 16 June 10, 2025 The latest version of Android is available" gave "Android 2025".

## D-15

**Date:** 2026-11-25  
**Where:** `IntentTypoCorrector` · `VOCABULARY` — `src/main/java/com/java/ai/cli/agent/IntentTypoCorrector.java`

**Rule.** "winner" and "champion" decide whether a dated question is about an event after the model's training period.

**What happened.** "Fifa 2026 worldcup winer" (2026-11-25) got no research and the model answered from 2023 memory ("held in Qatar"). "Fifa 2026 worldcup winer" got no research and the model answered from 2023 memory ("held in Qatar").

## D-16

**Date:** 2026-11-25  
**Where:** `ResearchAnswerGuard` — `src/main/java/com/java/ai/cli/agent/ResearchAnswerGuard.java`

**Rule.** Name each conflicting date and its page: a follow-up question gets no tools, so the model must not have to recall them.

**What happened.** Name each date and its page: a follow-up ("what conflicting?") gets no tools, and on 2026-11-25 the model invented three dates for it.

## D-17

**Date:** 2026-11-25  
**Where:** `ResearchBudget` · `grantConfirmation` — `src/main/java/com/java/ai/cli/agent/ResearchBudget.java`

**Rule.** One search and one fetch to confirm a version a trusted page already stated, granted once per question.

**What happened.** 2026-11-25: Wikipedia's infobox said Android 17, but fetching it used the last fetch, so no confirming report could be fetched.

## D-18

**Date:** 2026-11-25  
**Where:** `ResearchBudget` — `src/main/java/com/java/ai/cli/agent/ResearchBudget.java`

**Rule.** Two fetches and one search for the product's main Wikipedia article, granted once per question: the direct fetch of the address in its profile, and a search plus fetch if that address fails.

**What happened.** 2026-11-25: both searches returned only "Android version history", which has no "Latest release" infobox, never "Android (operating system)", which has one.

## D-19

**Date:** 2026-11-28  
**Where:** `ResearchBudget` · `grantBirthDateLookup` — `src/main/java/com/java/ai/cli/agent/ResearchBudget.java`

**Rule.** One search and two fetches to find a page that states a full birth date, granted once per question.

**What happened.** 2026-11-28 (OpenAI and Ollama Cloud): the model fetched the "Netaji Jayanti" page and a government press release, both giving only "23 January", and the two fetches were gone before the Subhas Chandra Bose article in the same results could be read.

## D-20

**Date:** 2026-11-24  
**Where:** `ResearchBudget` · `grantExtraSearch` — `src/main/java/com/java/ai/cli/agent/ResearchBudget.java`

**Rule.** One more search for this question, granted once, for the same reason as `grantExtraFetch()`: the model can spend both searches on queries that return no official page, and independent reports then need a search of their own.

**What happened.** One more search for this question, granted once, for the same reason as `grantExtraFetch()`: the model can spend both searches on queries that return no official page ("Android official documentation", 2026-11-24), and independent reports then need a search of their own.

## D-21

**Date:** 2026-11-24  
**Where:** `ResearchEnforcementState` · `ANY_URL_PATTERN` — `src/main/java/com/java/ai/cli/agent/ResearchEnforcementState.java`

**Rule.** Trailing punctuation is removed with cleanSourceUrl, which keeps a closing parenthesis that has a matching opening one.

**What happened.** A plain "[),.;]+$" cut https://en.wikipedia.org/wiki/C_(programming_language) to "...language", and the fetch returned 404 (2026-11-24). A plain "[),.;]+$" cut https://en.wikipedia.org/wiki/C_(programming_language) to "...language", and the fetch returned 404.

## D-22

**Date:** 2026-11-25  
**Where:** `ResearchEnforcementState` — `src/main/java/com/java/ai/cli/agent/ResearchEnforcementState.java`

**Rule.** A fetched page that names its own newer edition on the same site (the "Newer version page:" line WebClient adds) makes that address fetchable, as if a search had returned it.

**What happened.** 2026-11-25: the ISO search returned the 2018, 2011, 1999 and 1990 editions of ISO/IEC 9899 but not 2024; the 2018 page links it.

## D-23

**Date:** 2026-11-26  
**Where:** `ResearchRecovery` · `query` — `src/main/java/com/java/ai/cli/agent/ResearchRecovery.java`

**Rule.** Search the reference site whose infobox states the full date, then fetch from those results.

**What happened.** Netaji, 2026-11-26: the only trusted page in the first results ("Netaji Jayanti") gave "23 January" with no year, the other results were blocked as untrusted, and one search was left unused.

## D-24

**Date:** 2026-11-24  
**Where:** `ResearchRecovery` — `src/main/java/com/java/ai/cli/agent/ResearchRecovery.java`

**Rule.** Official evidence first: answer from the pages already fetched before spending another search.

**What happened.** Official evidence first: on 2026-11-24 this stage ran a wasted search for GCC and Spring Boot although releases.html / spring.io already answered.

## D-25

**Date:** 2026-11-25  
**Where:** `ResearchRecovery` — `src/main/java/com/java/ai/cli/agent/ResearchRecovery.java`

**Rule.** The independent-reports stage needs a search of its own, so grant one when the model has used both.

**What happened.** Android, 2026-11-25 18:51: the model had used both searches, so the second round could not search the news sites and ended at once.

## D-26

**Date:** 2026-11-25  
**Where:** `ResearchRecovery` — `src/main/java/com/java/ai/cli/agent/ResearchRecovery.java`

**Rule.** Never repeat a search whose results are already in the turn.

**What happened.** Android, 2026-11-25: the confirming query ("Android 17" stable release ...) is the same at every search number, so the "alternate" repeated it and spent a search on results already seen.

## D-27

**Date:** 2026-11-25  
**Where:** `ResearchRecovery` · `escapeJson` — `src/main/java/com/java/ai/cli/agent/ResearchRecovery.java`

**Rule.** From the profile (Java: Oracle's downloads page names the latest release and the latest LTS together; C: iso.org marks the current edition "Published").

**What happened.** Emacs, 2026-11-25: the searches returned the FSF directory ("30.2 (stable)", out of date: 31.1 came out 2026-08-24), Wikipedia and a blog, never gnu.org/software/emacs, which lists releases newest first.

## D-28

**Date:** 2026-11-25  
**Where:** `EventResults` · `titleLine` — `src/main/java/com/java/ai/cli/agent/answer/EventResults.java`

**Rule.** The page title first: extracted body text has no punctuation between blocks, so "...Champions in New York New Jersey Spain claim second FIFA World Cup title" gave "New Jersey Spain". The title ("Spain crowned FIFA World Cup 2026 Champions in New York New Jersey") names the team cleanly.

**What happened.** The page title first: extracted body text has no punctuation between blocks, so "...Champions in New York New Jersey Spain claim second FIFA World Cup title" gave "New Jersey Spain" (inside.fifa.com, 2026-11-25).

## D-29

**Date:** 2026-11-25  
**Where:** `EvidenceAnswers` · `wikipediaInfoboxResponse` — `src/main/java/com/java/ai/cli/agent/answer/EvidenceAnswers.java`

**Rule.** Last resort when no second report agreed: Wikipedia's infobox "Latest release" field, said plainly to be a single source.

**What happened.** The user chose this order on 2026-11-25: two agreeing sources first, Wikipedia's infobox only if none is found.

## D-30

**Date:** 2026-11-27  
**Where:** `ReleaseDates` · `releaseDateNote` — `src/main/java/com/java/ai/cli/agent/answer/ReleaseDates.java`

**Rule.** The date is taken only from the same page, written next to that version.

**What happened.** "Emacs latest version release date", 2026-11-27: the answer gave the version and dropped the date, though the history page says "2026-08-24 - Emacs 31.1 released".

## D-31

**Date:** 2026-11-28  
**Where:** `ReleaseDates` · `reportsReleaseDateNote` — `src/main/java/com/java/ai/cli/agent/answer/ReleaseDates.java`

**Rule.** Only an explicit statement counts: the infobox's latest-release date, or "<product> <version> is the current/latest version ... released on <date>" on a trusted page. A nearby date is not enough: news articles about a release are full of beta dates.

**What happened.** "Android latest version release date", 2026-11-28: the answer rested on news reports and gave no date, though Wikipedia's version history, fetched in the same turn, says "Android 17 is the current version of Android, released on June 16, 2026".

## D-32

**Date:** 2026-11-25  
**Where:** `ClaimVerifier` · `numbersOnly` — `src/main/java/com/java/ai/cli/agent/evidence/ClaimVerifier.java`

**Rule.** Plain factual questions ("India Independence day", "Father of computer") get the number check alone.

**What happened.** 2026-11-25: after fetching Wikipedia's Independence Day page the local model answered "25 January 1897", Netaji's date from the previous question, and nothing checked it.

## D-33

**Date:** 2026-11-26  
**Where:** `ClaimVerifier` — `src/main/java/com/java/ai/cli/agent/evidence/ClaimVerifier.java`

**Rule.** A decimal is one number. Versions (two or more points) are checked above.

**What happened.** Voyager, 2026-11-26: "1.61 billion miles (2.59 billion km)" passed because, split at the point, "1" and "61" each occur on NASA's page ("61,155 kph"); the page says 16.1 and 25.9.

## D-34

**Date:** 2026-11-28  
**Where:** `SourceRanking` · `subject` — `src/main/java/com/java/ai/cli/agent/evidence/SourceRanking.java`

**Rule.** Pages about a celebration of the person give the day, not the year.

**What happened.** Netaji, 2026-11-28: the "Netaji Jayanti" article and a PIB press release about "Parakram Diwas" outranked the Subhas Chandra Bose article.

## D-35

**Date:** 2026-11-25  
**Where:** `SourceRanking` · `titlePriority` — `src/main/java/com/java/ai/cli/agent/evidence/SourceRanking.java`

**Rule.** Ranking from the search result's title, where the URL says nothing.

**What happened.** 2026-11-25: for "C latest version" the app fetched two C++ standard pages (ISO/IEC 14882, iso.org/standard/79358 and 83626) before the C one, and had no fetch left for the 2024 edition the C page links to.

## D-36

**Date:** 2026-11-25  
**Where:** `SourceRanking` — `src/main/java/com/java/ai/cli/agent/evidence/SourceRanking.java`

**Rule.** A social-media page yields one line of description, no figures. (Birth-date questions already scored these -100 below.)

**What happened.** Voyager, 2026-11-25 18:52: recovery fetched a NOVA Facebook post ahead of NASA, EarthSky and CNN.

## D-37

**Date:** 2026-11-28  
**Where:** `ResearchQueries` · `subject` — `src/main/java/com/java/ai/cli/agent/query/ResearchQueries.java`

**Rule.** A query naming the product the question was recognized as is on topic.

**What happened.** "Springbot latest version", 2026-11-28: the model corrected the typo and searched "Spring Boot ...", which shares no word with the question, so its query was replaced by the typo and every engine returned unrelated pages.

## D-38

**Date:** 2026-11-28  
**Where:** `ResearchQueries` · `profiledVersionTopic` — `src/main/java/com/java/ai/cli/agent/query/ResearchQueries.java`

**Rule.** For a registered product the recovery queries are built from its name instead of the user's wording.

**What happened.** 2026-11-28: "Android latest version release dtae" put the typo into every recovery query, so the news search returned Android 15 and 16 pages; "... as per Emacs download page?" searched the whole sentence.

## D-39

**Date:** 2026-11-25  
**Where:** `QuestionClassifier` · `isDatedQuestionAfterCutoff` — `src/main/java/com/java/ai/cli/agent/question/QuestionClassifier.java`

**Rule.** "How far away is Voyager 1 from Earth on November 18 2026": a question about a specific date after the model's training period needs research, whatever the topic. Writing tasks that merely mention a date ("write a reminder for December 5 2026") are not questions and are left alone.

**What happened.** On 2026-11-25 it was answered three times from 2023 memory ("13.05 billion km") because no event word ("winner", "result") was present.

## D-40

**Date:** 2026-11-25  
**Where:** `QuestionClassifier` — `src/main/java/com/java/ai/cli/agent/question/QuestionClassifier.java`

**Rule.** A noun phrase counts too; only writing tasks are excluded.

**What happened.** A noun phrase counts too ("Voyager 1 distance on November 19 2026", 2026-11-25); only writing tasks are excluded.

## D-41

**Date:** 2026-11-25  
**Where:** `ResponseClassifier` — `src/main/java/com/java/ai/cli/agent/question/ResponseClassifier.java`

**Rule.** "I don't have current information about ..."

**What happened.** "I don't have current information about ..." (Voyager, 2026-11-25)

## D-42

**Date:** 2026-11-25  
**Where:** `WebFetchConfig` · `WIKIMEDIA_DOMAINS` — `src/main/java/com/java/ai/cli/config/WebFetchConfig.java`

**Rule.** Wikimedia sites. So the email goes only to these sites, which require it; every other site gets the plain user agent and never sees the address.

**What happened.** On 2026-11-25 Wikipedia answered 403 without a contact email in the User-Agent and 200 with one, while oracle.com answered 403 with the email and 200 without.

## D-43

**Date:** 2026-11-24  
**Where:** `WebFetchConfig` · `userAgentWithContact` — `src/main/java/com/java/ai/cli/config/WebFetchConfig.java`

**Rule.** "JavaAiCli/0.0.1" plus "(you@example.com)" when a contact email is set. Anything that is not a plain email address is ignored, so a value from .env can never inject other header text.

**What happened.** Wikipedia refuses clients that give no contact: on 2026-11-24 every variant with a URL as contact got 403 and "JavaAiCli/0.0.1 (email)" got 200.

## D-44

**Date:** 2026-11-24  
**Where:** `SearchManager` — `src/main/java/com/java/ai/cli/search/SearchManager.java`

**Rule.** The application's search manager: the scraped engines plus every keyed search API whose key is present (TAVILY_API_KEY, BRAVE_SEARCH_API_KEY in .env or the environment). Without keys it behaves exactly like `SearchManager(SearchConfig)`.

**What happened.** Why: on 2026-11-24 Google answered with challenge pages and HTTP 429, DuckDuckGo with HTTP 403, Bing with unrelated pages, and SearXNG only sometimes, so Spring Boot, Java LTS and FIFA questions failed before any page was fetched.

## D-45

**Date:** 2026-11-25  
**Where:** `WebSearchDirective` — `src/main/java/com/java/ai/cli/search/WebSearchDirective.java`

**Rule.** A user's instruction to search the web ("search web", "web search", "search online"), including the typos people make typing it fast. It authorises research, and it is not part of what to search for.

**What happened.** 2026-11-25: "Father of computer. web search" was answered from memory ("Ada Lovelace") because only "search web" was recognised; "Rust latest version. eb earch" sent "eb earch" to the search engines, which found a 2020 Rust blog post.

## D-46

**Date:** 2026-11-26  
**Where:** `WebSearchDirective` · `SEARCH` — `src/main/java/com/java/ai/cli/search/WebSearchDirective.java`

**Rule.** Common misspellings of "search", so the directive is removed from the query instead of searched for.

**What happened.** "serch web", 2026-11-26, was searched for as part of the query.

## D-47

**Date:** 2026-11-27  
**Where:** `WebFetchTool` · `RECENT_PAGE_MILLIS` — `src/main/java/com/java/ai/cli/tool/search/WebFetchTool.java`

**Rule.** A page fetched in the last few minutes is reused instead of asking the server again.

**What happened.** Emacs, 2026-11-27: gnu.org/software/emacs/history.html was fetched at 21:13:27 for "Emacs latest version" and again 25 seconds later for "... release date"; gnu.org answered HTTP 429 to the second fetch and its retry.

## D-48

**Date:** 2026-11-28  
**Where:** `WebFetchTool` · `extractedCopyWhenRefused` — `src/main/java/com/java/ai/cli/tool/search/WebFetchTool.java`

**Rule.** When the server refuses a fetch (HTTP 429/503) and the search API already extracted the page for its results, use that extracted copy and say so in the output.

**What happened.** gnu.org, 2026-11-28 09:55: HTTP 429 to all three Emacs pages, before this session had fetched any of them. The search API had read history.html for its results; that copy is used, and the output says so.

## D-49

**Date:** 2026-11-24  
**Where:** `IndependentReports` — `src/main/java/com/java/ai/cli/version/IndependentReports.java`

**Rule.** The latest stable version as stated by independent, established tech sites, for products whose own pages do not say it. One report is never enough. At least two different sites must name the same version, and it must be the highest stable version any fetched site names, so a single wrong or premature article cannot decide the answer. Beta, preview and developer releases are not stable releases.

**What happened.** Android on 2026-11-24: developer.android.com still showed Android 17 as "Beta" and the security bulletins name no current version, while news sites reported Android 17 stable.

## D-50

**Date:** 2026-11-25  
**Where:** `IndependentReports` · `NOT_STABLE_BEFORE` — `src/main/java/com/java/ai/cli/version/IndependentReports.java`

**Rule.** "hit", "ahead of", "before", ...: a release still to come.

**What happened.** 2026-11-25: an Android Authority beta article ("Google scrambles to get things ready to hit stable Android 17", June 1, before the release) was counted as confirming stable Android 17.

## D-51

**Date:** 2026-11-28  
**Where:** `IndependentReports` · `FUTURE_AFTER` — `src/main/java/com/java/ai/cli/version/IndependentReports.java`

**Rule.** Text saying a release will come later does not confirm that release as stable.

**What happened.** 2026-11-28: Android Authority's "Android 17 release date: The next major update is coming soon!" (February 2026, about Beta 1) was counted as confirming stable Android 17 from "here's when the stable Android 17 release will arrive".

## D-52

**Date:** 2026-11-25  
**Where:** `IndependentReports` — `src/main/java/com/java/ai/cli/version/IndependentReports.java`

**Rule.** On Wikipedia only the infobox's "Latest release" field counts.

**What happened.** Its article text and reference list quote old headlines: "Android 4.1.2 rolling out for Nexus 7" (2012), cited on "Android version history", was read as the current release on 2026-11-25.

## D-53

**Date:** 2026-11-25  
**Where:** `IndependentReports` · `wikipediaLatestRelease` — `src/main/java/com/java/ai/cli/version/IndependentReports.java`

**Rule.** The prose on that page ("The latest version, released on June 16, 2026, is Android 17") matched none of the news patterns, so Wikipedia never counted as a source before. Only wikipedia.org, only the "Latest release" field (not "Latest preview"), and only when the product name is in it.

**What happened.** The "Latest release" line of a Wikipedia article's infobox, as the app's text extraction renders it: "Latest release Android 17 / June 16, 2026 ; 5 months ago" (captured 2026-11-25 from en.wikipedia.org/wiki/Android_(operating_system)).

## D-54

**Date:** 2026-11-23  
**Where:** `StructuredVersionEvidence` — `src/main/java/com/java/ai/cli/version/StructuredVersionEvidence.java`

**Rule.** Finds the current release from the structure of an official page when the page never states it in a sentence. The sentence-based checks require wording such as "JDK 27 is the current feature release". Real official pages usually communicate the same fact through layout instead: Current-versions list: Oracle's JDK release-notes index has the heading "Current Java SE Versions:" followed by "JDK 27 ... JDK 25 ... The newest date can be a patch for an older line (13.5), so the highest released version is used. Current-release label: microsoft.com/software-download/windows11 shows "(Current release: Windows 11 2026 Update l Version 26H2)". Download button: python.org/downloads shows "Download Python 3.15.2" with no "latest" wording anywhere on the page. ISO status: iso.org marks the current edition of a standard "Published" and superseded editions "Withdrawn". ISO/IEC 9899:2024 is C23.  Safety rules shared by every pattern: the page must be one of the product's own sources (registered version source, or plausibly official for an unregistered product), it must not be a single-release-line page, preview versions are ignored, and the news rule needs at least two release entries so that one old announcement can never count as "latest".

**What happened.** Real official pages usually communicate the same fact through layout instead (verified against the pages fetched on 2026-11-23): Current-versions list: Oracle's JDK release-notes index has the heading "Current Java SE Versions:" followed by "JDK 27 ... JDK 21 ..."; older lines are listed under "Java SE Versions in sustaining support:". Project-page heading: spring.io/projects/spring-boot shows "Spring Boot 4.2.0" as its heading; the "CURRENT GA" labels are drawn by JavaScript and are not in the HTML. Release-news list: gcc.gnu.org lists "GCC 16.2 released [2026-08-07]", "GCC 13.5 released [2026-09-11]", ...

## D-55

**Date:** 2026-11-24  
**Where:** `StructuredVersionEvidence` · `releaseNewsList` — `src/main/java/com/java/ai/cli/version/StructuredVersionEvidence.java`

**Rule.** Release news, in either form: "GCC 16.2 released [2026-08-..]", "Product X.Y is now available" "Announcing Rust 1.100.0" An archive page is never used: gcc.gnu.org/news.html starts with a "More current news" link and its newest entry is GCC 15.1 from 2025, so it made an old release look current.

**What happened.** Release news, in either form: "GCC 16.2 released [2026-08-..]", "Product X.Y is now available" "Announcing Rust 1.100.0" (blog.rust-lang.org/releases/, as your app fetched it on 2026-11-24) An archive page is never used: gcc.gnu.org/news.html starts with a "More current news" link and its newest entry is GCC 15.1 from 2025, so it made an old release look current.

## D-56

**Date:** 2026-11-24  
**Where:** `StructuredVersionEvidence` · `windowsServicingTable` — `src/main/java/com/java/ai/cli/version/StructuredVersionEvidence.java`

**Rule.** learn.microsoft.com/.../windows11-release-information: the table under "Windows 11 current versions by servicing option" has one row per version, for example "26H2 | General Availability Channel | 2026-09-29 | ...". The newest General Availability version is the answer (26H2 beats 26H1, which is a release for new devices only). The LTSC table that follows is excluded.

**What happened.** The page was fetched for "Windows latest version" on 2026-11-24 and no rule read it, so the model's answer was the only candidate and it was rejected.

## D-57

**Date:** 2026-11-25  
**Where:** `StructuredVersionEvidence` · `title` — `src/main/java/com/java/ai/cli/version/StructuredVersionEvidence.java`

**Rule.** The page must BE the C standard: its title has to start with "ISO/IEC 9899:YYYY". Amendments and corrigenda ("ISO/IEC 9899:1990/Amd 1:1995") are not editions and are rejected too.

**What happened.** Matching the number anywhere in the text answered "C17" from the C++ standard's page (iso.org/standard/83626.html, ISO/IEC 14882:2024, status Published), which cites ISO/IEC 9899:2018 as a reference (2026-11-25). Matching the number anywhere in the text answered "C17" from the C++ standard's page (iso.org/standard/83626.html, ISO/IEC 14882:2024, status Published), which cites ISO/IEC 9899:2018 as a reference.

## D-58

**Date:** 2026-11-28  
**Where:** `VersionProfiles` · `SOURCE_PHRASE` — `src/main/java/com/java/ai/cli/version/VersionProfiles.java`

**Rule.** A leading "as per" / "according to" introduces the source, not the product.

**What happened.** "What is the latest version as per Emacs download page?", 2026-11-28: the subject came out as "per emacs", so no profile matched and none of the Emacs steps ran.

## D-59

**Date:** 2026-11-28  
**Where:** `VersionProfiles` · `misspelledProfile` — `src/main/java/com/java/ai/cli/version/VersionProfiles.java`

**Rule.** The subject, letters only, may differ from a profile's name by one letter (two for names of nine or more letters): a wrong, missing, extra or swapped letter. Names under five letters (Go, Rust, Java) are not matched this way, and the first letter must agree, so "locker" is not Docker.

**What happened.** "Springbot latest version" and "Latest Springbioot version", 2026-11-28: no profile matched, so none of the Spring Boot steps ran.

## D-60

**Date:** 2026-11-25  
**Where:** `VersionProfiles` · `isVersionScopedUrl` — `src/main/java/com/java/ai/cli/version/VersionProfiles.java`

**Rule.** As `isVersionScopedUrl(String)`, with a dated page more than twelve months older than `today` also counted: an announcement from /2020/12/31/ says which release was new then, not now.

**What happened.** 2026-11-25: "Rust latest version. eb earch" found blog.rust-lang.org/2020/12/31/Rust-1.49.0/, and "Rust 1.49.0 is the latest current release" was accepted.

## D-61

**Date:** 2026-11-26  
**Where:** `WebClient` · `retriedAfterTooManyRequests` — `src/main/java/com/java/ai/cli/web/WebClient.java`

**Rule.** Wait as asked (at most 8 s, 3 s when the server does not say) and ask once more.

**What happened.** gnu.org, 2026-11-26: four fetches within half a minute; the second to fourth answered 429 Too Many Requests, including the page listing Emacs releases.

## D-62

**Date:** 2026-11-28  
**Where:** `ToolExecutor` · `executeToolCalls` — `src/main/java/com/java/ai/cli/agent/ToolExecutor.java`

**Rule.** A fetch blocked because the URL is on a site the question cannot trust (not a biographical source for a birth date, not official for an official-source request) marks the last search as failed, which allows one different search.

**What happened.** In the 14:06 local run of "Netaji birthday" the only result was on an untrusted site, so its fetch was blocked; the budget then refused the model's second search seven times because no fetch had happened, and the turn ended without evidence.

## D-63

**Date:** 2026-11-28  
**Where:** `ModelText` · `clean` — `src/main/java/com/java/ai/cli/model/ModelText.java`

**Rule.** Model-specific markup (the citation markers of OpenAI's hosted web tool, wrapped in private-use characters) is removed from every model response before any check reads it, and private-use characters are dropped from streamed chunks.

**What happened.** In the 17:04 run with gpt-6-luna, "Who won the FIFA World Cup 2026?" ended "... in the final on 19 July 2026. citeturn?": the model emitted its own web-tool citation marker although it had used this application's tools, and the terminal showed the private-use characters as "?". The application already appends a source list generated from the fetched pages.

## D-64

**Date:** 2026-11-28  
**Where:** `WebFetchTool` · `extractedCopyWhenRefused` — `src/main/java/com/java/ai/cli/tool/search/WebFetchTool.java`

**Rule.** When a fetch is blocked (HTTP 403) or returns a format this fetcher cannot read (such as a PDF), and the search API already extracted that same URL, use the extracted copy, labelled with its provider and the reason, as for HTTP 429/503 (D-48).

**What happened.** In the 17:58 run of "C latest version" with gpt-6-luna, iso.org answered HTTP 403 to both fetches and the other official result, WG14's N3220, was a PDF. No fetch succeeded, so the answer was refused, although Tavily had already extracted the ISO page, which states "Status: Published", edition 5, 2024-10, and that ISO/IEC 9899:2018 is withdrawn.

## D-65

**Date:** 2026-11-28  
**Where:** `StructuredVersionEvidence` · `ISO_PUBLISHED` — `src/main/java/com/java/ai/cli/version/StructuredVersionEvidence.java`

**Rule.** ISO status words are recognised where a search API joined table cells ("Status: PublishedPublication date: 2024-10Stage: ..."): the word may end at a word boundary or where a capitalised word starts.

**What happened.** In the 18:03 run of "C latest version", after D-64 the fetches of iso.org succeeded from Tavily's extracted copies, but the answer was still refused: Tavily's text runs the cells of ISO's "General information" table together, so "Status: Published" was followed by "Publication" with no space and the status rule (which required a word boundary) found no published edition.

## D-66

**Date:** 2026-11-28  
**Where:** `WebSearchTool` · `execute` — `src/main/java/com/java/ai/cli/tool/search/WebSearchTool.java`

**Rule.** The model may ask for more search results than the configured default, never fewer.

**What happened.** In the 18:21 evaluation, qwen2.5-coder:3b sent "maxResults": 1 with nearly every search, so each search returned one result, usually a tutorial or blog rather than the official page. Java LTS, Python and Spring Boot were refused for want of an official URL, and Netaji's birth date for want of a reputable source.

## D-67

**Date:** 2026-11-28  
**Where:** `LtsEvidence` · `LTS_LIST` — `src/main/java/com/java/ai/cli/version/LtsEvidence.java`

**Rule.** A sentence listing the LTS releases ("Java SE 8, 11, 17, 21, and 25 are LTS releases") states the latest LTS: the highest listed version. A planned release in another sentence does not count.

**What happened.** In the 18:23 evaluation, glm-5.3-flash fetched Oracle's Java SE Support Roadmap for "latest LTS java version". The page lists the LTS releases but has no "is the latest LTS release" sentence, so the LTS reader found nothing, and the model's right answer (Java 25) was refused over dates it added.

## D-68

**Date:** 2026-11-28  
**Where:** `ToolExecutor` · `earnsReleasePageFetch` — `src/main/java/com/java/ai/cli/agent/ToolExecutor.java`

**Rule.** When the fetch budget is spent, no fetched page established the version, and a search returned the product's own release page that is not about one release line, one more fetch is granted for that page, once per question.

**What happened.** In the 18:24 evaluation, glm-5.3-flash spent both fetches for "Spring Boot latest version" on a 2025 milestone post and the 2.1.1 reference docs; its second search then returned the 4.2.0 announcement, and the fetch was refused as over budget.

## D-69

**Date:** 2026-11-28  
**Where:** `EvidenceAnswers` · `genericCurrentVersionResponse` — `src/main/java/com/java/ai/cli/agent/answer/EvidenceAnswers.java`

**Rule.** A page on the product's own site that its profile rejects as version evidence (a manual, API docs, an archive) is not used for an answer built from the fetched pages.

**What happened.** In the 18:22 evaluation, the only page qwen2.5-coder:3b fetched for "Emacs latest version" was the FAQ of the development manual, which calls the development build "31.1.50" the current version. The answer built from it named 31.1.50; the final check refused it, and the turn ended before the official search.

## D-70

**Date:** 2026-11-29  
**Where:** `StructuredVersionEvidence` · `labelledOrDatedRelease` — `src/main/java/com/java/ai/cli/version/StructuredVersionEvidence.java`

**Rule.** On a page that is already an eligible official version source, a full x.y.z version that the page labels as latest or current, or dates as released, is evidence even without the product name beside it; the highest such version wins. Two-part numbers, preview or planned versions, preview labels and news archives never count, and the rule runs after every product-named rule.

**What happened.** In the 2026-11-29 held-out evaluation, Kotlin, Gradle, Maven, Node.js and Kubernetes were refused by all three models. Each official page stated the answer ("1.37 Latest Release: 1.37.2", "v26.13.1 Latest LTS", "2.4.21 Released: October 8, 2026", "9.9.3 Latest", "Apache Maven 3.10.2 is the latest release"), but every structural rule required "<product> <version>". The loose sentence extractor answered instead and read the wrong numbers (Kotlin 2.4, Maven 2.0, Node.js 8, Kubernetes 1.37); the final guard rejected all four, so the turns were refused rather than wrong.

## D-71

**Date:** 2026-11-29  
**Where:** `ResearchAnswerGuard` · `isTrustedBirthDateSource` — `src/main/java/com/java/ai/cli/agent/ResearchAnswerGuard.java`

**Rule.** Whether a page may prove a birth date depends on its host, as on every other path; http and https are both accepted.

**What happened.** In the 2026-11-29 held-out evaluation, "APJ Abdul Kalam birthday" was refused by all three models. The search returned presidentofindia.nic.in and presidentofindia.gov.in, both trusted, as http:// URLs, and the https-only check blocked the Government of India's own pages.

## D-72

**Date:** 2026-11-29  
**Where:** `ProductTypoCorrector` · `correct` — `src/main/java/com/java/ai/cli/agent/ProductTypoCorrector.java`

**Rule.** In a current-version question that names no registered product literally, a word one edit from exactly one product name (two for names of nine or more letters), with the same first letter and not a protected English word, is rewritten to that name before any research, so the search queries and the relevance filter see the real name.

**What happened.** In the 2026-11-29 held-out evaluation, "latset jva verison" was refused by all three models. The intent words were corrected but "jva" was not (D-59 skips names under five letters, and only ever set the subject, not the text). Every query carried "jva"; the relevance filter rejected javaalmanac.io, oracle.com and jdk.java.net for missing it and kept the homepage of JVA Consulting Engineers.

## D-73

**Date:** 2026-11-29  
**Where:** `VersionProfiles` · `isSeriesPageUrl` — `src/main/java/com/java/ai/cli/version/VersionProfiles.java`

**Rule.** A path segment "<product>-<N>" marks a page about one release line for registered products too, unless N is part of the product's own name (its extraSubjectWords: Windows 11, Python 3). The final guard applies the same rule through VersionProfile.isVersionScoped.

**What happened.** In the second 2026-11-29 held-out run, qwen2.5-coder:3b fetched gradle.org/whats-new/gradle-9/ and the answer was "Gradle 2.2", graded wrong. The series rule skipped every registered product because "windows-11" is a product page, and Gradle's profile lists no scoped URLs.

## D-74

**Date:** 2026-11-29  
**Where:** `VersionOwner` · `belongsToAnotherName` — `src/main/java/com/java/ai/cli/version/VersionOwner.java`

**Rule.** A version written right after another name, optionally with "language", "runtime", "plugin", "compiler", "api", "sdk" or "version" between, belongs to that name and is not evidence for the product asked about. Both the sentence extractor and the final guard apply it.

**What happened.** The page in D-73 says "Gradle 9 embeds the latest stable release of the Kotlin 2.2.x runtime and uses Kotlin language version 2.2". The product, "latest stable release" and the number were close together, so the answer builder produced Gradle 2.2 and the guard accepted it: the only wrong answer in the run.

## D-75

**Date:** 2026-11-29  
**Where:** `NameMatching` · `containsName` — `src/main/java/com/java/ai/cli/source/NameMatching.java`

**Rule.** A name token of two to four letters also matches its letters written as initials ("A. P. J.") or as the first letters of consecutive words ("Avul Pakir Jainulabdeen"); the search filter and the birth-date check both use it. A period after an initial or an honorific (Dr., Prof., St., ...) does not end the sentence that ties a birth date to a name.

**What happened.** After D-71, "APJ Abdul Kalam birthday" was still refused by every model. The search filter dropped "A. P. J. Abdul Kalam - Wikipedia" for missing the token "apj"; the Government of India's profile spells the name out, and its sentence "Born on 15th October 1931 at Rameswaram in Tamil Nadu, Dr. Avul Pakir Jainulabdeen Abdul Kalam" was cut at "Dr.", leaving the date without the name.

## D-76

**Date:** 2026-11-29  
**Where:** `AgentLoop` · `recoverRequiredResearch` — `src/main/java/com/java/ai/cli/agent/AgentLoop.java`

**Rule.** When a birth-date question ends research with no page fetched, the reference-site search and its trusted fetches (D-23) run before the turn gives up; they used to run only after a successful fetch.

**What happened.** In the third 2026-11-29 held-out run, "When was Ada Lovelace born?" was refused by glm-5.3-flash and gpt-6-luna. Tavily returned fandom.com, kiddle.co, adacore.com and medium.com; the fetch of the first was blocked as untrusted, and the turn ended "no reputable source was successfully fetched" with one of its two searches unused. It had passed the run before only because that search also returned Wikipedia.

## D-77

**Date:** 2026-11-29  
**Where:** `SearchQueryNormalizer` · `withoutOperators` — `src/main/java/com/java/ai/cli/search/SearchQueryNormalizer.java`

**Rule.** Search operators (site:, inurl:, intitle:, filetype:), URLs and domains are removed from a query before its words are compared with results; the search tool's birth-date filter and SearchManager's relevance filter share this one function.

**What happened.** After D-76, the reference-site search "site:en.wikipedia.org Ada Lovelace born" ran, Tavily found 5 results, and the birth-date filter in the search tool dropped all of them: it required the words "site", "en" and "org" in each result. SearchManager already stripped operators; this second filter did not, so every site: search for a birth date had come back empty. The D-76 test had passed because it scripted the search tool's output and so skipped this filter.

## D-78

**Date:** 2026-11-29  
**Where:** `VersionProfile` · `isOwnReleaseSite` — `src/main/java/com/java/ai/cli/version/VersionProfile.java`

**Rule.** The D-70 rule (a labelled or dated version without the product name beside it) applies only to a page that can only be about the product: a version source's exact host, a docs host, or a GitHub repository the profile names, never a community host (forum, discuss, community, ...). Other rules keep the broader version-source check.

**What happened.** In the second held-out run, gpt-6-luna was told "Docker 26.1.1" from a forums.docker.com thread and "Docker 5.8.1" from github.com/docker/compose/releases, both through D-70, and the final guard accepted them because it applies the same rule. The profile's "docker.com" covers every subdomain and "github.com/docker/" every repository of the organisation; that was harmless only while every rule also required the product's name beside the version.

## D-79

**Date:** 2026-11-29  
**Where:** `AgentLoop` · `withoutToolCallText` — `src/main/java/com/java/ai/cli/agent/AgentLoop.java`

**Rule.** A model reply that is only a tool call written as text is not an answer: the model is asked once more for plain text, and a second such reply is treated as no answer.

**What happened.** In the second held-out run, qwen2.5-coder:3b answered "Who discovered penicillin?", the Apollo 11 landing date and the 2011 Cricket World Cup final with {"name": "web_search", "arguments": {...}} followed by the source list. Asked for its answer with no tools offered, it wrote a tool call; the provider parses that form only when tools are offered, so it came back as the answer.
