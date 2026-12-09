---
title: The bare agent loop
description: One agent turn without sessions — AgentLoopBuilder, a conversation the program keeps, and when to take it instead of a session runtime.
---

# The bare agent loop

Needs: [`mc-agent-bundle`](./dependencies.md#the-bundles).

Beneath the sessions lies the agent loop: one agent turn against a model, with tools, skills,
sub-agents and permission rules, and nothing kept. The program holds the conversation itself, in a
`TurnJournal`. Most programs start with a session runtime ([Quickstart](./quickstart.md));
the loop is for a program that keeps its conversations its own way and wants no sessions, queue or
plugins. What the session level adds is listed on [Capabilities by level](./capabilities.md).

`AgentLoopBuilder` (`mc-agent-loop-builder`, in `mc-agent-bundle`) puts the loop together.
`ToolAgentLoopDemo` in `agents/demo/mc-agent-loop-demo`, with the private constructor left out: the
loop names no agent, so it may use every tool, and the program holds the conversation:

```java
import java.util.Map;
import ai.mindconnect.agent.loop.tool.annotation.MethodTool;
import ai.mindconnect.agent.loop.tool.annotation.ToolMethod;
import ai.mindconnect.agent.loop.tool.annotation.ToolParameter;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.builder.AgentLoopBuilder;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

public final class ToolAgentLoopDemo {

    /** What the model cannot know: the stock of a small warehouse. */
    static final class Warehouse {

        private final Map<String, Integer> stock = Map.of("chair", 12, "desk", 3, "lamp", 0);

        @ToolMethod("How many pieces of an item are in stock.")
        int inStock(@ToolParameter("the item in the singular, such as chair") String item) {
            return stock.getOrDefault(item, 0);
        }
    }

    /** An answer the program goes on with: a value instead of a sentence. */
    record Stock(String item, int pieces) {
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
            System.out.println(loop.ask(conversation, "How many lamps are in stock?", Stock.class));
        }
    }
}
```

Closing the loop closes what the builder made for it, here the model's HTTP client. A builder method
whose optional module is missing fails at once and names the artifact to add.

`loop.ask` returns the answer; a turn that ends without one (it waits for a person, runs out of
output tokens, is cancelled) is thrown as a `TurnNotCompletedException` that carries the outcome. A
turn that reaches its round cap is not one of them: its last model call may call no tool, and what it
answers is the answer (`TurnOutcome.roundCap()` says so).

With a type, `loop.ask(conversation, question, Stock.class)` gives the answer as a value of it, a
record or a simple class of strings, numbers, booleans, enums and lists. The model still uses its
tools first, then gives the answer through a tool whose parameters are the type's schema
([The answer as a value](./capabilities.md#the-answer-as-a-value)).

A turn that stops for an approval or for what it asks the user comes back from
`loop.run(turn, TurnMessage.user(task))` with what it asks (`outcome.waits()`, its
`interruptions()`), and `loop.resume(turn, answers)` goes on with the list of answers, written onto
the same journal (`ApprovalAgentLoopDemo`).

## The loop demos

- `ToolAgentLoopDemo` — the program above.
- `ApprovalAgentLoopDemo` — an approval on the loop, the turn resumed with the program's journal.
- `AskUserAgentLoopDemo` — a question to the user on the loop.
- `ToolBindingAgentLoopDemo` — one tool under names of its own, with fixed parameters.
- `BuiltInToolsAgentLoopDemo` in `agents/demo/mc-agent-loop-tools-demo` — the shipped tools on a loop
  without an agent, picked with `only(...)`.
