- **agents:** **hooks in the user's `settings.json`.** `hooks.preToolUse` and `hooks.postToolUse` name
  shell commands run around the calls of the tools they name; a `preToolUse` command that fails keeps
  the call from running, a `postToolUse` command that fails is told to the model with the result. A
  project's file names no hooks that count. Wherever `SettingsFilePlugin` is installed: the CLI, `mc`
  and `DirectorySessionRuntimeBuilder`.
