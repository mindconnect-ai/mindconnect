---
title: How it compares
sidebar_label: vs LangChain4j, Spring AI, ADK
sidebar_position: 3
description: Mindconnect next to LangChain4j, Spring AI and Google's Agent Development Kit for Java — what each offers for agents, sessions, approvals, MCP and persistence, and when to choose which.
---

# How it compares

:::note As of 1 December 2026
The statements about other projects were checked against their documentation
and release pages on 1 December 2026 (LangChain4j 1.24.1, Spring AI 2.1.0,
ADK for Java 1.16.0). They move fast; follow the links for the current state.
"Not verified" means we found no primary source either way.
:::

Mindconnect is an agent SDK for Java: a turn loop, sessions, sub-agents,
approvals and a runtime that reads its set-up from directories, in levels you
can enter separately (see [Choose your level](./choose-your-level.md)). LangChain4j and
Spring AI are general LLM integration libraries that also offer agent
building blocks; Google's Agent Development Kit (ADK) for Java is an agent
framework centred on Gemini and Google Cloud. All four are Apache-2.0.

## Side by side

| | **Mindconnect** | **LangChain4j** | **Spring AI** | **ADK for Java** |
|---|---|---|---|---|
| Main agent abstraction | `AgentLoopBuilder`, `SessionRuntimeBuilder`, `DirectorySessionRuntimeBuilder`, `ManagementRuntimeBuilder` | `AiServices`; multi-agent in `langchain4j-agentic` (marked experimental) [1] | `ChatClient` with the tool loop in an advisor; no `Agent` type in core [2] | `LlmAgent`, `Runner`, `App`, plus a graph workflow engine [3] |
| Sessions and memory | sessions with their messages; memory strategies `window`, `compact`, `full`, `none` | `ChatMemory` per memory id, `ChatMemoryStore` SPI [4] | `SessionService` (event log, compaction, recall) new in 2.1; `ChatMemory` deprecated [5] | `SessionService` with in-memory and Vertex AI in core, Firestore in contrib [6] |
| Session persistence | memory, files, Postgres; own store via `SessionRepository` | about 15 chat-memory stores (Redis, MongoDB, SQL, Cassandra, …) [7] | JDBC (PostgreSQL, MySQL, MariaDB, SQL Server, H2); more announced [5] | Vertex AI, Firestore; `DatabaseSessionService` not listed for Java [8] |
| Sub-agents | `run_agent`, `run_agents`, `send_to_agent`; each sub-agent in a session of its own, in the foreground or background | sequential, loop, parallel, conditional, supervisor and more in the agentic module [1] | not in core; sub-agents in the community project `spring-ai-agent-utils` [9] | `SequentialAgent`, `ParallelAgent`, `LoopAgent`, sub-agent transfer, agent as tool [3] |
| Tool approval (human in the loop) | a tool declares it changes things and asks by default; permission rules from code, settings files and a company source, strongest wins; approvals of a whole session tree, with a time limit | `@HumanInTheLoop` in the agentic module [1]; per-tool approval not verified | `@Tool(requiresConfirmation = true)`, resumed with `ToolCallDecisions` (2.1) [11] | tool confirmation (`toolContext.requestConfirmation`); the docs show Java examples [12] |
| A waiting turn after a restart | yes with the file or Postgres task queue (memory by default) | not verified | not verified | not verified |
| MCP | client (stdio processes, Docker, HTTP), per-user servers through a gateway; server for tools (exports made in code) | client (stdio, HTTP, WebSocket, Docker) [15]; server not verified | client and server starters [16] | client (stdio, SSE, streamable HTTP); server not verified [17] |
| A2A | none | client [1] | separate project `spring-ai-a2a` [18] | client and server in its `a2a` module [19] |
| Streaming events | text deltas, tool calls, approvals, sub-agent start and end, turn end on one session stream; REST SSE | `TokenStream` with tool callbacks; Reactor `Flux` [20] | `Flux` of tokens or responses; tool events in the stream not verified [2] | `Flowable<Event>` with model, tool-call and tool-response events [3] |
| Structured output (typed result) | records and simple classes: `loop.ask(…, Type.class)`, `TurnRequest.withAnswerType(Type.class)` | POJO, enum, boolean return types [20] | `entity(Class<T>)` [2] | `outputSchema` as a GenAI `Schema`; mapping to a POJO not verified [21] |
| Observability | stored traces of every model call, usage and cost per session; no OpenTelemetry or Micrometer integration | Micrometer metrics and Observation (partly experimental) [22] | Micrometer observations with OpenTelemetry GenAI names [23] | OpenTelemetry traces and metrics [24] |
| Model providers | OpenAI, Anthropic, Gemini, Azure OpenAI, Mistral, Ollama, LM Studio, OpenRouter and more (`StandardLlmModelProvider`) | see the list of chat-model providers [25] | see the list of chat models [26] | Gemini and Claude natively, others through LangChain4j or Spring AI bridges [27] |
| RAG and vector stores | vector stores on pgvector or files | see the list of embedding stores [28] | see the list of vector databases [29] | not verified |
| Spring Boot / Quarkus | Spring Boot starters / none | Spring Boot starters [30] / Quarkus extension [31] | Spring Boot starters [16] / not verified | not verified / not verified |
| Ready-made apps | REST API with SSE, Admin UI, interactive CLI, `mc` shell command | — | — | dev UI [24] |
| Backing and community | small independent project | community project [32] | the Spring project (`spring-projects`) [33] | Google (`google/adk-java`) [34] |

