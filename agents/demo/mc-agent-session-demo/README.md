# mc-agent-session-demo

**Session user:** A Java developer who wants more than the loop — sessions the runtime keeps, turns
that wait for a person, guards, hooks — still inside their own program, without a server.

`SessionRuntimeBuilder` (`mc-agent-session-builder`) puts the runtime and its default capabilities
together; the program opens a session for an agent and talks in it. Every demo is one class with a
`main` (the redaction demo adds the plugin it shows); nothing else is written by the user.

## The shortest program

[`SessionDemo`](src/main/java/ai/mindconnect/demo/session/SessionDemo.java):

```java
AgentDefinition assistant = AgentDefinition.of("assistant", "gpt-6-luna")
        .withDescription("Knows the warehouse.")
        .withInstructions("You answer questions about the warehouse in one sentence. Use the tools.")
        .withTools("in_stock");

try (SessionRuntime runtime = new SessionRuntimeBuilder()
        .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                .withApiKey(System.getenv("OPENAI_API_KEY")))
        .tool(MethodTool.of(new Warehouse()::inStock))
        .build();
     SessionHandle session = runtime.openSession(SessionSpec.of(assistant))) {
    System.out.println(session.ask("How many chairs and desks are in stock?"));
    System.out.println(session.ask("And how many of both together?"));
}
```

```
There are 12 chairs and 3 desks in stock.
There are 15 chairs and desks altogether.
```

