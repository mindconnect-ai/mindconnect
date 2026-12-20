# mc-agent-loop-demo

**Library user:** A Java developer who wants an agent loop inside their own program and nothing else.

The agent loop as a plain library: a Java program that calls a model with tools and keeps the
conversation itself. No server, no storage. Every demo is one class with a `main`; nothing else is
written by the user. The one dependency in `pom.xml` is `mc-agent-bundle` (type pom, version from
`mc-bom`), which brings the loop, the model and annotated tools.

## The shortest program

[`ToolAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/ToolAgentLoopDemo.java): a tool written as
an annotated method, one builder, and `loop.ask(conversation, question)`, which returns the answer.

```java
static final class Warehouse {
    private final Map<String, Integer> stock = Map.of("chair", 12, "desk", 3, "lamp", 0);

    @ToolMethod("How many pieces of an item are in stock.")
    int inStock(@ToolParameter("the item in the singular, such as chair") String item) {
        return stock.getOrDefault(item, 0);
    }
}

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
```

```
There are 12 chairs and 3 desks in stock.
There are 15 chairs and desks together in stock.
```

- The tool is named after the method in snake case (`in_stock`); its schema comes from the signature.
  `MethodToolResolver.of(object)` hands every `@ToolMethod` of an object to the loop at once.
- `LlmConfig.of(name, provider, model)` fills in the rest from the provider; nothing reads the environment
  by itself, the program hands over the key.
- Given instructions and no agent, the loop may use every tool, skill and agent it was given; given a
  turn agent (`turnAgent(...)`), the agent takes the share it names. `agent(...)` registers agents the
  running agent may hand a task to.
- `loop.ask` throws a `TurnNotCompletedException` for a turn that ends without an answer — it waits for
  a person, reached the round cap, was cancelled. The other demos use `loop.run` and `loop.resume`.

## The other demos

| Class | What it shows |
|-------|---------------|
| [`ApprovalAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/ApprovalAgentLoopDemo.java) | `PermissionRule.ask`: each deletion waits for `y`/`n` on `System.in`, the same turn resumes; each question is a message of the journal, the answer is written onto it |
| [`AskUserAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/AskUserAgentLoopDemo.java) | `AskUserTool`: the agent asks the person, the turn resumes with the answer |
| [`ToolBindingAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/ToolBindingAgentLoopDemo.java) | one tool under two names on a bare loop: the agent's tool bindings show `search_archive` as `search_contracts` and `search_invoices`, each with the collection fixed in advance, so the model never sees that parameter |

The same agents in sessions, which the runtime keeps: [`mc-agent-session-demo`](../mc-agent-session-demo/README.md),
where also skills and sub-agents are shown, from code and from files (`SkillDemo`, `SubAgentDemo`). The
loop builder takes the same `skillDirectory(path)` and `agentDirectory(path)`. Which demo answers which
question: [the demo index](../README.md).

## Run

Each demo makes paid calls to OpenAI. From the repository root:

```bash
export OPENAI_API_KEY=...        # the key, e.g. from mc.env
mvn -q -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.ToolAgentLoopDemo
printf 'y\nn\n' | mvn -q -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.ApprovalAgentLoopDemo
```

## What it pulls in

```
mc-agent-loop-demo
+- mc-agent-bundle (type pom)
|  +- mc-agent-loop-builder          -> mc-agent-loop -> mc-agent-loop-api
|  +- mc-agent-loop-tool-annotation  (@ToolMethod, MethodTool, MethodToolResolver)
|  +- mc-agent-loop-llm, mc-llm-builder, mc-llm-model-standard   (what model(LlmConfig...) needs)
|  \- the session builder, the built-in tools and the stores on files, unused here
\- slf4j-simple (runtime; simplelogger.properties keeps the libraries at WARN)
```