## Where the others are stronger

- **Community, tutorials and answers.** LangChain4j and Spring AI have far
  larger user bases, more tutorials, books, talks and questions already
  answered. Mindconnect has its own documentation and demos.
- **Integrations.** LangChain4j and Spring AI list many more chat-model
  providers and vector or embedding stores [25][26][28][29]; Mindconnect has
  fewer providers and two vector-store back ends.
- **Observability.** Spring AI and LangChain4j emit Micrometer observations,
  ADK OpenTelemetry traces; Mindconnect keeps its own call traces and has no
  integration with either.
- **Backing.** Spring AI is part of the Spring project, ADK for Java is
  published by Google. Mindconnect is a small independent project.
- **Protocols.** ADK and LangChain4j speak A2A, Spring AI and LangChain4j
  have MCP clients in a large ecosystem, and Spring AI also builds MCP
  servers; Mindconnect has an MCP client, serves its tools over MCP and has no A2A.

## Where Mindconnect differs

- **Approvals as a rule set.** A tool says that it changes things, and such
  tools ask by default. Rules from code, from a user's and a project's
  `settings.json` and from a company's source are combined so that the
  strongest holds (deny, ask, allow); a sub-agent's approval
  in the background reaches the lead's session and expires after a time limit.
- **Turns as tasks on a queue.** What a tool call asks is a message of its
  session, and the turn waiting for the answer a task; with the sessions and
  the queue on files or in Postgres a new process finds it and finishes it.
  Follow-up and steering messages queue up behind a running turn.
- **Sub-agents with sessions.** A sub-agent keeps its session; the lead can
  send it another message, run it in the background and receive its answer
  later.
- **Configured by directories.** `AGENTS.md`, skills, agents and
  `settings.json` from a home and a project directory, the way coding agents
  read them.
- **Levels you can enter separately**, from a bare loop to a multi-user
  installation with an Admin UI, without changing the core types.

## When to choose which

- **LangChain4j** when you want the widest choice of models and stores, typed
  answers from an interface (`AiServices`), RAG building blocks, or Quarkus.
- **Spring AI** when your application is Spring Boot through and through and
  you want Spring-style configuration, Micrometer observability, MCP servers,
  and tool-call confirmation in the library you already use for model calls.
- **ADK for Java** when you build on Gemini and Google Cloud (Vertex AI
  sessions, OpenTelemetry), need A2A, or want the graph workflow engine and
  ADK's tooling across languages.
