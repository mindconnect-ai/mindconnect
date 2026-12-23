# Code conventions

The rules every change follows, by a person or an agent, with examples from
this repository. Match them in new code; `/tidy-inspect` reports where existing code
misses them, `/tidy` moves it towards them one topic at a time. The
lines a tool can decide are ArchUnit rules (see the last section); the rest is
judgement. `/rule` adds or sharpens a line here.

## Before you write: look left and right

Most redundancy comes from not looking. Before you create a class or a
method:

- grep for the noun and the verb you are about to use (`grep -rn "class .*Price" --include=*.java`);
  a `LlmPriceList` next to an `LlmPricing` is a finding;
- read "Patterns with a name" in [architecture.md](architecture.md): typed ids,
  the `ScopeSupplier` at the adapter, `Plugin`, installers in the owning module, one
  injected `ObjectMapper`;
- when two modules need the same ten lines, extract the one class they both
  wanted; do not copy "so each module stays independent";
- a business rule lives once, in an application service, never in two
  controllers.

## Classes

- **One responsibility.** If you need "and" to say what a class does, it is two
  classes. Over ~300 lines or more than 7 constructor parameters is a reason
  to look. A record's fields are not counted: a value holds what it holds.
- **Named after its pattern, in the singular.** Registry, Catalog, Resolver,
  Policy, Strategy, Factory, Builder, Repository, Adapter, Gateway, Worker,
  Renderer, Reader, Writer, Converter, Mapper. `Service` only for an
  application service with one family of use cases.
- **Converter** is both directions in one class. One direction is a
  Serializer/Writer or a Parser/Reader; object to object is a Mapper; object
  to something a person looks at is a Renderer.
- **Definition : Instance** is the pair for "what is configured" and "what
  runs" (`AgentDefinition` is configured, a `WorkflowInstance` runs). Not `Data`, not `Info`.
- **One constructor.** A second one needs a real second caller; "for tests"
  and "backward compatibility" are not callers.
- **`@TestOnly`** (`ai.mindconnect.common.TestOnly`) marks a constructor or method in
  main code that only tests call; the build fails when main code calls one. The better
  fix is still to remove the seam and let the tests use the real constructor.
- **`@Facade`** (`ai.mindconnect.common.Facade`) marks an entry point an SDK user holds — the
  runtime port of a level (`AgentLoop`, `SessionRuntime`, `ManagementRuntime`) or its builder —
  and the method limit does not apply to it. Nothing else carries it. A runtime with sessions is a
  container: it hands out handles and services and closes them, and what a user does is a method of
  one handle or one service — a `SessionHandle` (a `ManagedSessionHandle` from the
  `ManagementRuntime`) for one session, a service for work by id.

| Good, from the code | Why it works |
| --- | --- |
| `ThreadBoundScopeSupplier` | says what it is: the port it implements, and where its answer lives — the thread |
| `TaskStore`, `JdbcTaskStore`, `InMemoryTaskStore` | the port and its adapters, one noun |
| `CronExpression`, `TaskSchedule` | the thing itself, not `ScheduleInfo` or `CronData` |
| `ToolCallWorker`, `PromptRenderer`, `LlmModelRequestMapper` | the pattern names the responsibility |

| Bad | What the name hides | Better |
| --- | --- | --- |
| `ResourceUtil` | a bag of functions that belong to the types they operate on | move each function to its type |
| `SessionTools`, `LlmPrices` | a plural says "several of something", not what the class is | `SessionToolList`, `LlmPriceList` |
| `*Helper`, `*Support`, `*Holder`, `*Manager` | that the author did not find the role | the pattern names above |
| `*Data`, `*Info` | whether it is configured or running, a value or a view | Definition, Instance, or the plain noun |

## Methods

A verb that says what, not how; a method does what its name says and nothing
else. A static bag of unrelated functions belongs to the types it operates on.
On a service, `get…` yields what it names — a list, or the thing itself, else an
exception — and `find…` answers an `Optional`, because what it looks for may be
absent. Of a call with a waiting and a non-waiting form, the one that returns at
once is `submit…`: `run` and `submit`, `resume` and `submitResume`.
A no-argument accessor that only hands out what is held, without I/O or fresh
computation, is named after the thing, record style (`sessionId()`, `scope()`,
`sessionService()`); `get…` and `find…` stay for real queries that load,
assemble or look up (`getSession()`, `getMessages()`, `findAgentById(id)`), and for
beans a framework binds by JavaBeans names.

