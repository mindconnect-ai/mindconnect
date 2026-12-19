- **agents:** **the CLI takes keys while a turn runs.** An input line stays under the turn's
  output: Esc or Ctrl+C cancels the turn, and a line entered there is said into it and taken up
  after the step under way, as in other coding harnesses. What the turn does now — asking the model,
  the tools that run — shows just above the input line. Before, the only key was `q` and Enter, to
  cancel. The CLI's terminal is JLine's now, which also keeps the lines typed in a session for the
  arrow keys.
- **agents:** **the CLI stays with the session until it rests.** A turn the session starts after
  the one shown — the messages said into a turn that ended or was cancelled before taking them up,
  or a follow-up said elsewhere — is shown as it runs, with the same input line, instead of going on
  unseen behind the prompt.
