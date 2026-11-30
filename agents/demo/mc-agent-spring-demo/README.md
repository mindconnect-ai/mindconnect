# mc-agent-spring-demo

**Spring user:** A Java developer with a Spring Boot application who wants an agent in it, from the
starter, with as little of their own as possible.

[`SpringBootDemo`](src/main/java/ai/mindconnect/demo/spring/SpringBootDemo.java) is one
`@SpringBootApplication` class and [`application.yaml`](src/main/resources/application.yaml). Its
`CommandLineRunner` injects the `SessionRuntime` bean the starter exports and the `LlmConfigRepository`,
stores the model configuration its agent names, opens a session, asks one question and prints the answer:

```
> What is the capital of Australia?
The capital of Australia is Canberra.
```

## What the application says itself

| What | Why |
|------|-----|
| `mc-agent-starter-bundle` (type pom) and `spring-boot-starter` | one dependency for a Spring application with agents; Spring Boot and its logging |
| `spring.main.web-application-type: none` | no web server: the application asks once and ends |
| `mindconnect.persistence: memory` | sessions, agents and model configurations in memory: no store on disk, no API key written to a file |
| `mindconnect.data.base-dir` | the runtime's files under the temporary directory, not `./data` in the working directory |
| `llmConfigs.save(LlmConfig...)` in the runner | the starter reads no model from properties: a model is a stored configuration, and the agent names it with `withModel("openai")` |

No encryption key is needed: without an `EncryptionHelper` bean the configurations are kept as they
are. The agent uses no tools; one that does meets the default that a tool which changes things asks,
and nobody answers in a runner — `mindconnect.agent.tools.unruled` or permission rules decide that.

`SpringBootDemoTest` starts the application with its `application.yaml` and a chat the test speaks for,
and sees the runner print the answer: the wiring is checked without a model call.

## Run

A paid call to OpenAI. From the repository root:

```bash
export OPENAI_API_KEY=...
mvn -q -f agents/demo/mc-agent-spring-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.spring.SpringBootDemo
```

The MCP starter of the bundle logs one warning that it finds no seeded MCP servers
(`initial-data/mcp-servers`); the application has none.