| Good | Bad |
| --- | --- |
| `claimNext(types)`: the atomic claim is the point | `processItems`, `handleRequest`, `doWork`: a verb that says nothing |
| `insertIfAbsent(record)`: the condition is in the name | `result2`, `tmpList`: a digit or a type as a name |
| `requestCancel(id)`: request, because the task decides when | `checkExpired()` returning boolean: write `isExpired()` |
| `markShipped()` on the aggregate, where the state lives | `getAndUpdateAndNotify()`: three verbs, three methods |

## Variables

A variable for one thing is singular and, unless a role says more, named
after its type, decapitalized; a plural name is for a list, set, map, array or
stream, and a field, parameter or record component that holds a list, set,
queue or array has one (`List<LlmConfig> configs`, not `config`). A name that
says many without a plural ending is fine: a collective or mass noun
(`history`, `content`), a participle naming the role (`pending`, `excluded`),
a phrase with a preposition (`toClose`, `byModel`). A varargs parameter of a
builder names the part it adds, one or several at a time
(`tool(Tool... tool)`): all of them do, so varargs parameters are left alone.
Two of one type in one place take their roles (`entryTable`,
`chunkTable`). The build checks it (`PluralNameRule`, see the last section).

| Bad | Good |
| --- | --- |
| `SessionRuntimeBuilder sessions` | `SessionRuntimeBuilder sessionRuntimeBuilder` |
| `AgentManagement agents` | `AgentManagement agentManagement` |
| `List<ToolBinding> toolBinding` | `List<ToolBinding> tools`: many things, so the plural stays |

## Javadoc and comments

The code says what; a comment says **why**, states an invariant or a side
effect. One paragraph, present tense, no history, no concept or step
references, nothing that restates the signature.

```java
// Bad: history, a concept reference, and the body retold
/**
 * Introduced in concept 16, step 5; used to be synchronous.
 * Takes the record, checks whether it exists and saves it.
 */

// Good: the invariant and why the obvious alternative is wrong (TaskStore)
/**
 * Atomically inserts {@code record} unless a task with its id already exists.
 * A find-then-save pair cannot replace this: two concurrent submits of the
 * same id would both pass the find and the second save would overwrite a
 * possibly RUNNING record.
 */
Optional<TaskRecord> insertIfAbsent(TaskRecord record);
```

No Javadoc between `@Override` and its method. A class that needs a long
comment to be understood is a finding: split or rename it instead.

## No defensive redundancy

No null check, try/catch or fallback at a place that cannot fail; no error
handling for a case that cannot happen; no abstraction for one caller; no
configuration nobody asked for. `catch (Exception ignored)` only with a
comment that says what is ignored and why it cannot matter. An exception keeps
its cause.

## Architecture

- **Hexagonal, per area.** An `<area>-api` module holds the contracts — packages
  `domain`, `port.in` (what a caller uses) and `port.out` (what the implementation
  needs from outside) — and no foreign library. Beside it the base module `<area>`
  (no suffix) holds the Spring-free implementation and its plugin, and each foreign
  dependency or store gets an adapter module of its own; Postgres adapters (`mc-*-pg`)
  sit beside them in the same layer directory. Dependencies point downward. A service
  depends on ports, never on an adapter.
- **No framework in the contracts.** `-api` modules and the engines (`mc-workflow`,
  `mc-task-queue`) import neither Spring nor Jackson databind nor JDBC (rule D1 recognises
  them by the `-api` suffix and the two engine names). Spring
  wiring lives in a starter, an `-app`, `-rest` or `-ui` module; in `agents/`,
  Spring lives under `agents/platform/spring/` and nowhere else, Quarkus, Vert.x and CDI
  under `agents/platform/quarkus/`; what both need lies beside the two folders, without
  either (the known
  exceptions, each with its reason, are listed in `LevelDependencyTest`).
- **Controllers are thin**: routing, request mapping, rendering. A controller
  never injects another controller.
