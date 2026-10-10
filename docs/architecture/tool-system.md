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