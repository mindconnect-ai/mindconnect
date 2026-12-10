- **agents:** **browser smoke tests of the chat.** `mc-agent-browser-tests` opens the chat of the
  admin UI app, running on the scripted model, in headless Chromium and checks what only shows when
  the page draws: approval cards, the running tool and typing bubble, Stop, a reload mid-turn,
  background sub-agents, the round cap, the changed-agent hint. Opt-in with `-Pbrowser-tests`.