The agent is offered the tools it names. `openSession` opens a session and hands out a `SessionHandle`
for it: the turns of that session are asked there without naming it each time, and closing the handle (or
the runtime) lets go of its listeners. Behind it the runtime hands out two services, `sessionService()` and
`turnService()` ([containers and services](../../../website/docs/agents/architecture.md#containers-and-services)),
which do the same by session id, for a host that serves many sessions. On the handle, `run(SessionTurnRequest.text(…))` returns the `Turn` for a turn that may stop to ask, and
`ask(question, answerer)` answers what it asks on the spot. A program that shows the turn while it runs uses
`submit(request, turnListener)`: `onEvent` for each whole step, `onDelta` for each piece the model writes,
`onWaiting(turn)` each time the turn stands still with what it asks (answered with `submitResume(answers)`,
or with `resume(answers)`, which waits again), `onEnded(turn)` once. `runtime.openExistingSession(sessionId)` hands out
a handle on a session that exists, `findTurn(turnId)` reads a turn of the session, and
`getSubAgentSessions()` lists the sessions its sub-agents work in.

## The other demos

| Class | What it shows |
|-------|---------------|
| [`ApprovalDemo`](src/main/java/ai/mindconnect/demo/session/ApprovalDemo.java) | `permissionRule(PermissionRule.ask("bash"))`, and `file_write`, which changes things, asks without a rule: the `TurnListener` of `submit` streams the turn, `onWaiting(turn)` reads `y`/`n` per call and `submitResume` carries the answers |
| [`BackgroundApprovalDemo`](src/main/java/ai/mindconnect/demo/session/BackgroundApprovalDemo.java) | a background sub-agent's approval heard by the `SessionListener` of the lead's session while no turn of the lead runs: `onWaiting(turn)` answers it with the lead's `session.submitResume(…)`, which finds the operator's turn in the tree, and `onEvent(SessionLifecycleEvent)` with a `StatusChanged` tells when the tree is `IDLE`; `setting(PermissionPlugin.APPROVAL_TIME_LIMIT, …)` |
| [`BackgroundSubAgentDemo`](src/main/java/ai/mindconnect/demo/session/BackgroundSubAgentDemo.java) | `run_agent` with `"background": true`: the lead's turn goes on while the sub-agent works, and its answer arrives as a message of the lead's session |
| [`SkillDemo`](src/main/java/ai/mindconnect/demo/session/SkillDemo.java) | a skill from a `SKILL.md` file, `skillDirectory(path)`, and one written in code, `skill(...)`; the agent loads the one it needs |
| [`SubAgentDemo`](src/main/java/ai/mindconnect/demo/session/SubAgentDemo.java) | `withSubAgents("web-researcher", "stock-keeper")`: a web researcher given in code, `agent(...)`, and a stock keeper from an agent file, `agentDirectory(path)`, whose tool is an annotated method; each in a session of its own |
| [`LeadAgentDemo`](src/main/java/ai/mindconnect/demo/session/LeadAgentDemo.java) | a lead agent plans, hands the parts to sub-agents, hears from one while it works (`send_to_parent`), checks the copywriter's text with a tool only the lead has (`MethodTool`), which holds the house rules, and asks for rework; printed by one `SessionListener` of the lead's session, which hears its sub-agents' sessions too and, with the status `IDLE`, the end of the lead's further turns |
| [`SteeringDemo`](src/main/java/ai/mindconnect/demo/session/SteeringDemo.java) | the program steers the running turn with `session.steer(…)` when the first tool call starts; the turn takes the message up once that call is done, and the listener is told when |
| [`FollowUpDemo`](src/main/java/ai/mindconnect/demo/session/FollowUpDemo.java) | `submit` sets a question going and a `run` asked meanwhile waits in line as the next turn; `findTurn(id)` reads the first one's answer |
| [`ForkDemo`](src/main/java/ai/mindconnect/demo/session/ForkDemo.java) | `original.fork()`: original and fork share the first exchange and each gets its own follow-up; `sessionService().getSessions(user)` lists the sessions, newest first |
| [`StreamingDemo`](src/main/java/ai/mindconnect/demo/session/StreamingDemo.java) | the answer token by token through the `TurnListener` of `submit` (`onDelta`, `onEnded`), and its cost |
| [`ImageDemo`](src/main/java/ai/mindconnect/demo/session/ImageDemo.java) | a question about a picture shipped as a resource: `session.run(SessionTurnRequest.of(List.of(text, ContentPart.Image.of(bytes, "image/png"))))` |
| [`GuardDemo`](src/main/java/ai/mindconnect/demo/session/GuardDemo.java) | `inputGuard` refuses a rude message before a turn exists (`TurnRefusedException` with its reason), `outputGuard` adds a disclaimer with `withText` |
| [`ModelCallHookDemo`](src/main/java/ai/mindconnect/demo/session/ModelCallHookDemo.java) | a hook on `SessionHook.MODEL_CALL`, `plugin(Plugin.before(...))`, changes what the model reads, not what the session stores |
| [`BashGuardDemo`](src/main/java/ai/mindconnect/demo/session/BashGuardDemo.java) | a plugin made with `Plugin.before(SessionHook.TOOL_CALL, …)` steps in before every tool call and refuses bash commands with a forbidden pattern; the refusal is the tool's result, and the agent carries on |
| [`RedactionDemo`](src/main/java/ai/mindconnect/demo/session/RedactionDemo.java) + [`RedactionPlugin`](src/main/java/ai/mindconnect/demo/session/RedactionPlugin.java) | names (and the session owner's), e-mail addresses and phone numbers as placeholders for every model call of the session — turn, title, summary — the originals for tools, session and user, also in the streamed answer |
| [`OwnStorageDemo`](src/main/java/ai/mindconnect/demo/session/OwnStorageDemo.java) | the program's own store for sessions and messages: the two ports `SessionRepository` and `SessionMessageRepository`, thirteen methods, provided by one `Plugin.of(…)` given to `plugin(…)`; after the turn the program's map holds the conversation. Its test runs `SessionStoreContract` (the `mc-agent-session` test-jar) against the store, as a program would test its own |
| [`RestartDemo`](src/main/java/ai/mindconnect/demo/session/RestartDemo.java) | `dataDirectory(path)` keeps the sessions on files, `plugin(new FileTaskQueuePlugin())` with `setting(InstallationSetting.TASK_QUEUE_PERSISTENCE, InstallationSetting.FILE)` the turns: a second runtime continues the session by its id (`runtime.openExistingSession(id)`), a third finds a turn that waited for an approval across the restart by its id (`session.findTurn`) and answers it (`session.resume`) |
| [`SettingsDemo`](src/main/java/ai/mindconnect/demo/session/SettingsDemo.java) | plugin and tool settings in code (`setting(SubAgentPlugin.MAX_DEPTH, 3)`, `setting(WebSearchToolFactory.API_KEY, …)`) and from a `SettingSource`, and the list of every setting the runtime has, a secret (`setting.secret()`) shown as set or not, never its value; no model call |
| [`LoopAndSessionDemo`](src/main/java/ai/mindconnect/demo/session/LoopAndSessionDemo.java) | one `AgentDefinition` on the bare loop and in a session |
| [`ToolboxDemo`](src/main/java/ai/mindconnect/demo/session/ToolboxDemo.java) | everything at once: shipped tools, approval, a question to the user, a skill and a sub-agent from directories ([`src/main/resources`](src/main/resources)) |

## Run

Each demo makes paid calls to OpenAI; `SubAgentDemo` and `ToolboxDemo` to Tavily too. From the
repository root:

```bash
export OPENAI_API_KEY=... TAVILY_API_KEY=...
mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.SessionDemo
printf 'y\ny\n' | mvn -q -f agents/demo/mc-agent-session-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.session.ApprovalDemo
```

## What it pulls in

```
mc-agent-session-demo
+- mc-agent-bundle (type pom)     -> the loop and the session builder, the model (mc-llm-builder,
|                                    mc-llm-model-standard, mc-agent-loop-llm), the built-in tools,
|                                    @ToolMethod, sessions and turns on files (RestartDemo)
+- mc-agent-session test-jar      (test scope: SessionStoreContract, for OwnStorageDemoTest)
\- slf4j-simple (runtime; simplelogger.properties keeps the libraries at WARN)
```

Outside this repository, import `mc-bom` and leave the version out.
