# mindconnect

Maven monorepo for building LLM-powered agents. Java 21; the deployable apps use
Spring Boot 3.5, the libraries are plain Java. Packages: `ai.mindconnect.*`.

Seven areas (plus `mc-java-parent` and `mc-bom` at the root); `common/` is
shared, and `agents/` builds on the others:

| Area | What it is |
|------|------------|
| `common/` | dependency-light shared libraries (domain primitives, JSON-Schema subset, files, MiniScript, seeding, plugins) |
| `taskqueue/` | dependency-free task queue: virtual-thread workers, suspend/resume, retries, cron, optional Postgres store |
| `workflow/` | small workflow engine, embeddable as a library: typed steps, scoped variables, script steps, admin UI |
| `llm/` | the LLM gateway: talking to a model by the name of its config, and managing those configs |
| `conversation/` | conversations between people and bots, on the own chat page or in a channel |
| `filestore/` | uploaded files addressed by id |
| `agents/` | the agent runtime: turn loop, tool dispatch, sub-agents, approvals, vector store, REST and admin UI apps |

`agents/` splits along an api/adapter seam: `mc-<x>-api` modules hold domain
and ports, the base module `mc-<x>` the service and in-memory adapters, and
`mc-<x>-file` / `mc-<x>-pg` the stores beside it. Each area has a README; read it before
working there. How the areas fit, the seams and the patterns with a name:
`doc/agent/architecture.md`. Decisions that would otherwise be made again:
`doc/decisions/`.

## Hard rules

- Everything that lands in the repository is English: code, comments, javadoc,
  docs, commit messages, PR titles and bodies. Conversation can be German.
- No framework in an `-api` or base module or an engine. In `agents/`, Spring lives
  under `agents/platform/spring/` and nowhere else (held by `LevelDependencyTest`, whose
  list of exceptions is empty; the demos are left out), Quarkus under `agents/platform/quarkus/`,
  and a rule both hosts need goes into a framework-free module beside them; elsewhere Spring wiring only in a starter,
  an `-app`, `-rest` or `-ui` module. Controllers are thin.
- One responsibility per class; a name says what the thing is for (no
  `Helper`, `Util`, `Manager`); one constructor per class; Javadoc says why,
  never what or history. The full conventions, with examples:
  `doc/agent/conventions.md`.
- Look left and right before you write: grep for the noun and the method you
  are about to create and reuse what exists; the patterns with a name are in
  `doc/agent/architecture.md`. Ten lines two modules need are extracted, not
  copied.
- Surgical changes: touch only what the task needs, match the surrounding
  style, one topic per PR. Something you notice outside the task goes into
  `doc/known-gaps.md`, not into the diff.
- A failing test is fixed in the code, never deleted or disabled. Test sources
  stay untouched by a rename, move or split.
- Before you say "done": the tests of every module you touched and the
  area's ArchUnit rules are green (`/verify`, or the two Maven calls below).
- A user-facing change needs a changelog fragment `changelog.d/<section>/<branch-slug>.md`
  (`added`, `changed`, `deprecated`, `removed`, `fixed`, `security`), never an edit
  of `CHANGELOG.md`; refactorings, tests, docs and build plumbing need none
  (label the PR `no-changelog`). See `changelog.d/README.md`.
- Do **not** add a `Co-Authored-By` trailer to commits.
- Keep `website/docs/` in step with behaviour you change.

## Build and verify

```bash
mvn -f <module>/pom.xml test           # one module
mvn -f <area>/*-arch-tests/pom.xml test  # the area's ArchUnit rules against the frozen store
mvn -f <module>/pom.xml test -Dtest=<Class>#<method>
mvn -f agents/pom.xml clean install    # one area, incl. its parent
mvn clean install -DskipTests          # everything, from the root aggregator
```

Build parent POMs and `-api` modules before what depends on them; after changing
a shared module, rebuild it before its dependents. Some tests skip themselves
without their service (pgvector Postgres on 5433, an LM Studio model): a green
run may mean "skipped", read the `Tests run:` and `Skipped:` counts. Tests
that call a real, paid model — the `*LiveTest` classes of
`mc-llm-model-standard`, `mc-agent-loop` and `mc-agent-loop-builder`, the OpenAI tests of
`mc-agent-protocol-openai` — run only when asked for on the command line,
`mvn -f <module>/pom.xml test -Dlive.tests=true`, and then only with their
switch and key in `mc.env` or the environment: `LLM_TEST=true` and the
provider's key (`OPENAI_API_KEY`, `ANTHROPIC_API_KEY`, `GEMINI_API_KEY`) for
the model tests, `TEST_OPENAI=true` and `OPENAI_API_KEY` for the others. A
plain `mvn test` never calls a model, whatever `mc.env` says.

## Branch, run

Branches start from `next`, the active development; `main` is the released
state. Run `./after-branch-creation.sh` once per clone: builds install as
`0.x.y-<branch>-SNAPSHOT`, so parallel clones never overwrite each other in
`~/.m2`. Secrets live in the git-ignored `mc.env`.

```bash
mvn -f agents/platform/spring/mc-agent-admin-ui-app/pom.xml spring-boot:run   # admin UI, port 9090
mvn -f agents/platform/spring/mc-agent-api-app/pom.xml spring-boot:run        # REST + SSE
mvn -f agents/platform/spring/mc-agent-cli/pom.xml spring-boot:run            # CLI
```

The admin UI needs `MINDCONNECT_ENCRYPTION_SECRET_KEY` (16, 24 or 32 chars).

## Code conventions

The full list is the "Code Conventions" section of `CLAUDE.md`; the short
form:

- Think before coding; ask when two readings lead to different code.
  Minimum code, surgical changes, one topic per PR, a check for every step.
- Hexagonal per module pair: domain and ports in `-core`, adapters in the
  sibling or `adapter/postgres/`, Spring wiring only in `springstarter/`.
  No framework in a `-core` module or an engine. Controllers are thin.
- One responsibility per class; ~300 lines per class and ~50 per method are
  a reason to look. Class names are singular and name the pattern
  (Registry, Resolver, Policy, Factory, Repository, Converter, Renderer…);
  no `Helper`, `Util`, `Support`, `Holder`, `Manager`. Converter means both
  directions. Definition : Instance for configured vs running.
- One constructor per class. Imports, never inline fully qualified names.
  No copy-paste between sibling modules.
- Javadoc says why, one paragraph, present tense, no history, no design
  note references, no restating the signature.
- SLF4J only; one injected `ObjectMapper`; exceptions keep their cause; no
  literal control characters in source.