- **Mindconnect** when you want an agent runtime in the style of a coding
  agent: tools that ask, permission rules a company can enforce, sub-agents in
  sessions of their own, turns that wait days for an approval and outlive the
  process, and set-up from directories — in a plain Java program or Spring
  Boot.

They can be combined: Mindconnect's loop takes any model through its own
`ModelGateway` port, and a tool is any Java function.

## Sources

Checked on 1 December 2026.

1. LangChain4j, Agents: https://docs.langchain4j.dev/tutorials/agents
2. Spring AI, ChatClient: https://docs.spring.io/spring-ai/reference/api/chatclient.html
3. ADK for Java, agents package: https://github.com/google/adk-java/tree/main/core/src/main/java/com/google/adk/agents
4. LangChain4j, Chat memory: https://docs.langchain4j.dev/tutorials/chat-memory
5. Spring AI, Chat memory and sessions: https://docs.spring.io/spring-ai/reference/api/chat-memory.html
6. ADK for Java, sessions package: https://github.com/google/adk-java/tree/main/core/src/main/java/com/google/adk/sessions and contrib: https://github.com/google/adk-java/tree/main/contrib
7. LangChain4j, chat memory stores: https://docs.langchain4j.dev/integrations/chat-memory-stores/
8. ADK, Session: https://adk.dev/sessions/session/
9. spring-ai-agent-utils, Task tools: https://spring-ai-community.github.io/spring-ai-agent-utils/latest/tools/TaskTools/
10. LangChain4j, Tools: https://docs.langchain4j.dev/tutorials/tools
11. Spring AI, Tool call confirmation: https://docs.spring.io/spring-ai/reference/api/tools/tool-call-confirmation.html
12. ADK, Tool confirmation: https://adk.dev/tools-custom/confirmation/
13. LangChain4j, agentic scope API: https://docs.langchain4j.dev/apidocs/dev/langchain4j/agentic/scope/package-summary.html
14. ADK for Java, `ResumabilityConfig`: https://github.com/google/adk-java/blob/main/core/src/main/java/com/google/adk/apps/ResumabilityConfig.java
15. LangChain4j, MCP: https://docs.langchain4j.dev/tutorials/mcp
16. Spring AI, MCP overview: https://docs.spring.io/spring-ai/reference/api/mcp/mcp-overview.html
17. ADK, MCP tools: https://adk.dev/tools-custom/mcp-tools/
18. Spring blog, A2A integration: https://spring.io/blog/2026/01/29/spring-ai-agentic-patterns-a2a-integration/
19. ADK for Java, `a2a` module: https://github.com/google/adk-java/tree/main/a2a
20. LangChain4j, AI Services: https://docs.langchain4j.dev/tutorials/ai-services
21. ADK for Java, `LlmAgent`: https://github.com/google/adk-java/blob/main/core/src/main/java/com/google/adk/agents/LlmAgent.java
22. LangChain4j, Observability: https://docs.langchain4j.dev/tutorials/observability
23. Spring AI, Observability: https://docs.spring.io/spring-ai/reference/observability/index.html
24. ADK for Java, telemetry: https://github.com/google/adk-java/blob/main/core/src/main/java/com/google/adk/telemetry/README.md
25. LangChain4j, language models: https://docs.langchain4j.dev/integrations/language-models/
26. Spring AI, chat models: https://docs.spring.io/spring-ai/reference/api/chatmodel.html
27. ADK for Java, models package: https://github.com/google/adk-java/tree/main/core/src/main/java/com/google/adk/models
28. LangChain4j, embedding stores: https://docs.langchain4j.dev/integrations/embedding-stores/
29. Spring AI, vector databases: https://docs.spring.io/spring-ai/reference/api/vectordbs.html
30. LangChain4j, Spring Boot integration: https://docs.langchain4j.dev/tutorials/spring-boot-integration
31. Quarkus LangChain4j: https://github.com/quarkiverse/quarkus-langchain4j
32. https://github.com/langchain4j/langchain4j
33. https://github.com/spring-projects/spring-ai
34. https://github.com/google/adk-java
