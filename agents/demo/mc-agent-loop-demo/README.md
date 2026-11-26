# mc-agent-loop-demo

**Library user:** A Java developer who wants an agent loop inside their own program and nothing else.

The agent loop as a plain library: a Java program that calls a model with tools and keeps the
conversation itself. No harness, no server, no storage.

Every dependency in `pom.xml` is one this user has to take; the demo shows the smallest set.

## What it shows

[`LibraryAgentDemo`](src/main/java/ai/mindconnect/demo/library/LibraryAgentDemo.java) asks two
questions in one conversation. The model calls a Java function, `current_time`, the loop runs it
and asks the model again until there is an answer:

```
> What time is it in Tokyo and in New York?
  calls current_time {zone=Asia/Tokyo}
  calls current_time {zone=America/New_York}
  current_time -> Fri, 27 Nov 2026 05:46:31 +0900
  current_time -> Thu, 26 Nov 2026 15:46:31 -0500
Tokyo: Fri, 27 Nov 2026, 05:46:31
New York: Thu, 26 Nov 2026, 15:46:31
[COMPLETED after 2 round(s), 282 tokens in, 94 out]

> And in Berlin?
  calls current_time {zone=Europe/Berlin}
  current_time -> Thu, 26 Nov 2026 21:46:33 +0100
Berlin: Thu, 26 Nov 2026, 21:46:33
[COMPLETED after 2 round(s), 539 tokens in, 42 out]
```

Run it (a paid call to OpenAI; the key comes from `OPENAI_API_KEY` or the repository's `mc.env`):

```bash
mvn -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.library.LibraryAgentDemo
```

[`ImageQuestionDemo`](src/main/java/ai/mindconnect/demo/library/ImageQuestionDemo.java) asks
about a picture: the user message carries the image inline, next to the text. Without an argument it
draws a green triangle with "73" on it, so the answer can be checked; with a path it sends that file:

```
> Describe the shape, its colour and any number written on it. [image attached]
It is a green triangle with the number 73 written on it.
[COMPLETED after 1 round(s), 183 tokens in, 18 out]
```

```bash
mvn -f agents/demo/mc-agent-loop-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.library.ImageQuestionDemo
```

## What the user writes today

| Class | What it is | Lines |
|-------|------------|-------|
| `LibraryAgentDemo` | the program: gateway, tools, loop, two turns | ~70 without the key lookup |
| `ImageQuestionDemo` | a question with an image attached | ~50 without drawing the picture |

The programs are all the user writes. `FunctionTool`, `FunctionToolExecutor` and `InMemoryTurnJournal`
come from `mc-agent-loop`. The bridge from the
loop to the gateway comes from `mc-agent-loop-llm`: `LlmChatProvider` on an `LlmChat`, either the
routing gateway by config name or `LlmGatewayChat` for one provider with the config in hand.

## What it pulls in

```
mc-agent-loop-demo
+- mc-agent-loop               -> mc-agent-loop-api, slf4j-api
+- mc-agent-loop-llm           -> mc-agent-loop-api, mc-llm-runtime-api, mc-llm-provider-spi
+- mc-llm-gateway              -> mc-llm-provider-spi -> mc-llm-management-api -> mc-llm-runtime-api
|                              -> mc-common
+- mc-llm-providers
+- okhttp 4.12                 -> okio, kotlin-stdlib (4 jars), jetbrains annotations
+- mc-jackson                  -> jackson-databind 2.16.1 (-> annotations 2.21, core 2.21.2), mc-plugin
\- slf4j-simple (runtime)
```

## What is in the way

- **The tools on offer travel past the loop.** They are described in the loop's own
  `ToolDefinition`, but handed from `FunctionToolExecutor.definitions()` straight to `LlmChatProvider`.
- **okhttp and Jackson show in the user's code.** `StandardProviders` asks for an
  `OkHttpClient` and an `ObjectMapper`; okhttp brings Kotlin with it.
- **`mc-common` comes with the gateway.**
- **`mc-jackson` for one `ObjectMapper`.** The repository's rule that every mapper comes from
  `JsonMapperFactory` reaches into the demo; a real library user would write `new ObjectMapper()`.
- **Media only inline.** `LlmChatProvider` sends images and documents the user message carries
  inline; media named by URL or file id, audio and thinking blocks of earlier answers are not
  sent.
