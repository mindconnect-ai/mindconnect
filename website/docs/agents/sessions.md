---
title: "Sessions: fork, restart, edit"
description: List and fork sessions, keep them and a waiting turn across a restart, rename, edit and delete them, see what each waits for, and what a session cost.
---

# Sessions: fork, restart, edit

Demos: `ForkDemo` and `RestartDemo` in `agents/demo/mc-agent-session-demo`; `SessionEditingDemo` and
`SessionStatusDemo` in `agents/demo/mc-agent-management-demo`.

Needs: [`mc-agent-bundle`](./dependencies.md#the-bundles); for `SessionEditingDemo` and `SessionStatusDemo` [`mc-agent-management-bundle`](./dependencies.md#the-bundles).

## Listing and forking sessions

`ForkDemo` forks a session after the first exchange; from then on each goes its own way, and the
user's sessions are listed newest first:

```java
System.out.println("[original] " + original.ask("Remember the code word: falcon."));

try (SessionHandle fork = original.fork()) {
    System.out.println("[original] " + original.ask("Also remember the number 7."));
    System.out.println("[fork]     " + fork.ask("Also remember the colour blue."));

    String question = "List everything I asked you to remember.";
    System.out.println("[original] " + original.ask(question));
    System.out.println("[fork]     " + fork.ask(question));

    System.out.println("Sessions, newest first:");
    for (Session session : runtime.sessionService().getSessions(SessionSpec.LOCAL_USER)) {
        SessionHandle handle = session.id().equals(fork.sessionId()) ? fork : original;
        String name = handle == fork ? "fork" : "original";
        System.out.println("  " + session.id().value() + " (" + name + ", "
            + handle.getMessages().size() + " messages)");
    }
}
```

A harness that shows its user's earlier sessions, or tries a second approach
from where a session stands, needs no management:

```java
List<Session> mine = sessionService.getSessions(user);                // newest first
SessionHandle fork = session.fork();                                  // a copy that goes its own way
Session child = sessionService.createSession(SessionSpec.forkOf(session.getSession())
        .childOf(session.sessionId()));                            // the same, under the session
```

- `getSessions(user)` returns the user's sessions that stand under no other, newest
  first: those opened and their forks, not the sessions of sub-agents nor forks
  taken as children. `SessionSpec.of(agent)` is a session of
  `SessionSpec.LOCAL_USER`, so a program without users lists with that.
- `session.fork()` opens `SessionSpec.forkOf(session.getSession())` and hands out a handle on it,
  held by the runtime like any other: a new session with everything said so far; from then on what is said
  in either is not seen in the other. It has the same user, agent and metadata
  (the working directory, say) and the same parent; the names of the source's
  sub-agent sessions stay behind. A turn of the source that has not ended —
  running, or waiting for an approval or an answer — goes along as far as it got:
  its user's message and the steps it has finished, up to its first tool call
  without a result. It is a closed turn in the fork; it runs on, and asks what
  it asks, only in the source. Steering messages and follow-ups waiting for the
  source stay with it (`ForkDemo`).
- `childOf(session.sessionId())` makes the same copy with the source as its parent: it is not in
  `getSessions`, and a listener of the source hears it.

With management installed, `SessionManagement.fork` and `forkAsChild` make the
same copy and add what management keeps about a session: the title marked as a
fork, no status taken over from the source, a summary only where the fork has
the messages it sums up, and the user told that a session was opened.

## Across a restart

A session outlives the process in a durable store: `dataDirectory(path)` keeps sessions and their
messages on files. A turn that waits for an approval outlives it only on a durable queue as well —
`FileTaskQueuePlugin` together with the setting `task-queue.persistence=file`; the plugin alone leaves the
queue in memory. `RestartDemo` builds its runtime that way:

```java
private static SessionRuntime runtimeOver(Path dataDirectory) {
    return new SessionRuntimeBuilder()
        .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
            .withApiKey(System.getenv("OPENAI_API_KEY")))
        .tool(Tool.of("deploy", "Deploys a version of the application to an environment.", Schema.object()
                .prop("version", Schema.string().description("The version, such as 1.2"))
                .prop("environment", Schema.string().description("staging or production"))
                .require("version", "environment"),
            arguments -> "Deployed " + arguments.get("version") + " to " + arguments.get("environment") + "."))
        // Every deploy waits for a person's approval: the turn stops and asks.
        .permissionRule(PermissionRule.ask("deploy"))
        // Sessions and their messages on files under the directory: they survive a restart.
        .dataDirectory(dataDirectory)
        // The turns' tasks on files too (by default in memory), so a waiting turn survives a restart.
        .plugin(new FileTaskQueuePlugin())
        .setting(InstallationSetting.TASK_QUEUE_PERSISTENCE, InstallationSetting.FILE)
        .build();
}
```

A new runtime over the same directory finds the session, and the turn that waited when the last one
was closed, and answers it:

```java
try (SessionRuntime runtime = runtimeOver(dataDirectory);
     SessionHandle session = runtime.openExistingSession(sessionId).orElseThrow()) {
    Turn open = session.findTurn(waitingTurn).orElseThrow().getTurn();
    System.out.println("[found turn " + open.id().value() + ", " + open.status() + "; approving]");
    Turn ended = session.resume(List.of(InterruptionAnswer.approve(open.interruptions().getFirst().id())));
    System.out.println(ended.text() + "\n[" + ended.status() + "]");
}
```

On its own files the installation goes on in the next runtime over the same data directory — the
next process of a command-line tool that runs one command per process: the sessions and their
messages are there, and — with `task-queue.persistence=file` — so is a turn waiting for an approval or an answer, which
`TurnService.getOpenInterruptions(sessionId)` lists and `TurnService.submitResume(sessionId, answers)` answers; the turns of a
session keep their order. A turn that was running when the process died is not: the next runtime
fails it when its queue starts, and the session goes on with the next turn. One that was running
when the runtime was closed is handed back and runs again from its start in the next runtime. A
finished turn stays in the queue for an hour, so that whoever started it can read how it ended
(`TurnService.findTurn`), and is removed after that — `findTurn` then returns nothing; its messages stay
with the session (`task-queue.retention`, an hour unless set; see
[What is kept and what is cleaned up](./persistence/retention.md)). An approval's time limit
(`agent.approval.time-limit`, 10 minutes) is a task in the queue as well and holds across processes;
a long one keeps that task on disk until it is due.
The data directory is one process's at a time: the task queue's `task-queue/*/.lock` is released
by `close()`, the namespace folders' `.mc-partition.lock` only when the process ends.

A process that only reads — a command that lists sessions, shows a turn or the questions that
wait — says `setting(TaskQueuePlugin.RUN_WORKERS, false)` (`task-queue.run-workers`, on by
default) on the session or management builder. Its queue then has no workers: it takes up no turn
that waits in the queue or was handed back, so nothing runs and nothing is cut off again at
`close()`. Reading sessions, turns, messages and open interruptions works as always. What would
run does not: a turn submitted, an answer to an interruption, background work and the time limit
of an approval are only queued, and run in the next runtime with workers over the same data
directory. A turn that crashed while running is still failed when such a queue starts.

More on the stores: [On files](./persistence/files.md#turns-on-files) and
[What is kept and what is cleaned up](./persistence/retention.md).

## Renaming, editing and deleting

The management runtime ([Many users and namespaces](./many-users.md)) keeps a title and a status with
each session and can change a session's history. `SessionEditingDemo` renames a session, changes its
agent between two questions, deletes from the second question on and asks it again:

```java
sessionManagement.rename(kitchen, "Household questions");
print(sessionManagement);

ask(ada, kitchen, FIRST_QUESTION);
sessionManagement.changeAgent(kitchen, GERMAN);
ask(ada, kitchen, SECOND_QUESTION);
printMessages(sessionManagement, kitchen);

// The API deletes by sequence; which sequence the second question has is looked up in the messages.
long secondQuestion = sessionManagement.getMessages(kitchen).stream()
        .filter(message -> message.message().type() == TurnMessage.Type.USER
                && SECOND_QUESTION.equals(message.message().text()))
        .mapToLong(ManagedMessage::sequence)
        .findFirst().orElseThrow();
sessionManagement.deleteMessagesFrom(kitchen, secondQuestion);
System.out.println("deleted from sequence " + secondQuestion + ", asked again:");
ask(ada, kitchen, SECOND_QUESTION);
```

`SessionManagement` deletes with `deleteMessagesFrom(id, sequence)`, `deleteMessagesFrom(id, messageId)` and
`deleteMessagesInRange(id, from, to)` — refused for what a turn that has not ended wrote — and `delete(id)`,
which cancels the session's unfinished turns; `changeAgent(id, agent)` changes the session's copy of
its agent, never the stored agent. A `ManagedSessionHandle` does the same for its session:
`rename(title)`, `useAgent(agentId)` (an `AgentId`; find an agent by its name with
`AgentManagement.findAgentByName`), `delete()`.

## What each session waits for

`SessionStatusDemo` opens three sessions for ada — one that finishes, one whose tool call waits for an
approval, one whose agent asks a question — lists them with their status, and answers by session:

```java
for (ManagedSession managedSession : ada.sessionManagement().getSessions()) {
    for (Interruption open : turnService.getOpenInterruptions(managedSession.id())) {
        Optional<ToolCall> approval = open.toolApproval();
        if (approval.isPresent()) {
            System.out.println(managedSession.title().orElse("") + ": allow " + approval.get().toolName() + "? yes");
            turnService.submitResume(managedSession.id(), List.of(InterruptionAnswer.approve(open.id())));
        } else {
            System.out.println(managedSession.title().orElse("") + ": " + open.question().orElseThrow() + " Grace");
            turnService.submitResume(managedSession.id(), List.of(InterruptionAnswer.text(open.id(), "Grace")));
        }
    }
    turnService.awaitIdle(managedSession.id(), Duration.ofMinutes(1));
}
```

The status — `IDLE`, `BUSY`, `NEEDS_APPROVAL`, `NEEDS_INPUT` — is one for a session and every session
beneath it; its rule, and how a list follows it, is on
[Streaming and listening](./streaming.md#what-changes-about-a-session).

## What a session used, and what it cost

Every message a model call produced carries that call's usage, and the model
that answered: the config the call was routed by and the model the provider was
asked for (`TurnMessage.usage()`, `llmConfigName()`, `modelName()`). A session's
usage is counted from them:

```java
SessionUsage own = sessionService.getUsage(session.sessionId());  // the model calls of its own turns
SessionUsage all = sessionService.getUsageWithChildSessions(session.sessionId());  // and those of its sub-agents' sessions
own.total();      // Usage(inputTokens, outputTokens, cachedInputTokens, reasoningTokens)
own.byModel();    // per config, model and UTC day
```

The input and output totals are what the provider bills as input and output:
Anthropic's cache reads and cache writes count as input, Gemini's thinking counts
as output. Inside the totals two shares are kept where the provider reports
them, and are zero otherwise: `cachedInputTokens`, the input read from the
provider's prompt cache (OpenAI's `cached_tokens`, Anthropic's
`cache_read_input_tokens`, Gemini's `cachedContentTokenCount`), and
`reasoningTokens`, the output the model spent thinking (OpenAI's
`reasoning_tokens`, Gemini's `thoughtsTokenCount`; Anthropic counts thinking in
its output without a share of its own). A message stored before the shares were
kept reads them as zero.

`getUsage(id)` counts each round of each turn of the session. A sub-agent runs in a
session of its own, so its calls are in `getUsageWithChildSessions(id)`; the
history a fork started with is its source's and is not counted again; what the
runtime asks on its own, such as a session's title, writes no message and is not
counted. A message stored before messages named their model counts with the
model unknown.

The money is not the session's business: prices live with the LLM configs
(`LlmPrice`, per config, model and period). `LlmCostService` (`mc-llm-management-api`,
provided by the `llm-configs` plugin) prices a list of `LlmUsage` over the prices and configs; for a
session, `SessionUsageMapper.llmUsages(usage)` (`mc-agent-plugin-llm`) makes that
list from `byModel()`:

```java
LlmCostService costs = registry.get(LlmCostService.class);
LlmCost cost = costs.getCost(SessionUsageMapper.llmUsages(all));
cost.amountByCurrency();   // {USD=0.0123}, unrounded
cost.unpriced();           // the usages no price covers
```

A usage routed through an alias is priced by the config the alias points at
today. Each usage is priced by the period of its config and model that covers
its UTC day, its cached input at the price's cached-input rate where the price
has one and at the input rate otherwise; the sums are per currency. What no
price covers is listed as unpriced: a model without a price on that day, a
usage that does not say its model, an alias whose target is gone.
`getCosts(usages)` prices each usage on its own, for a table with a row per
model or call. The admin UI shows a session's usage and cost this way, and `mc
session show` prints it at the prices in the home's `llm-prices/`.

