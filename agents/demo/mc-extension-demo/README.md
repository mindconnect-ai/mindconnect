# mc-extension-demo

**Extension author:** A Java developer who brings tools, agents, a runtime plugin and screens to the
Admin UI as one jar, without changing the host.

A short fantasy adventure with the LLM as game master. The jar says what it brings in its manifest,
[`META-INF/mindconnect/extension.json`](src/main/resources/META-INF/mindconnect/extension.json) (id
`demo-dungeon`, switched off by default); the host reads it at start and lists the extension under
Install → Extensions. There is no `main`: the jar goes on the classpath of a host.

| Class | What it shows |
|-------|---------------|
| [`DiceToolFactory`](src/main/java/ai/mindconnect/extension/demo/DiceToolFactory.java) + [`DiceTool`](src/main/java/ai/mindconnect/extension/demo/DiceTool.java) | the tool `demo_dice`, registered in `META-INF/services` and named in the manifest under `contributes.tools.providers` |
| [`StateToolFactory`](src/main/java/ai/mindconnect/extension/demo/StateToolFactory.java) + [`StateTool`](src/main/java/ai/mindconnect/extension/demo/StateTool.java) | `demo_state`, with which the game master saves the character's state into the adventure of its session; unavailable on a host without the demo plugin |
| [`DemoPlugin`](src/main/java/ai/mindconnect/extension/demo/DemoPlugin.java) | the runtime plugin (`contributes.features`): provides `LlmCallCounter` and the `DiceRollRepository`, and decorates the core port `LlmCallTraceRepository` (`contributes.decorates`) |
| [`CountingTraceRepository`](src/main/java/ai/mindconnect/extension/demo/CountingTraceRepository.java) | the decorator: counts every saved trace, so every LLM call, sub-agents included, and passes everything through |
| [`DemoStore`](src/main/java/ai/mindconnect/extension/demo/DemoStore.java), [`FileDiceRollRepository`](src/main/java/ai/mindconnect/extension/demo/FileDiceRollRepository.java), [`PgDiceRollRepository`](src/main/java/ai/mindconnect/extension/demo/PgDiceRollRepository.java) | stores of the extension's own per namespace (`contributes.persistence`): files under `<namespace>/ext/demo-dungeon/`, rows in the schema `ext_demo_dungeon`, or memory — never the core's tables |
| [`DemoDungeonAutoConfiguration`](src/main/java/ai/mindconnect/extension/demo/DemoDungeonAutoConfiguration.java) | how the jar joins a Spring host: the plugin and the controller as beans of an auto-configuration, not component scanning |
| [`DungeonController`](src/main/java/ai/mindconnect/extension/demo/DungeonController.java) + [`DungeonPage`](src/main/java/ai/mindconnect/extension/demo/DungeonPage.java) | the screen **Dungeon demo** (`/admin/demo-dungeon`): each adventure is a session with the game master, every action and every roll a turn |
| [`DiceStatsPage`](src/main/java/ai/mindconnect/extension/demo/DiceStatsPage.java) | the screen **Dice statistics** (`/admin/demo-dungeon/stats`): how often each face came up per day, as a `chart` of `mc-semantic-ui-ext-chart` |

The agent `dungeon-master` is seeded from
[`initial-data/agent-definitions/dungeon-master.json`](src/main/resources/initial-data/agent-definitions/dungeon-master.json)
(`contributes.content`). The manifest, step by step: [Extensions and plugins](../../../website/docs/agents/extensions.md).

## Run

Build the jar and put it on the Admin UI's classpath; an admin switches it on for a namespace under
Install → Extensions. The game master makes paid model calls through the namespace's LLM config `agent-default`.

```bash
java -cp mc-agent-admin-ui-app-*-exec.jar \
     -Dloader.path=mc-extension-demo-*.jar \
     org.springframework.boot.loader.launch.PropertiesLauncher
```

## Tests

The tests under `src/test` check the dice tool, the stores, the statistics, the pages, the state tool, the
trace decorator and that only the player can forget an adventure; none calls a model.

```bash
mvn -q -f agents/demo/mc-extension-demo/pom.xml test
```
