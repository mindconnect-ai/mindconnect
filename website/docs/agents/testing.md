---
title: Testing without a model
description: Test an agent, its tools and its plugins with a scripted model — no network, no API key.
---

# Testing without a model

Demo: `KnowledgeDemoTest` in `agents/demo/mc-agent-management-demo` (the tests beside the other
demos work the same way).

Needs: the bundle of your level and [`mc-agent-loop-scripted-model`](./dependencies.md#add-ons-without-a-bundle) with test scope (the demo: [`mc-agent-management-bundle`](./dependencies.md#the-bundles)).

`mc-agent-loop-scripted-model` ships `ScriptedModel`, a model a test speaks for.
Add it with test scope and hand it to any builder's `modelGateway(...)`:

```java
ScriptedModel model = new ScriptedModel()
        .callTool("look_up_ticket", Map.of("key", "SUP-42"))   // the loop runs the tool and asks again
        .answer("SUP-42 is open.");
try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model).tool(lookUpTicket)
        .without(SessionTitleGeneratorPlugin.class).build();
     SessionHandle session = runtime.openSession(SessionSpec.of(agent))) {
    assertThat(session.ask("How is SUP-42?")).isEqualTo("SUP-42 is open.");
}
assertThat(model.requests().get(1).messages().getLast().text()).contains("open");
```

Each call takes the next step of the script: `answer(text)`, `streamAnswer(text)`,
`callTool(name, arguments)`, `fail(TurnFailure.Kind, message)` or `fail(exception)`.
`hold(future)` or `holdFor(duration)` keeps the step after it until the test
releases it; `usage(input, output)` sets what the answers after it report;
`alwaysAnswer(text)` answers every call the script has no step for.
`forAgent(instructionsStart, script)` gives a sub-agent a script of its own, and
`forRequests(predicate, script)` any other calls. `requests()` are the calls the
script answered — instructions, tools and messages for assertions — and
`nextRequest()` waits for the next one, so a test can answer while a call is
under way: a call that finds no step waits up to ten seconds for one. The
runtime's own calls, such as a session's title after its first turn, take steps
too: build the runtime without `SessionTitleGeneratorPlugin`, or route them with
`forRequests(request -> request.turnId().value().startsWith("session-title"), …)`.

A step can be built by hand, and a request says more than its messages:

```java
ScriptedModel model = new ScriptedModel()
        .callTool("ticket-42", "look_up_ticket", Map.of("key", "SUP-42"))   // a call id of the test's own
        .answer(TurnMessage.toolCalls(List.of(                              // two calls in one step
                ToolCall.of("a", "look_up_ticket", Map.of("key", "SUP-1")),
                ToolCall.of("b", "look_up_ticket", Map.of("key", "SUP-2")))))
        .answer("All three are open.");
```

- `callTool(callId, name, arguments)` names the call id; without one the script makes it up
  (`call-1`, `call-2`).
- `answer(TurnMessage)` answers with any message, such as several tool calls at once.
- `Request.userTexts()` is what the user said in the conversation, oldest first; `Request.toolChoice()`
  is which tools the model may call in this request (`ToolChoice.AUTO`, `ANY`, `NONE` or
  `ToolChoice.tool(name)`); `toolNames()` and `instructions()` are beside them.
- `isAskedWithin(duration)` says whether the model is asked in that time. A test uses it to check that
  no further call comes: `assertThat(model.isAskedWithin(Duration.ofMillis(50))).isFalse()`.

`ScriptedModel` is for a test that builds its runtime. For a running Spring Boot server under test
there is `mc-agent-starter-scripted-model`: with `mindconnect.llm.scripted.enabled=true` it offers the
LLM provider `scripted`, whose user message is the script (first line `#script`), and no model is
asked. It is in no distribution; the module's README has the script's lines
([the starters](./dependencies.md#the-spring-boot-starters)).

## A demo under test

`KnowledgeDemoTest` runs `KnowledgeDemo` on a scripted model. The helpdesk agent's calls get a script
of their own (`forAgent`), which calls `vector_search` and then answers; a plugin provides an
embedding model of the test's own in place of a provider's, so nothing leaves the process:

```java
ScriptedModel helpdesk = new ScriptedModel()
        .callTool("vector_search", Map.of("store", KnowledgeDemo.STORE, "query", "booking a holiday"))
        .answer("Book it in the HR portal at least 14 days before.");
ScriptedModel model = new ScriptedModel().forAgent(KnowledgeDemo.HELPDESK.instructions(), helpdesk);
Plugin embeddings = Plugin.of("embeddings", registry -> {
    registry.provide(LlmEmbeddingGateway.class, () -> EMBEDDINGS);
    registry.provide(LlmConfigRepository.class, () -> InMemoryLlmConfigRepository.of(
            LlmConfig.of("embeddings", StandardLlmModelProvider.OPENAI, "text-embedding-3-small")
                    .withType(LlmConfigType.EMBEDDING)));
});

try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
        .plugin(embeddings).build()) {
    assertThat(KnowledgeDemo.index(runtime)).isEqualTo(4);
    assertThat(KnowledgeDemo.run(runtime)).contains("14 days");
}

assertThat(helpdesk.requests().getFirst().toolNames()).contains("vector_search");
List<String> results = helpdesk.requests().getLast().messages().stream()
        .filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT).map(TurnMessage::text).toList();
assertThat(results).hasSize(1);
assertThat(results.getFirst()).contains("at least 14 days").contains("handbook.md");
assertThat(results.getFirst().indexOf("14 days")).isLessThan(results.getFirst().indexOf("Travel costs"));
```

The demo's `main` builds the same runtime on a real model and calls the same two methods; the test
checks what the model was offered and what it read back. A tool's own test needs no runtime at all:
call `execute` with a `ToolCall` and read the `ToolOutput`.
