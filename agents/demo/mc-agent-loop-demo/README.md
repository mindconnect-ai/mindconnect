# mc-agent-loop-demo

**Library user:** A Java developer who wants an agent loop inside their own program and nothing else.

The agent loop as a plain library: a Java program that calls a model with tools and keeps the
conversation itself. No harness, no server, no storage.

Every dependency in `pom.xml` is one this user has to take; the demo shows the smallest set.

## What it shows

[`SimpleAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/simple/SimpleAgentLoopDemo.java) asks two
questions in one conversation, the short way: one builder for the loop, a tool whose arguments are a
`Schema`, and `loop.ask(conversation, question)`, which returns the answer. The model calls the Java
function `current_time`, the loop runs it and asks the model again until there is an answer:

```java
Tool currentTime = Tool.of("current_time", "The current local time in a time zone.",
        Schema.object().prop("zone", Schema.string().description("IANA time zone, such as Europe/Paris"))
                .require("zone"),
        arguments -> ZonedDateTime.now(ZoneId.of((String) arguments.get("zone")))
                .format(DateTimeFormatter.RFC_1123_DATE_TIME));

try (AgentLoop loop = new AgentLoopBuilder()
        .model(LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-5.4-mini")
                .apiKey(OpenAiKey.find())
                .build())
        .instructions("You are a helpful assistant. Use the tools for anything you cannot know.")
        .tool(currentTime)
        .build()) {
    InMemoryTurnJournal conversation = new InMemoryTurnJournal();

    System.out.println(loop.ask(conversation, "What time is it in Tokyo and in New York?"));
    System.out.println(loop.ask(conversation, "And in Berlin?"));
}
```

```
It’s **03:15 AM on Sun, Nov 29, 2026 in Tokyo** and **01:15 PM on Sat, Nov 28, 2026 in New York**.
In **Berlin**, it’s **7:15 PM on Sat, Nov 28, 2026**.
```

- `model(LlmConfig...)` is the model of a program that states its configs in code, any provider's,
  through our models (`mc-llm-model-standard`): an agent or sub-agent runs on the config its model
  settings name, one that names none on the first; closing the loop ends their HTTP client.
  `chatGateway(LlmChatGateway)` with `defaultModel(String)` takes a gateway built elsewhere, and
  `modelGateway(ModelGateway)` the loop's port written by the program; one of the three is given. `LlmConfig.builder()`
  takes provider and model and fills in the rest from the provider; nothing is read from the environment,
  so the demo hands it the key `OpenAiKey` finds in the environment or `mc.env`.
- Given instructions and no agent, the loop may use every tool, skill and agent it was given; given an
  agent (`agent(...)`), the agent takes its share, as the demos below show.
- A call whose arguments do not fit the `Schema` fails with what is wrong before the function runs.
- `loop.ask` throws a `TurnNotCompletedException` for a turn that ends without an answer — it waits for a
  person, reached the round cap, was cancelled; its outcome says which, and what to answer to resume it.

[`AnnotatedToolAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/simple/AnnotatedToolAgentLoopDemo.java) is
the same conversation with the tool written as an annotated method of a class of one's own; the schema
comes from the signature, and `MethodToolResolver` of `mc-agent-loop-tool-annotation` hands the tools to
the loop:

```java
class Clock {
    @ToolMethod(name = "current_time", description = "The current local time in a time zone.")
    String currentTime(@ToolParameter(name = "zone", description = "IANA time zone, such as Europe/Paris") String zone) {
        return ZonedDateTime.now(ZoneId.of(zone)).format(DateTimeFormatter.RFC_1123_DATE_TIME);
    }
}

new AgentLoopBuilder().model(...).toolResolver(MethodToolResolver.of(new Clock())).build();
```

