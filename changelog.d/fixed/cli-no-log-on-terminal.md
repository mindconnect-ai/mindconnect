- **agents:** **the CLI writes no log lines to the terminal.** Warnings and a failed model call's stack
  trace used to break into the chat; every log line now goes to the files in `logs/` of the home, and
  the terminal keeps its one `[Error: …]` line.
