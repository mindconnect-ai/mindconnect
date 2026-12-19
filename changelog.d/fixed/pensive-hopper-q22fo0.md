- **agents:** **the CLI's runnable jar starts again.** `java -jar mc-agent-cli-<version>-exec.jar`
  ended at once with exit code 1 and an empty terminal: `mc-llm-management`
  was declared for tests only, so the jar lacked a class the runtime needs
  (`NoClassDefFoundError: LlmConfigPlugin`, written to `logs/agent-cli.log` only).
- **agents:** **`bash` returns the end of a long output, not only its start.** Of an output longer
  than 30,000 characters the tool kept the first 30,000 and dropped the rest, which for a build is
  the line that says whether it passed. It now returns the first 10,000 and the last 20,000
  characters and writes all of it to a file the result names, to search with `grep` instead of
  running the command again.
- **agents:** **the CLI says on the terminal why it stopped.** A failure at start ended the CLI
  with an empty terminal and the reason in a log file only.
- **agents:** **the CLI no longer writes `logs/` into the directory it is started in**, which is the
  user's project: its log files are in `~/.mindconnect/logs` (`$MC_HOME/logs`).
- **agents:** **the CLI follows a turn to its end after an approval.** About once in twenty
  approvals the prompt came back right after the answer, without the agent's reply, while the turn
  went on unseen.
- **agents:** **the CLI and `mc` print UTF-8 under a locale without an encoding.** Under `POSIX`
  (a container, a bare SSH session) every non-ASCII character of an answer came out as `?`.