- **A file format never depends on a class name.** Persisted JSON carries a
  stable type id.

## Assembling a component

A user puts a component together with its builder; whoever does not want one wires the
parts by hand. The builders are `LlmGatewayBuilder` (`llm/mc-llm-builder`),
`AgentLoopBuilder` (`agents/loop/mc-agent-loop-builder`) and `SessionRuntimeBuilder`
(`agents/session/mc-agent-session-builder`), each in package `….builder`.

1. **One builder per level, a class of its own, named `<Result>Builder`**, made with `new`.
   No `X.builder()` on the result, no inner class.
2. **`build()` returns the port**, the interface of the API the user would hold without
   the builder (`AgentLoop`, `SessionRuntime`), not a facade.
3. **The same part has the same name in every builder:** `model`, `tool`,
   `toolResolver`, `skill`, `skillResolver`, `agentResolver`, `permissionRule`, `permissionMode`,
   `promptRenderer`, `mcpServer`. A part there is one of is set, one there are many of is added.
   A different part gets a different name: `turnAgent` is the agent a loop runs, `agent` an agent
   other agents find by name (a sub-agent, a reviewer), as `agentDirectory` gives them from files. The directory and the management builder offer the session
   builder's methods but the few each class comment leaves out, which `BuilderMethodTest` of
   `mc-agents-arch-tests` holds them to.
4. **Convenience lives in the builder, not in the ports:** `model(LlmConfig...)`,
   `skillDirectory(Path)`, `agentDirectory(Path)`, `builtInTools(BuiltInTools)`, `mcpServer(…)`. The
   ports stay narrow.
5. **Optional dependencies only for adapters with foreign jars, and only in a module whose
   artifact id ends in `-builder`** — or in a starter or an app, the end of the line
   (`OptionalDependencyTest` of each area). What brings no
   foreign jar is a fixed dependency. A builder method whose module is missing fails at
   once and names the artifact (`OptionalModule.require`), never with a
   `NoClassDefFoundError` later; the classes of an optional module are touched only in a
   class of their own, after the check.
6. **Cleaning up is in the result.** What `build()` returns is `AutoCloseable` once it
   holds something, and closes what the builder made for it (`CloseableGroup`).
7. **A builder module lies beside its level** and may know every module of it; the level
   rules hold: the loop builder knows nothing of `session` or `management`, the session
   builder nothing of `management`, the LLM builder nothing of `agents`.

## Logging, style, tests

- SLF4J everywhere, never `java.util.logging`. One injected `ObjectMapper` per
  runtime.
- Imports, never inline fully qualified names. No literal control characters
  in source.
- Test names are sentences in snake_case that state the behaviour
  (`a_due_task_does_not_overtake_an_undue_one_of_higher_priority`), not
  `testRefresh`. Test sources stay untouched by a rename, move or split.

## Working method

Think before coding and ask when two readings lead to different code. The
minimum code that solves the problem. Surgical changes: touch only what the
task needs, one topic per PR, no "improve while here"; a finding outside the
task goes to `doc/known-gaps.md` with `/gap`. Every step has a check: a failing
test before a fix, the module's tests green before and after a rename.

## What the build checks

ArchUnit rules in `common/mc-arch-rules`, run by each area's arch-tests module.
Today's violations are frozen in `<area>/*-arch-tests/archunit_store/`; a new
one fails the build, and the store only shrinks.

