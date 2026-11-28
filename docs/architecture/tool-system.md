# Tool System

The tool system provides a common abstraction for capabilities that can be
invoked by the AI agent.

## Architecture

```text
                    ChatModel
                        |
                        v
                     ToolCall
                        |
                        v
                  ToolRegistry
                        |
          +-------------+-------------+
          |             |             |
          v             v             v
     WebSearch      WebFetch      WebCrawler
          |             |             |
          +-------------+-------------+
                        |
                        v
                   ToolResult
                        |
                        v
                    Agent Loop
## Packages

| Type | Package | Why there |
|---|---|---|
| `ToolCall`, `ToolResult`, `ToolDefinition` | `model` | They are part of the message protocol between the agent and the model, so the model layer needs them without depending on any tool. |
| `Tool`, `ToolRegistry`, `AgentContext` | `tool` | The tool contract, the registry, and the permission policy that decides which tools a context may run. |
| `WebSearchTool`, `WebFetchTool` | `tool.search` | Adapters over `search.SearchManager` and `web.WebClient`. |
| `WebCrawlerTool` | `tool.crawler` | Bounded same-site crawl. |
| `DefaultToolRegistry` | `tool` | Builds the standard registry. |

Policy that depends on the question (which URLs may be fetched, the search and fetch budget) is not in the tools: it is in `agent.ToolExecutor` and `agent.ResearchEnforcementState`, so a tool stays a plain adapter that can be recorded and replayed (`eval.Cassette`).
