# mc-agent-browser-tests

Browser smoke tests of the chat. The admin UI app is started the way `mc-agent-smoke-tests` starts it
(random port on 127.0.0.1, its own data directory, the scripted model as its only LLM config; the
classes come from that module's test jar), and its chat page is driven in headless Chromium through
Playwright for Java. The tests check only what shows when the page draws: approval cards, the running
tool card and the typing bubble, Stop, a reload in the middle of a turn, background sub-agents, the
round cap, the changed-agent hint at three window sizes. What the REST API and the streams say is
covered by `mc-agent-smoke-tests`.

## Running

The suite is off in the normal build; the profile `browser-tests` switches it on:

```bash
mvn -o install -DskipTests                     # once, from the repository root
mvn -o test -Pbrowser-tests -f agents/platform/spring/mc-agent-browser-tests/pom.xml
```

It needs Chromium for Playwright 1.49 (`chromium-1148`) in Playwright's cache
(`~/Library/Caches/ms-playwright` on macOS, `~/.cache/ms-playwright` on Linux). Playwright is told
never to download one; without it every test is skipped with the reason. To install it once:

```bash
mvn exec:java -Dexec.mainClass=com.microsoft.playwright.CLI -Dexec.classpathScope=test \
    -Dexec.args="install chromium" -f agents/platform/spring/mc-agent-browser-tests/pom.xml
```

A failing test leaves a full-page screenshot in `target/browser-failures/`, the application's log is
`target/smoke-tests.log`.

## Writing a test

Extend `ChatInBrowser`: `open(session)`, `send(script(...))`, then wait on what the page shows with
Playwright's `assertThat(locator)` — never on `networkidle`, never with a sleep. A test that states a
known defect stays, disabled with `@Disabled("known defect: …")`.