[`StreamingAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/simple/StreamingAgentLoopDemo.java) is the
same conversation with each turn started by hand: a `TurnContext` whose listener prints the answer as
it streams and every tool call as it happens:

```
> What time is it in Tokyo and in New York?
  calls current_time {zone=Asia/Tokyo}
  calls current_time {zone=America/New_York}
  current_time -> Sun, 29 Nov 2026 03:15:39 +0900
  current_time -> Sat, 28 Nov 2026 13:15:39 -0500
Tokyo: **Sun, 29 Nov 2026 03:15:39 +0900**
New York: **Sat, 28 Nov 2026 13:15:39 -0500**
[COMPLETED after 2 round(s), 282 tokens in, 102 out]
```

Run them (a paid call to OpenAI; the key comes from `OPENAI_API_KEY` or the repository's `mc.env`):

```bash
mvn -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.simple.SimpleAgentLoopDemo
mvn -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.simple.AnnotatedToolAgentLoopDemo
mvn -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.simple.StreamingAgentLoopDemo
```

[`ImageQuestionDemo`](src/main/java/ai/mindconnect/demo/loop/simple/ImageQuestionDemo.java) asks
about a picture: the user message carries the image inline, next to the text. Without an argument it
draws a green triangle with "73" on it, so the answer can be checked; with a path it sends that file:

```
> Describe the shape, its colour and any number written on it. [image attached]
It is a green triangle with the number 73 written on it.
[COMPLETED after 1 round(s), 183 tokens in, 18 out]
```

```bash
mvn -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.simple.ImageQuestionDemo
```

[`ApprovalAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/simple/ApprovalAgentLoopDemo.java)
stops a turn for a person: the agent may list files freely, but each deletion waits until someone
allows it. A `PermissionRule.ask` holds those calls back as interruptions, the turn ends `WAITING`, the program
waits for an answer on `System.in` and resumes the same turn with it:

```
> Clean up the .tmp files in your directory, then tell me what you did.
  calls list_files {}
  list_files -> a.tmp b.tmp notes.md
  calls delete_file {path=a.tmp}
  calls delete_file {path=b.tmp}
Allow delete_file {path=a.tmp}? [y/n] y
Allow delete_file {path=b.tmp}? [y/n] n
  delete_file -> deleted a.tmp
  delete_file failed: Denied by the user: the user said no
I successfully deleted `a.tmp`, but the deletion of `b.tmp` was denied, so it remains in the directory.
[COMPLETED after 3 round(s)]
```

```java
AgentLoop loop = new AgentLoopBuilder()
        .model(LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-5.4-mini")
                .apiKey(OpenAiKey.find())
                .build())
        .agent(AgentDefinition.of("cleaner", "Cleans up a directory.",
                "You work in a directory of your own. Use the tools.")
                .withTool("list_files", "delete_file"))
        .tool(listFiles(workspace), deleteFile(workspace))
        .permissionRule(PermissionRule.ask("delete_file"))   // deleting waits for a person
        .build();

TurnOutcome outcome = loop.start(turn, TurnMessage.user(TASK));
while (outcome.waitsForAnswer()) {              // the turn stopped for a person
    InterruptionAnswer[] answer = outcome.interruptions().stream()
            .map(waiting -> decision(waiting, console)).toArray(InterruptionAnswer[]::new);
    outcome = loop.resume(turn, answer);                // the same turn goes on
}
```

Run it and answer at the prompt (or pipe the answers in, `printf 'y\nn\n' | mvn ...`):

```bash
mvn -q -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.simple.ApprovalAgentLoopDemo
```

[`SkillAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/simple/SkillAgentLoopDemo.java) gives the
agent skills from a directory of `SKILL.md` files ([`src/main/resources/skills`](src/main/resources/skills)).
The builder offers the agent the tool that loads a skill and lists the skills in its instructions; the
agent loads the one the task needs and follows it:

```java
AgentLoop loop = new AgentLoopBuilder()
        .model(LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-5.4-mini")
                .apiKey(OpenAiKey.find())
                .build())
        .agent(AgentDefinition.of("assistant", "Helps a software team.",
                "You are a helpful assistant for a software team."))
        .skillDirectory(skillDirectory)
        .build();
```

```
> Write a commit message for this change: the config loader used to throw a NullPointerException ...
  calls skill {name=commit-message}
  skill -> Write the commit message in our house style: …
The config loader falls back to the environment variable
The config loader no longer throws a NullPointerException when mc.env does not contain an
OPENAI_API_KEY entry. It now uses the environment variable as a fallback ...
Reviewed-by-skill: commit-message
[COMPLETED after 2 round(s)]
```

```bash
mvn -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.simple.SkillAgentLoopDemo
```

[`AskUserAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/simple/AskUserAgentLoopDemo.java) lets the
agent ask the person: `AskUserTool` holds its call open as an interruption of kind `user_input`, the turn
ends waiting, the program reads the answer — from the console, or from the first program argument when
nobody types — and resumes the same turn with it. A question and an approval are listed and answered the
same way: `outcome.interruptions()` and `loop.resume(turn, answer)`.

