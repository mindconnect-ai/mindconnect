---
title: Choose your level
description: The ways into the agent runtime — loop, sessions, directories, management, Spring starter, mc and the CLI — which one fits which program, and the one dependency each takes.
---

# Choose your level

A runtime for **meta-assistants**: an agent that can call other agents. Each agent is *system
prompt + model + tools* with its own session, memory and message history; a main agent can hand
sub-tasks to specialised [sub-agents](./sub-agents.md). You put that runtime into your program at
one of several levels.

![Agent runtime internals](/img/agents/agent-runtime-internals.svg)

The runtime has one entry point per level. Each level adds to the one below it,
so take the lowest one that does what you need: a lower level carries fewer
parts and fewer files. Each builder is made with `new`, and `build()` returns
the port you then hold — a container that hands out the services the work is
done on ([containers and services](./architecture.md#containers-and-services)).

| I want … | Take | What it adds over the row below | Depend on |
|----------|------|---------------------------------|-----------|
| a chat in a terminal, with the agents of the installation | the interactive CLI `mc-agent-cli` ([CLI](./cli.md)) | a Spring Boot application around the starter: agent and session pickers, slash commands; no code of mine | nothing: run it |
| agents from shell scripts, one command per call | `mc`, `mc-agent-command-app` ([`mc`](./cli.md#mc-the-runtime-as-a-shell-command)) | a command per process on `ManagementRuntimeBuilder` with its file stores and a home like `DirectorySessionRuntimeBuilder`'s; a turn that waits for an answer survives the process | nothing: run it |
| agents in my Spring Boot application | the Spring starter | beans instead of a builder: the `ManagementRuntime`, acting in the calling thread's scope, and its `PluginRegistry` — the management API, `SessionService`, `TurnService` and the repositories are asked of them —, configured by `mindconnect.*` properties; stores on files, in Postgres or in memory | [`mc-agent-starter-bundle`](./dependencies.md#the-bundles) |
| one installation for several users and namespaces, without Spring | `ManagementRuntimeBuilder` | users, namespaces, stored agents and skills, the tools each user keeps in their account, the tool registry, the management API, migrations of the stored data; on files under a data directory | [`mc-agent-management-bundle`](./dependencies.md#the-bundles) (MCP servers: add [`mc-agent-mcp-bundle`](./dependencies.md#the-bundles)) |
| a coding harness on a home directory, for one person on one machine | `DirectorySessionRuntimeBuilder` (`mc-agent-session-directory-builder`) | the home (`~/.mindconnect`): the user's `AGENTS.md`, skills, agents and `settings.json`, and the same files of the project a session works in; every built-in tool on; the sessions on files | [`mc-agent-bundle`](./dependencies.md#the-bundles) and [`mc-agent-session-directory-builder`](./dependencies.md#add-ons-without-a-bundle) |
| conversations the runtime keeps, with a queue, hooks and sub-agents | `SessionRuntimeBuilder` | stored sessions (in memory, or on files with `dataDirectory(...)`), a queue of turns (follow-ups, steering, turns that wait days for an approval), plugins with hooks, guards, sub-agents in sessions of their own, listeners to a turn's or a session's events | [`mc-agent-bundle`](./dependencies.md#the-bundles) |
| one agent turn in my program, and I keep the conversation | `AgentLoopBuilder` | the loop itself: the model, tools, skills, sub-agents and permission rules; a turn that stops for an approval or a question and is resumed; the program holds the conversation in a `TurnJournal` | [`mc-agent-bundle`](./dependencies.md#the-bundles) |

What each level can do, capability by capability, is on [Capabilities by level](./capabilities.md).

The bundles are entry points of the BOM `mc-bom`, declared with
`<type>pom</type>`; [Dependencies & bundles](./dependencies.md)
lists what each brings and the add-ons that have no bundle. A server with a REST API and the Admin UI are
applications on the starter: see [REST API](./rest-api.md) and
[Admin UI](./admin-ui/index.md).

## How to tell

- **Who keeps the conversation?** The program: the loop. The runtime: every
  row above it.
- **Whose files count?** None but what the program hands over: sessions. A
  person's home and project, like a coding agent's: the directory builder. An
  installation's data directory, with users: management.
- **Builder or beans?** A builder in a plain Java program; the starter in a
  Spring Boot application, where the same parts are beans and properties: `Tool`, `@ToolMethod`,
  `PermissionRule`, `SkillDefinition` and `AgentDefinition` (a sub-agent) beans, `Plugin` beans, and
  the models under `mindconnect.llm.configs` in `application.yaml`
  ([the same runtime in Spring Boot](./spring-starter.md#the-same-runtime-in-spring-boot)).
- **Code or no code?** The CLI and `mc` are programs to run, not libraries.

## When to move up a level

- You store the messages yourself and now want restarts to keep them, or want to list and fork conversations → **session**.
- A turn waits for an approval and must outlive the process → **session** with `dataDirectory(...)`, `FileTaskQueuePlugin` and the setting `task-queue.persistence=file`, or **management** with the same setting.
- You want a person to steer a running turn, queue a follow-up, or have sub-agents work in the background → **session**.
- The set-up should come from `AGENTS.md`, skills, agents and `settings.json` in a home and a project, as for a coding agent → **directory**.
- Several users or tenants, agents edited while sessions run on them, or tools switched on per user → **management**.
- The application is a Spring Boot service, or you want the REST API, the Admin UI or the Responses endpoint → **Spring starter**.

## The same thing at each level

An agent with an annotated tool answers a question the model cannot know.
Each program below is a demo class with lines removed (package, imports,
Javadoc, private constructor, and what the text says); the loop and the
session program are the same warehouse at two levels.

**Loop** — `ToolAgentLoopDemo` in
[`mc-agent-loop-demo`](https://github.com/mindconnect-ai/mindconnect/tree/main/agents/demo/mc-agent-loop-demo).
The loop names no agent, so it may use every tool, and the program holds the
conversation:

```java
public final class ToolAgentLoopDemo {

    static final class Warehouse {

        private final Map<String, Integer> stock = Map.of("chair", 12, "desk", 3, "lamp", 0);

        @ToolMethod("How many pieces of an item are in stock.")
        int inStock(@ToolParameter("the item in the singular, such as chair") String item) {
            return stock.getOrDefault(item, 0);
        }
    }

    public static void main(String[] args) {
        Warehouse warehouse = new Warehouse();
        try (AgentLoop loop = new AgentLoopBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .instructions("You answer questions about the warehouse in one sentence. Use the tools.")
                .tool(MethodTool.of(warehouse::inStock))
                .build()) {
            InMemoryTurnJournal conversation = new InMemoryTurnJournal();

            System.out.println(loop.ask(conversation, "How many chairs and desks are in stock?"));
            System.out.println(loop.ask(conversation, "And how many of both together?"));
        }
    }
}
```

The **session** level is the same warehouse: [Quickstart](./quickstart.md) shows `SessionDemo` in full.
An agent names its tool, and the runtime keeps the conversation of the session the program holds as a
`SessionHandle`; for the same length the program gets a session it can list, fork, follow, steer, and
keep across a restart with `dataDirectory(...)`.

**Management** — `ToolBindingDemo` in
[`mc-agent-management-demo`](https://github.com/mindconnect-ai/mindconnect/tree/main/agents/demo/mc-agent-management-demo),
with the lines that print what the model is offered removed. The agent is
stored in the installation, the session belongs to a user and runs on the
stored agent as it was when the session began, and everything is on files under the data directory (a waiting
turn too once `task-queue.persistence=file` is set; the queue is in memory otherwise). The agent uses the one tool twice, each time under a name of
its own and with a parameter fixed in advance — what only a level with the
tool registry applies:

```java
public final class ToolBindingDemo {

    static final UserId ADA = UserId.of("ada");
    static final AgentDefinition CLERK = AgentDefinition.of("clerk", "gpt-6-luna")
            .withDescription("Finds contracts and invoices.")
            .withInstructions("Answer from what the searches return, in one sentence.")
            .withToolBindings(
                    ToolBinding.of("search_contracts").forTool("search_archive")
                            .withFixedParameter("collection", "contracts")
                            .withDescription("Searches the company's contracts."),
                    ToolBinding.of("search_invoices").forTool("search_archive")
                            .withFixedParameter("collection", "invoices")
                            .withRequiredParameter("year"));
    static final String QUESTION = "When does the office lease end, and what did we pay Nordlicht in 2025?";

    private static final Map<String, List<String>> ARCHIVE = Map.of(
            "contracts", List.of("Lease of the Bremen office with Hafenbau GmbH, ends 31 March 2027."),
            "invoices", List.of("2025: Nordlicht, 48 vacuum flasks, EUR 1,920.", "2024: Nordlicht, 20 flasks, EUR 800."));

    @ToolMethod(name = "search_archive", description = "Searches one collection of the archive.")
    static String searchArchive(@ToolParameter("contracts or invoices") String collection,
                                @ToolParameter("what to look for") String query,
                                @ToolParameter("only entries of this year") Optional<String> year) {
        return ARCHIVE.getOrDefault(collection, List.of()).stream()
                .filter(entry -> year.map(entry::startsWith).orElse(true))
                .reduce((one, other) -> one + "\n" + other).orElse("Nothing found.");
    }

    public static void main(String[] args) throws IOException {
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
                .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
                .dataDirectory(Files.createTempDirectory("tool-binding-demo"))
                .tool(MethodTool.of(ToolBindingDemo::searchArchive))
                .build()) {
            System.out.println(run(runtime));
        }
    }

    static String run(LocalManagementRuntime runtime) {
        ManagementRuntime ada = runtime.in(Scope.of(Namespace.DEFAULT, ADA));
        ManagedAgent clerk = ada.agentManagement().create(ManagedAgent.of(CLERK));
        try (ManagedSessionHandle session = ada.openSession(clerk.id())) {
            System.out.println("> " + QUESTION);
            return session.ask(QUESTION);
        }
    }
}
```

The Spring starter needs less code than any of them: the tool is a bean, and
the application injects the `ManagementRuntime` bean (`SpringBootDemo` in
[`mc-agent-spring-demo`](https://github.com/mindconnect-ai/mindconnect/tree/main/agents/demo/mc-agent-spring-demo),
shown on [Spring Boot](./spring-starter.md#the-beans-the-starter-reads)).

## Demos by level

Each demo is one class with a `main`; its class comment gives the command
line. The full list is the
[demo index](https://github.com/mindconnect-ai/mindconnect/tree/main/agents/demo).

**Loop** — `mc-agent-loop-demo`, `mc-agent-loop-tools-demo`
- `ToolAgentLoopDemo` — the shortest loop program: one annotated tool.
- `ApprovalAgentLoopDemo` — an approval on the loop, the turn resumed with the program's journal.
- `AskUserAgentLoopDemo` — a question to the user on the loop.
- `ToolBindingAgentLoopDemo` — one tool under two names, each with a parameter fixed in advance, on the loop.
- `BuiltInToolsAgentLoopDemo` — the shipped tools on a loop without an agent, picked with `only(...)`.

**Session** — `mc-agent-session-demo`
- `SessionDemo` — an agent with a tool in a session.
- `LoopAndSessionDemo` — what the session level adds to the loop.
- `ApprovalDemo` — a person approves a tool call before it runs.
- `RestartDemo` — sessions on files, and a turn that waits for an approval, across a restart.
- `StreamingDemo`, `ImageDemo`, `SteeringDemo`, `FollowUpDemo`, `ForkDemo`, `GuardDemo`, `SkillDemo`,
  `SubAgentDemo` and more — each on the guide of its use case ([Tour](./tour.md)).

**Directory** — `mc-agent-directory-demo`
- `ProjectDirectoryDemo` — a coding agent that reads the home's and the project's `AGENTS.md`, skills and agents.
- `CompanyHarnessDemo` — a company agent, an own tool, a skill, a rule and an audit plugin in one builder chain.
- `CompanyPolicyDemo` — company rules a developer's `settings.json` cannot loosen.
- `ParallelSessionsDemo` — several sessions of one user at once, heard by one listener.

**Management** — `mc-agent-management-demo`, `mc-agent-mcp-demo`
- `StoredAgentDemo` — a session keeps its stored agent as it began; a fork takes up the edited agent with the history.
- `ToolBindingDemo` — one tool used twice under names of its own, with parameters fixed in advance.
- `NamespaceDemo` — several namespaces with agents of the same name.
- `UserToolDemo` — a tool switched on for one user alone.
- `AccessDemo` — who may read, ask in and delete a user's session: users, the namespace's admin and a group of the program's plugin.
- `GrantsDemo` — an agent restricted to one group by stored groups and grants.
- `ToolAccessDemo` — tools offered to one group alone; a call outside it is answered in the tool's place.
- `SessionStatusDemo` — a user's sessions with what each waits for, answered by session.
- `UserMcpDemo` — an MCP server registered once and switched on per user.
- `KnowledgeDemo` — an agent that answers from a document indexed in a vector store.

**Settings** — `mc-agent-settings-demo` (tests, no model key; [Persistence](./persistence/index.md))
- `SessionPersistenceDemoTest`, `ManagementPersistenceDemoTest` — every store in memory, on files or in Postgres, by settings alone.
- `MixedPersistenceDemoTest` — the LLM traces alone in a database of their own.
- `AgentAndSkillSourcesDemoTest` — agents and skills from the database, the home and the project.

**Spring starter** — `mc-agent-spring-demo`
- `SpringBootDemo` — a running agent in a Spring Boot application.

