- **agents:** **the CLI's runnable jar starts again.** `java -jar mc-agent-cli-<version>-exec.jar`
  and `spring-boot:run` ended at once with exit code 1 and an empty terminal: `mc-llm-management`
  was declared for tests only, so the jar lacked a class the runtime needs
  (`NoClassDefFoundError: LlmConfigPlugin`, written to `logs/agent-cli.log` only).