```bash
mvn -q -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.simple.AskUserAgentLoopDemo -Dexec.args=Porto
```

[`SubAgentAgentLoopDemo`](src/main/java/ai/mindconnect/demo/loop/simple/SubAgentAgentLoopDemo.java) hands a
task to a sub-agent read from a Markdown file ([`src/main/resources/agents`](src/main/resources/agents)). The
main agent gets `run_agent`, `run_agents` and `list_agents` for the sub-agents it names; each sub-agent runs
as a loop of its own, on the instructions, the model and the tools of the program that its file names.
`AgentLoopBuilder` takes the same calls as `SessionRuntimeBuilder`:

```java
AgentLoop loop = new AgentLoopBuilder()
        .model(LlmConfig.builder()
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-5.4-mini")
                .apiKey(OpenAiKey.find())
                .build())
        .agent(AgentDefinition.of("assistant", "Hands tasks on.", "You are a helpful assistant. "
                + "Hand what an agent knows better to that agent.").withSubAgent("time-keeper"))
        .tool(currentTime())
        .agentDirectory(agentDirectory)
        .build();
```

```bash
mvn -q -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.loop.simple.SubAgentAgentLoopDemo
```

## What the user writes today

| Class | What it is | Lines |
|-------|------------|-------|
| `SimpleAgentLoopDemo` | the program: a tool, the loop, two turns | ~50 without the key lookup |
| `ImageQuestionDemo` | a question with an image attached | ~50 without drawing the picture |
| `ApprovalAgentLoopDemo` | a turn that waits for a person to allow each deletion | ~60 without the two tools |
| `AskUserAgentLoopDemo` | the agent asks the person a question and the turn goes on with the answer | ~50 |
| `SubAgentAgentLoopDemo` | a sub-agent from an agent file, run as a loop of its own | ~55 without the tool |
| `SkillAgentLoopDemo` | skills from a directory of `SKILL.md` files, loaded when the task needs one | ~45 |

The programs are all the user writes. `AgentLoopBuilder` comes from `mc-agent-loop-builder`, `Tool` from
`mc-agent-loop-api`, `InMemoryTurnJournal` and `AskUserTool` from `mc-agent-loop`. The bridge from the
loop to the gateway, which `model(LlmConfig...)` and `chatGateway(...)` take, comes from `mc-agent-loop-llm`: `LlmChatModelGateway`, the one `ModelGateway` on the LLM
gateway that the session uses too, on an `LlmChatGateway`, either the
routing gateway by config name or `SingleConfigLlmChatGateway` for one chat model with the config in hand.

## What it pulls in

Four dependencies in `pom.xml`, and a logger to see the output; the rest comes with them. The builder
takes the three after it only when they are there (optional dependencies), so a program that brings its
own `ModelGateway` leaves them out:

```
mc-agent-loop-demo
+- mc-agent-loop-builder       -> mc-agent-loop -> mc-agent-loop-api, slf4j-api; mc-common
+- mc-agent-loop-llm           -> mc-llm-gateway, mc-llm-gateway-api, mc-llm-model-api -> mc-llm-management-api
+- mc-llm-builder              -> mc-llm-gateway
+- mc-llm-model-standard       -> mc-jackson, okhttp 4.12 (-> okio, kotlin-stdlib, 4 jars),
|                                 jackson-databind 2.16.1 (-> annotations 2.21, core 2.21.2)
\- slf4j-simple (runtime)
```

The user's code touches neither okhttp nor Jackson: our models bring their own HTTP client and mapper,
and the loop closes them at the end of the `try` block.

## What is in the way

- **okhttp brings Kotlin.** Our models run on okhttp, which brings four Kotlin jars.
- **`mc-common` comes with the gateway.**
- **Media inline in the bare loop.** `LlmChatModelGateway.of(chat, config)` sends images and documents
  the user message carries inline. Media in a file store is read only where a `MediaReader` and the
  model's LLM config are given, as the session gives them; otherwise a note stands in for it. Audio
  and media named by URL fail the call.
