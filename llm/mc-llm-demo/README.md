# mc-llm-demo

How a library user calls a model, through either of two APIs and with either kind of
chat model. One program for each:

| | our models (`mc-llm-model-standard`) | a chat model of your own (OpenAI Java SDK) |
|---|---|---|
| **`LlmChatGateway`**, the gateway | [`LlmChatWithOurModelBundleDemo`](src/main/java/ai/mindconnect/llm/demo/LlmChatWithOurModelBundleDemo.java) | [`LlmChatWithOwnChatModelDemo`](src/main/java/ai/mindconnect/llm/demo/LlmChatWithOwnChatModelDemo.java) |
| **`LlmChatModel`**, one chat model directly | [`OurLlmChatModelDemo`](src/main/java/ai/mindconnect/llm/demo/OurLlmChatModelDemo.java) | [`OwnLlmChatModelDemo`](src/main/java/ai/mindconnect/llm/demo/OwnLlmChatModelDemo.java) |

- **Through `LlmChatGateway`** the caller only names a config. The gateway finds it in an
  `LlmConfigRepository`, follows aliases and fallbacks, resolves the secrets, merges the
  config's defaults with the request's overrides, picks the provider's chat model and
  retries rate limits.
- **Through `LlmChatModel`** the caller holds the config itself, with model and key, turns it
  into an `LlmModelEndpoint` and an `LlmChatModelRequest` (`LlmModelRequestMapper` does what
  the gateway does) and hands both to one chat model: no store, no routing, no retries.

Run any of them (a paid call to OpenAI). The key comes from the repository's `mc.env`,
as for the other demos (`McEnv`), unless `OPENAI_API_KEY` is set in the environment:

```bash
mvn -f llm/mc-llm-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.llm.demo.LlmChatWithOurModelBundleDemo -Dexec.args="Name three rivers in Germany."
```

## 1. Through LlmChatGateway, with our models

```xml
<dependency>
    <groupId>ai.mindconnect</groupId>
    <artifactId>mc-llm-builder</artifactId>
</dependency>
<dependency>
    <groupId>ai.mindconnect</groupId>
    <artifactId>mc-llm-model-standard</artifactId>
</dependency>
```

```java
try (LlmGatewayBundle llm = new LlmGatewayBuilder()
        .standardModelBundle()                              // a chat model per provider family, closed with the gateway bundle
        .config(LlmConfig.builder()
                .name("openai-mini")
                .provider(StandardLlmModelProvider.OPENAI)
                .model("gpt-6-luna")
                .apiKey("${OPENAI_API_KEY}")
                .build(),
                LlmConfig.alias("agent-default", "openai-mini"))    // callers keep the name, the model may change
        .build()) {                                            // configs in memory, ${VAR} from the environment
    llm.chatGateway().chatStreaming(LlmChatGatewayRequest.of("agent-default",
            List.of(LlmMessage.user("Name three rivers in Germany."))), chunk -> ...);
}
```

The caller knows the name of a config, nothing else: no provider, no model, no key.
The builder keeps the configs in memory for the `local` namespace and resolves `${VAR}`
from the process environment; `.configRepository(...)`, `.priceRepository(...)` and
`.secretResolver(...)` replace
those defaults, with a store whose `LlmScopeSupplier` answers per call for a host that
serves several namespaces. Only the providers whose chat models you hand in are reachable; a config
naming another provider fails at the call.
[`LlmGatewayConfiguration`](../mc-llm-gateway-app/src/main/java/ai/mindconnect/llm/gateway/app/LlmGatewayConfiguration.java)
wires the same for the REST server.

`LlmChatWithOurModelBundleDemo` is this code as a program; `OurLlmChatModelDemo`
calls OpenAI's chat model from `LlmStandardModelBundle` alone, without the gateway.

## 2. Through LlmChatModel, with a chat model of your own

```xml
<dependency>
    <groupId>ai.mindconnect</groupId>
    <artifactId>mc-llm-model-api</artifactId>
</dependency>
<dependency>
    <groupId>com.openai</groupId>
    <artifactId>openai-java</artifactId>
</dependency>
```

[`OpenAiSdkChatModel`](src/main/java/ai/mindconnect/llm/demo/adapter/openaisdk/OpenAiSdkChatModel.java)
implements `LlmChatModel`: it turns an `LlmChatModelRequest` into the SDK's
`ChatCompletionCreateParams`, streams the answer back as `LlmChatStreamChunk`s, reassembles
tool calls for the `LlmCallEvent` and turns rate limits and server errors into
`LlmTransientException`. The SDK's own retries are off, because retrying is the
gateway's job.

`OwnLlmChatModelDemo` calls it directly, with a config turned into what a model takes:

```java
LlmChatModel chatModel = new OpenAiSdkChatModel();
chatModel.chatStreaming(LlmModelRequestMapper.endpoint(config),
        LlmModelRequestMapper.chatRequest(config, LlmChatGatewayRequest.of(config.name(), messages)),
        chunk -> { if (chunk instanceof LlmChatStreamChunk.TextDelta d) System.out.print(d.text()); },
        Cancellation.none(), LlmCallListener.NOOP);
```

The same chat model plugs into the gateway, and callers again only name the
config. `LlmChatWithOwnChatModelDemo` wires it with the configs in memory:

```java
LlmConfigRepository configs = new InMemoryLlmConfigRepository(LlmScopeSupplier.fixed("demo"));
configs.save(config);                                   // model, endpoint, key: ${VAR} placeholders allowed

LlmChatGateway chat = new DefaultLlmChatGateway(configs,
        Map.of(StandardLlmModelProviderId.OPENAI.id(), new OpenAiSdkChatModel()),
        LlmConfigResolver::resolved);                   // placeholders from the process environment

chat.chatStreaming(LlmChatGatewayRequest.of("agent-default", messages), chunk -> ...);
```

`OpenAiSdkChatModelTest` runs the chat model against a local server that answers like
OpenAI: text, tool calls, a tool round trip and a rate limit, without network or cost.
[`LlmChatGatewayWithConfigInMemoryTest`](src/test/java/ai/mindconnect/llm/demo/LlmChatGatewayWithConfigInMemoryTest.java)
does the same through `LlmChatGateway`.

## What this demo shows about the API

- A chat model of one's own needs `mc-llm-model-api` only; the SDK brings okhttp, Jackson and
  Kotlin, and only to whoever picks it. (This module carries both ways, so it has both
  sets of dependencies; `OpenAiSdkChatModel` itself imports nothing beyond the model API and the SDK.)
- Our models bring their HTTP client and mapper: `LlmStandardModelBundle.create()` needs nothing
  from the caller, and the `LlmGatewayBundle` it is given to through `modelBundle(...)` closes the
  client, so a program ends without stopping okhttp by hand.
