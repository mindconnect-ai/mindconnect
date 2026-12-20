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
- **agents:** **a line entered in the CLI is never left unsent.** One entered just as the turn
  ended, which no turn takes any more, is sent as the session's next message and shown like the
  others, instead of waiting as a draft at the prompt.
- **agents:** **at an approval in the CLI, a sentence says what to do instead.** Typed in place
  of `y`, `a` or `n`, it denies the call and is said to the agent that asked, which reads it right
  after the denial. Only `y`, `yes`, `a`, `n` and `no` are keys now; before, any word was taken by
  its first letter.
- **agents:** **the CLI shows an approval of `file_write` or `file_edit` as a diff** of what the
  call would change in the file, coloured, instead of the arguments with the whole text in one line.
