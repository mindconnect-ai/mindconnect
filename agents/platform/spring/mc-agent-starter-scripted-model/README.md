# mc-agent-starter-scripted-model

A model that costs nothing, for a running Spring Boot server under test: the LLM provider
`scripted`. It asks no model; the user message is the script, so a test — or a person in the
chat — decides what the "model" does round by round. It is in no distribution.

## Switching it on

Put the module on the application's class path (the admin UI app has the Maven profile
`scripted-model` for that) and set:

```properties
mindconnect.llm.scripted.enabled=true
mindconnect.llm.configs.scripted.provider=scripted
mindconnect.llm.configs.scripted.model=scripted
mindconnect.llm.default-config=scripted
```

```bash
mvn -f agents/platform/spring/mc-agent-admin-ui-app/pom.xml spring-boot:run -Pscripted-model \
    -Dspring-boot.run.arguments="--mindconnect.llm.scripted.enabled=true --mindconnect.llm.configs.scripted.provider=scripted --mindconnect.llm.configs.scripted.model=scripted --mindconnect.llm.default-config=scripted"
```

The start logs a warning that the scripted model is on. Without the property the module does
nothing.

The model itself is in `mc-llm-model-scripted`, without Spring: a host that builds its runtime by
hand adds `new ScriptedModelPlugin()`; this starter only adds that plugin when the property is set.

## Script

A message is a script when its first line is `#script`; each following line is one round of the
turn. The round is counted from the conversation (assistant messages after the latest user
message), so the model keeps no state: a turn resumed after an approval or a restart goes on
where it stood.

| Line | The round |
|------|-----------|
| `call <tool> <json>` | calls the tool with these arguments |
| `+call <tool> <json>` | adds a parallel call to the round above |
| `answer <text>` | answers, streamed word by word; ends the turn |
| `stream <chunks> <millis> <text>` | answers in `<chunks>` pieces, pausing `<millis>` before each |
| `hold <millis>` | (no round) the next round waits this long before it says anything |
| `fail <status> <message>` | fails as a provider error with this HTTP status |
| `loop <tool> <json>` | calls the tool in this and every later round, to the round cap |

In an answer, `{results}` stands for the results of the previous round's calls (joined by
` | `) and `{roles}` for who said each message the model was sent (`user,assistant,tool,…`).

A sub-agent gets its own script as the task its caller passes:
`call run_agent {"name":"helper","message":"#script\nanswer Hi from the helper."}`.

A message that is no script is answered `Scripted reply to: <its first line>`; a round that would
call a tool when none is offered (the closing call at the round cap) answers
`Answered without tools.`; past the last line the model answers `The script has ended.`. Held and
streamed rounds stop when the turn is stopped, as a provider's connection would be closed.
