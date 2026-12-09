---
title: Tour of the use cases
description: Eleven things an agent built with Mindconnect does — each in a few lines from its demo, with a link to the guide.
---

# Tour of the use cases

Each section shows a few lines of one demo class — the full class, with its `main` and the command
that runs it, is in `agents/demo` — and links to the guide that explains the use case. Every demo
asks a real model (`OPENAI_API_KEY`) unless it says otherwise.

## Tools: your own and the shipped ones

`ToolboxDemo` gives an agent the built-in tools — bash, files, web — below a working directory, a
question to the user, and a skill and a sub-agent read from directories. The agent takes its share
by naming tools; `bash` asks before it runs:

```java
AgentDefinition assistant = AgentDefinition.of("assistant", "gpt-6-luna")
    .withDescription("Keeps notes for the team.")
    .withInstructions("You keep notes in your working directory. You have no web access yourself: hand anything on "
        + "the web to the web-researcher. Load a skill before doing what it is for, and ask "
        + "the user with ask_user whatever only the user knows.")
    .withTools("bash", "file_read", "file_write", "ask_user")
    .withSubAgents("web-researcher");

try (SessionRuntime runtime = new SessionRuntimeBuilder()
    .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
        .withApiKey(System.getenv("OPENAI_API_KEY")))
    .builtInTools(BuiltInTools.in(workspace))
    .setting(WebSearchToolFactory.API_KEY, System.getenv("TAVILY_API_KEY"))
    .tool(new AskUserTool())
    .skillDirectory(resource("skills"))
    .agentDirectory(resource("agents"))
    .permissionRule(PermissionRule.ask("bash"))
    .build();
```

Guide: [Tools](./tools.md) · reference: [Built-in tools](./built-in-tools.md).

## Streaming the answer

`StreamingDemo` hears the turn as it runs: `delta` for each piece the model writes, `ended` once
with the turn and what it cost.

```java
CompletableFuture<Turn> over = new CompletableFuture<>();
session.submit(SessionTurnRequest.text(question), new TurnListener() {
    @Override
    public void event(TurnEvent event) {
        // The whole steps come here: a tool call, its result, the complete message.
    }

    @Override
    public void delta(TurnDelta delta) {
        if (delta.kind() == TurnDelta.Kind.TEXT) {
            System.out.print(delta.text());
        }
    }

    @Override
    public void ended(Turn turn) {
        over.complete(turn);
    }
});
Turn turn = over.join();
Usage usage = turn.outcome().map(TurnOutcome::usage).orElse(Usage.ZERO);
System.out.printf("%n[%s, %d tokens in, %d out]%n", turn.status(), usage.inputTokens(), usage.outputTokens());
```

Guide: [Streaming and listening](./streaming.md).

## Images and documents

`ImageDemo` sends a picture beside the question, as a part of the message:

```java
ContentPart.Image triangle;
try (InputStream png = ImageDemo.class.getResourceAsStream("/triangle.png")) {
    triangle = ContentPart.Image.of(png.readAllBytes(), "image/png");
}
Turn turn = session.run(SessionTurnRequest.of(List.of(ContentPart.text(QUESTION), triangle)));
```

Guide: [Images and documents](./images-and-documents.md).

## MCP servers

`McpAgentLoopDemo` gives an agent the tools of a local MCP server; an MCP tool asks before it runs
unless a rule allows it:

```java
try (AgentLoop loop = new AgentLoopBuilder()
        .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                .withApiKey(System.getenv("OPENAI_API_KEY")))
        .instructions("You work in the directory " + workspace + ". Use absolute paths with the tools, "
                + "then answer in one sentence.")
        .mcpServer(McpServer.process("fs", "npx", "-y", "@modelcontextprotocol/server-filesystem",
                workspace.toString()))
        // An MCP tool asks before it runs; this program allows the two its task needs.
        .permissionRule(PermissionRule.allow("fs_read_text_file"), PermissionRule.allow("fs_write_file"))
        .build()) {
```

Guide: [MCP servers](./mcp.md).

## Knowledge from a vector store

`KnowledgeDemo` writes a handbook into a vector store, in chunks of up to 60 tokens, and gives the agent
the knowledge tool `vector_search`:

```java
VectorStores stores = VectorStores.fromEnvironment(runtime.get(ToolEnvironment.class)).orElseThrow();
VectorStore handbook = stores.open(STORE, VectorStores.DEFAULT_TEMPLATE, VectorStoreInstance.Scope.GLOBAL, null);
// The runtime's counter: JTokkit's with mc-agent-plugin-jtokkit, else the estimate of four characters a token.
TextChunker chunker = DefaultChunker.of(runtime.get(TokenCounter.class)).withMaxTokens(60).withOverlapTokens(0);
List<VectorStore.TextChunk> chunks = chunker.chunk(resource("/handbook.md")).stream()
        .map(text -> VectorStore.TextChunk.of(text).withMetadata(Map.of("source", "handbook.md")))
        .toList();
return handbook.put(handbook.documentRef("handbook.md"), null, "1", chunks);
```

```java
static final AgentDefinition HELPDESK = AgentDefinition.of("helpdesk", "gpt-6-luna")
        .withDescription("Answers questions about the staff handbook.")
        .withInstructions("Answer from the staff handbook in one sentence: search the vector store 'handbook' "
                + "with vector_search first.")
        .withTools("vector_search");
```

Guide: [Knowledge (vector stores)](./knowledge.md).

## Approvals and questions

`ApprovalDemo` lets a person at the console allow or refuse each `bash` call. The turn stands still
while it waits; `waiting(turn)` lists what it asks:

```java
@Override
public void waiting(Turn turn) {
    List<InterruptionAnswer> answers = new ArrayList<>();
    for (Interruption waiting : turn.interruptions()) {
        System.out.println("Allow " + waiting.call().toolName() + " " + waiting.runsWith() + "? [y/n]");
        answers.add("y".equals(console.nextLine())
            ? InterruptionAnswer.approve(waiting.id())
            : InterruptionAnswer.reject(waiting.id(), "the user said no"));
    }
    session.submitResume(answers);
}
```

Guide: [Approvals and questions](./approvals.md).

## Sub-agents

`SubAgentDemo`'s assistant has neither web access nor the stock list; it names two sub-agents, one
given in code and one read from an agent file, and each works in a session of its own:

```java
AgentDefinition assistant = AgentDefinition.of("assistant", "gpt-6-luna")
    .withDescription("Delegates what it cannot do itself.")
    .withInstructions("You have no web access and no stock list yourself. Hand the web to the web-researcher and "
        + "the stock to the stock-keeper, then answer in two sentences.")
    .withSubAgents("web-researcher", "stock-keeper");

try (SessionRuntime runtime = new SessionRuntimeBuilder()
    .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
        .withApiKey(System.getenv("OPENAI_API_KEY")))
    // One in code, one from a file: to the assistant they are the same.
    .agent(researcher)
    .agentDirectory(agents)
    .builtInTools(BuiltInTools.in(Files.createTempDirectory("sub-agent-demo")))
    .setting(WebSearchToolFactory.API_KEY, System.getenv("TAVILY_API_KEY"))
    .tool(MethodTool.of(new Warehouse()::inStock))
    .build();
```

Guide: [Sub-agents](./sub-agents.md).

## Skills

`SkillDemo` gives the agent one skill from a `SKILL.md` file and one in code; the agent loads the one
it needs:

```java
try (SessionRuntime runtime = new SessionRuntimeBuilder()
    .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
        .withApiKey(System.getenv("OPENAI_API_KEY")))
    // One from a file, one in code: to the agent they are the same.
    .skillDirectory(skills)
    .skill(SkillDefinition.of("release-notes", "How we write release notes for customers.",
        "Group the changes under Added, Changed and Fixed, one line each, in plain words."))
    .build();
```

Guide: [Skills](./skills.md).

## Many users and namespaces

`NamespaceDemo` keeps an agent of the same name in two namespaces; a session opened in a scope stays
in its namespace, for its user:

```java
runtime.in(acme).agentManagement().create(ManagedAgent.of(AgentDefinition.of("assistant", "gpt-6-luna")
        .withDescription("Answers for Acme.")
        .withInstructions("You work for Acme, which makes rocket skates. One sentence.")));
runtime.in(globex).agentManagement().create(ManagedAgent.of(AgentDefinition.of("assistant", "gpt-6-luna")
        .withDescription("Answers for Globex.")
        .withInstructions("You work for Globex, which makes doomsday devices. One sentence.")));

for (Scope scope : List.of(acme, globex)) {
    // Opened in the scope's namespace for its user, the handle stays there.
    try (ManagedSessionHandle session = runtime.in(scope).openSession("assistant")) {
        System.out.println(scope.namespace().value() + ": "
                + session.ask("Who do you work for, and what do you make?"));
    }
}
```

Guide: [Many users and namespaces](./many-users.md).

## Storage: memory, files, Postgres

`MixedPersistenceDemoTest` keeps an installation in memory and its LLM traces in a Postgres
database of their own — settings alone, the program stays the same. It is a test and asks no model:

```java
try (ManagementRuntime runtime = new ManagementRuntimeBuilder()
        .chatGateway(ANSWERING).defaultModel("fast")
        .dataDirectory(data)
        .registry(registry)
        .setting(PersistenceSetting.of(Persistence.MEMORY))
        .setting("llm-traces", PersistenceSetting.of(Persistence.POSTGRES).withDatasource("traces"))
        .setting("traces", traces)
        .build()) {
```

Guide: [Choosing where data is stored](./persistence/index.md).

## Spring Boot

`SpringBootDemo` is the smallest Spring Boot application with an agent: a bean with a `@ToolMethod`
is a tool, and the `ScopedManagement` bean opens sessions:

```java
/** Nothing here wires the tool: the starter offers every {@code @ToolMethod} of a bean as a tool ({@code ApplicationPartReader}). */
@Bean
WorldClock worldClock() {
    return new WorldClock();
}

/**
 * The {@code ScopedManagement} bean works in the scope the calling thread carries — in a web request
 * the one the server bound, here the application's one namespace, {@code local}.
 */
@Bean
CommandLineRunner askOnce(ScopedManagement management) {
    return args -> {
        AgentDefinition assistant = AgentDefinition.of("assistant", "openai")
                .withDescription("Answers briefly.")
                .withInstructions("You answer in one sentence.")
                .withTools("current_time");
        try (ManagedSessionHandle session = management.openSession(SessionSpec.of(assistant))) {
            String question = "What time is it in Canberra?";
            System.out.println("> " + question);
            System.out.println(session.ask(question));
        }
    };
}
```

Guide: [Spring Boot](./spring-starter.md).

## And more

[Steering and follow-ups](./steering.md) · [Sessions: fork, restart, edit](./sessions.md) ·
[Guards and hooks](./guards-and-hooks.md) · [Testing without a model](./testing.md) ·
[Coding harness on a home directory](./coding-harness.md) · [The bare agent loop](./agent-loop.md)
