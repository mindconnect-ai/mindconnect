- **agents:** **an agent's Max Iterations is now the round cap of a turn, and reaching it no longer ends the turn without an answer.**
  The loop ran on a fixed cap of 10 tool-call rounds whatever the agent's
  `maxIterations` said, and at the cap it refused the calls and ended the turn
  with nothing for the user or the calling agent. The cap now comes from the
  agent definition, and the model call after the last allowed round may call no
  tool (`tool_choice: none`): its answer completes the turn, with a note in the
  chat, for a lead that called the agent, and as `roundCap` on the REST `done`
  frame. The seeded `web-researcher`, `url-reader` and `file-finder` get caps
  that fit their prompts (12, 6, 8).
