- **agents:** **the chat composer takes slash commands.** `/new`, `/fork-as-child`, `/compress`,
  `/cd [path]` and `/model` act on the chat without asking the model; `/<skill> <request>` sends the
  message with a line that makes the agent load that skill first. Other text that begins with a slash
  is sent as before. A module adds a command by contributing a `ChatCommand` to the plugin registry;
  `ChatUiInput` takes the contributed commands as a new component.
