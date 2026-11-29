# mc-agent-loop-demo

**Library user:** A Java developer who wants an agent loop inside their own program and nothing else.

The agent loop as a plain library: a Java program that calls a model with tools and keeps the
conversation itself. No server, no storage. Every demo is one class with a `main`; nothing else is
written by the user. Every dependency in `pom.xml` is one this user has to take.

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
        .model(LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-5.4-mini")
                .apiKey(System.getenv("OPENAI_API_KEY"))
                .build())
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
- `LlmConfig.builder()` takes provider and model and fills in the rest; nothing reads the environment
  by itself, the program hands over the key.
- Given instructions and no agent, the loop may use every tool, skill and agent it was given; given an
  agent (`agent(...)`), the agent takes the share it names.
- `loop.ask` throws a `TurnNotCompletedException` for a turn that ends without an answer — it waits for
  a person, reached the round cap, was cancelled. The other demos use `loop.start` and `loop.resume`.

## The other demos

| Class | What it shows |
|-------|---------------|
| [`ImageQuestionDemo`](src/main/java/ai/mindconnect/demo/loop/ImageQuestionDemo.java) | a question with an image inline, the answer streamed, the tokens it cost |
| [`ApprovalAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/ApprovalAgentLoopDemo.java) | `PermissionRule.ask`: each deletion waits for `y`/`n` on `System.in`, the same turn resumes |
| [`AskUserAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/AskUserAgentLoopDemo.java) | `AskUserTool`: the agent asks the person, the turn resumes with the answer |
| [`SkillAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/SkillAgentLoopDemo.java) | skills from a directory of `SKILL.md` files ([`src/main/resources/skills`](src/main/resources/skills)) |
| [`SubAgentAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/SubAgentAgentLoopDemo.java) | a sub-agent from an agent file ([`src/main/resources/agents`](src/main/resources/agents)), run as a loop of its own |

The same agents in sessions, which the runtime keeps: [`mc-agent-session-demo`](../mc-agent-session-demo/README.md).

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
+- mc-agent-loop-builder          -> mc-agent-loop -> mc-agent-loop-api
+- mc-agent-loop-tool-annotation  (@ToolMethod, MethodTool, MethodToolResolver)
+- mc-agent-loop-llm              -> mc-llm-gateway   (what model(LlmConfig...) needs, optional in the builder)
+- mc-llm-builder
+- mc-llm-model-standard          -> okhttp, jackson-databind
\- slf4j-simple (runtime; simplelogger.properties keeps the libraries at WARN)
```