| Rule | Checks |
| --- | --- |
| D1 | no framework in an `-api` module or an engine; no `adapter` package in an `-api` module; Spring wiring only at the edge |
| D2 | `domain` ← `port` ← `service` ← `adapter`; an adapter does not import another module's adapter; no cycles between packages; only a `pg`, `jdbc` or `pgvector` package uses JDBC |
| D3 | a constructor takes at most 7 parameters, a record is exempt; a method takes at most 6 parameters, 5 or 6 is a warning, a demo is exempt; a class has at most 30 methods, a `@Facade` is exempt and only a public `port.in` interface of an `-api` module or a public `*Builder` of a builder module may be one; a class depends on at most 25 other classes of the project, a demo is exempt, a class of a builder module at most 40 |
| D4 | no class ending in Helper, Util(s), Support, Commons, Holder, Manager; no method starting with process, handle, do unless a supertype names it |
| Conventions | one constructor per class; SLF4J, never `java.util.logging`; main code calls no `@TestOnly` constructor or method (not frozen; a call from another area is not seen) |
| Dependencies | the loop knows no session or management, the session level no management; `llm/`, `conversation/`, `filestore/` and the vector store know nothing of `agents/`; `common/` knows no other area. Each is an ArchUnit rule and a POM check (`PomDependencyRule`, dependencies and parent), never frozen |
| Common packages | a common module's classes live under `ai.mindconnect.<module name without mc- and hyphens>`, a technology or plugin suffix as a subpackage (`mc-shared-lock-pg` in `ai.mindconnect.sharedlock.pg`); no two common modules share a package; a technology subpackage (`file`, `pg`, `memory`, …) does not depend on another's (`CommonPackageTest`, never frozen) |
| Optional dependencies | only a builder (artifact id ending in `-builder`), a starter (`-starter`) or an app (`-app`) declares `<optional>true</optional>`, besides the build tools lombok, spring-boot-devtools and spring-boot-configuration-processor (`OptionalDependencyRule`); the known exceptions are listed by module, each with why, in the area's `OptionalDependencyTest`, and the test fails when one no longer has an optional dependency, so the list only shrinks |
| Variable names | a field, parameter, local or record component of one thing has no plural name, and a field, parameter or record component of a list, set, queue or array (not a varargs parameter, not an array of bytes or chars) has no singular one, read from the main sources (`PluralNameRule`); a type whose own name is plural, a string, number or path, and an `Optional` or function are not judged; what cannot change without changing an API is listed in `archunit_store/plural-names.txt`, and the area's `PluralNameTest` fails when a listed one is gone, so the list only shrinks |

The size and coupling rules, and how they count:

- **At most 6 method parameters.** Every declared method, static or not,
  constructors and lambdas not (constructors have their own limit above). A
  method with 7 or more fails: the values belong in a parameter object, or in
  an object the caller already has. 5 or 6 are listed as a warning in the test
  output and never fail. A demo is exempt, and so is a Spring `@Bean` method,
  whose parameters Spring injects instead of a caller. The rule has no store: it is
  asserted by name (`McArchRules.narrowMethods`) in every area's arch-tests module.

- **At most 30 methods.** Declared methods of a class, interface or enum,
  private ones included, lambdas not. A record is exempt: its accessors come
  with its components; so is a `@Facade`, the runtime port of a level or its
  builder, and a class that implements one is held to the limit.
- **At most 25 other classes of the project (fan-out).** Every `ai.mindconnect`
  class a class mentions in a field, signature, call or annotation. Nested
  classes count as their top-level class, the class's own nested classes not
  at all; the JDK and libraries are not counted. A demo (a module whose
  artifact id contains `-demo`) is exempt: it is one class that wires many
  things on purpose. A class of a builder module (artifact id ending in
  `-builder`) may depend on up to 40: a builder is the one place that knows
  every part of the runtime it puts together.
- **No cycles between packages.** The store holds one line per package
  dependency that lies on a cycle (`package a depends on b, which leads back
  to it`), so cutting a cycle shrinks it edge by edge; a new package
  dependency inside a cycle, or one that closes a new cycle, fails.

The thresholds are set where the outliers start, measured on the code of
2026-11: half of all classes have at most 4 methods and depend on at most 2
project classes, 95 % stay under 20 methods and 15 classes. A frozen class is
not held to its count of today, only kept in the store until it is under the
threshold.

## What a review can ask for: PMD

What sits inside a method body ArchUnit cannot see. PMD and CPD run on demand,
never in the normal build, and report without failing:

```bash
mvn -Ppmd -f <area>/pom.xml verify -DskipTests    # or -f <module>/pom.xml
```

Findings are printed as warnings and written to each module's `target/pmd.xml`
and `target/cpd.xml`. The rule set is one file, `mc-java-parent/pmd-ruleset.xml`:
cognitive complexity of a method (from 15), method length in statements (from
60), and CPD for copied code (from 100 tokens, within one module). The profile
finds the rule set through the `.mvn` directory `after-branch-creation.sh`
creates.
