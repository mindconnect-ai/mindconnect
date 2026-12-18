# mc-agent-spring-demo

**Spring user:** A Java developer with a Spring Boot application who wants an agent in it, from the
starter, with as little of their own as possible.

[`SpringBootDemo`](src/main/java/ai/mindconnect/demo/spring/SpringBootDemo.java) is one
`@SpringBootApplication` class and [`application.yaml`](src/main/resources/application.yaml). The model
stands in `application.yaml`; one bean with a `@ToolMethod` is the agent's tool. The `CommandLineRunner`
injects the `ManagementRuntime` bean the starter exports — it acts for whoever the calling thread
carries; in a runner nobody is bound, so it acts as the system of the application's one namespace,
`local` — opens a session, asks one question and prints the answer:

```
> What time is it in Canberra?
It is 9:41 in Canberra.
```

## What the application says itself

| What | Why |
|------|-----|
| `mc-agent-starter-bundle` (type pom) and `spring-boot-starter` | one dependency for a Spring application with agents; Spring Boot and its logging |
| `spring.main.web-application-type: none` | no web server: the application asks once and ends |
| `mindconnect.persistence.kind: memory` | sessions and agents in memory: nothing outlives the run |
| `mindconnect.data.base-dir` | the runtime's files under the temporary directory, not `./data` in the working directory |
| `mindconnect.llm.configs.openai` | the model: provider, `gpt-6-luna`, and the key as the reference `${OPENAI_API_KEY}`, which the gateway resolves at each call. A config of the properties is never stored, so no key lands anywhere; the agent names it as its model, `openai` |
| the `WorldClock` bean with `@ToolMethod` | the agent's one tool, `current_time`, which the agent names with `withTools(...)`. It only reads the clock: a tool which changes things asks by default, and nobody answers in a runner |

No encryption key is needed: nothing is stored that carries a key.

`SpringBootDemoTest` starts the application with its `application.yaml` and a chat the test speaks for,
and sees the runner print the answer, the call routed by the config of `application.yaml` and the tool
offered: the wiring is checked without a model call.

## Run

A paid call to OpenAI. From the repository root:

```bash
export OPENAI_API_KEY=...
mvn -q -f agents/demo/mc-agent-spring-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.spring.SpringBootDemo
```

The answer is one sentence with the current time in Canberra; the starter logs nothing at the
application's level `warn`.
