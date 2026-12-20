---
title: Approvals and questions
description: Which tool calls ask a person first, how a turn waits for an approval or an answer, and how a program answers — on the spot, later, by session, or after a restart.
---

# Approvals and questions

Demos: `ApprovalDemo` and `BackgroundApprovalDemo` in `agents/demo/mc-agent-session-demo`,
`AskUserAgentLoopDemo` in `agents/demo/mc-agent-loop-demo`.

Needs: [`mc-agent-bundle`](./dependencies.md#the-bundles).

## A person approves a call

`ApprovalDemo` gives the agent `file_write`, which changes things and so asks, and `bash`, which a
rule makes ask at every call:

```java
try (SessionRuntime runtime = new SessionRuntimeBuilder()
    .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
        .withApiKey(System.getenv("OPENAI_API_KEY")))
    .builtInTools(BuiltInTools.in(workspace))
    .permissionRule(PermissionRule.ask("bash"))
    .build();
```

The turn stands still while it waits, holding no thread. The listener of `submit` is told
`onWaiting(turn)` with everything the turn asks; the program reads `y` or `n` per call and sets the turn
going again:

```java
@Override
public void onWaiting(Turn turn) {
    List<InterruptionAnswer> answers = new ArrayList<>();
    for (Interruption waiting : turn.interruptions()) {
        System.out.println("Allow " + waiting.call().toolName() + " " + waiting.runsWith() + "? [y/n]");
        answers.add("y".equals(console.nextLine())
            ? InterruptionAnswer.approve(waiting.id())
            : InterruptionAnswer.reject(waiting.id(), "the user said no"));
    }
    session.submitResume(answers);
}
```

A program that answers what a turn asks on the spot — a tool that may not run unasked, or a
question to the user — gives `ask` an answerer. Each time the turn stops to ask, it answers every
interruption, and the turn goes on until it has an answer:

```java
String answer = session.ask("Delete the tmp files", interruption ->
        interruption.toolApproval().isPresent()
                ? InterruptionAnswer.approve(interruption.id())      // or reject(id, "Not now")
                : InterruptionAnswer.text(interruption.id(), "Yes")); // what the agent asked
```

The answerer runs in the calling thread, which waits for it. An answer the turn does not take, so
that it still asks the same, is thrown as a `TurnNotCompletedException`.

## A question to the user

An agent asks the user with the `ask_user` tool; the question waits like an approval and is answered
with `InterruptionAnswer.text(id, answer)`. On the bare loop the program keeps the conversation and
resumes the turn with it (`AskUserAgentLoopDemo`):

```java
TurnOutcome outcome = loop.run(turn, TurnMessage.user(task));
while (outcome.waitsForAnswer()) {
    List<InterruptionAnswer> answers = new ArrayList<>();
    for (Interruption question : outcome.interruptions()) {
        System.out.println("? " + question.question().orElseThrow());
        answers.add(InterruptionAnswer.text(question.id(), console.readLine()));
    }
    outcome = loop.resume(turn, answers);
}
```

## Who may call a tool {#which-calls-ask}

In short: a tool that changes something — `bash`, `file_write`, `file_edit`, `mail_send` — and
every MCP tool ask before they run; reading tools run. The same decision holds for a bare loop, a
session, an installation and the Spring starter.

**The words.** A *tool* has one name, its tool name (`bash`). A *binding* offers it to an agent,
under that name or under a name of its own (`ToolBinding.of("my_shell").forTool("bash")`); the
model calls the *offered name*, and every call carries the tool it stands for (`ToolCall.tool()`).
A *rule* (`PermissionRule`) names a tool, never an offered name: `deny("bash")` covers `my_shell`
too, and a rule naming an alias covers nothing. A `*` in a rule's name stands for any run of
characters: `*` alone covers every tool, `fs_*` every tool of the MCP server whose prefix is `fs`.
A rule has one of three effects, `allow`, `ask` or
`deny`. The *permission mode* says what holds where no rule decides: `DEFAULT`, `ALLOW`, `ASK` or
`DENY` (`permissionMode(…)` on every builder, the setting `agent.tools.permission-mode`, in the
Spring starter `mindconnect.agent.tools.permission-mode`; `agent.tools.unruled` is still read).
An *approval* is a person's answer to one call: `approve`, `approveForSession` or `reject(note)`.
Given in a session (`resume`, `submitResume`), `approveForSession` also approves the other calls of
the same tool that wait in the same turn, where an approval for the session counts.

**The decision**, from the strongest down — the first line that applies holds:

| | When | The call |
| --- | --- | --- |
| 1 | a `deny` rule covers the tool | is not offered; a call of it is refused |
| 2 | an `ask` rule covers the tool | asks at every call; no remembered approval counts |
| 3 | the mode is `DENY` and no `allow` rule covers the tool | is not offered |
| 4 | the binding says `needsApproval` (the agent's, or the user's own tool) | asks, unless the tool was approved for the session |
| 5 | an `allow` rule covers the tool | runs |
| 6 | the mode is `ALLOW` / `ASK` / `DEFAULT` | runs / asks as in 4 / asks as in 4 if the tool says it changes things (`Tool.needsApproval()`), else runs |

Rules come from every source at once — `permissionRule(…)`, the settings files, a plugin's
`PermissionRuleSource` — and their order does not matter: `permissionRule(allow("*"), deny("bash"))`
denies `bash`. A binding raises approval but never lowers it and never lets a denied tool through.
The narrowest way to let a changing tool run is a rule for it, `permissionRule(PermissionRule.allow("bash"))`;
`permissionMode(PermissionMode.ALLOW)` lets every tool no rule covers run unasked. Which built-in
tools say they change things is listed on [built-in tools](./built-in-tools.md).

**When it is decided.** Once when the tools are offered — the runtime takes that step itself after
every plugin's offer hook, so no plugin can bring a denied tool back — and again when a tool is
called, which is where a rule about arguments will apply.

**What is remembered.** "Allow for this session" (`approveForSession`) remembers the tool, not the
name it was called by, for the rest of the session; it is offered only where a remembered approval
counts (lines 4 and 6). A `reject` answers this one call: the same call — the same tool with the
same arguments — is refused again in the same turn without a new question. Who wants a tool allowed
for good writes an `allow` rule. The chat's card says the same: *Reject*, *Allow once*, and *Allow for
this session* only where it counts; it shows the arguments the tool runs with, the binding's fixed
parameters in (`Interruption.runsWith()`, `approvableForSession()`).

Where nobody can answer, an ask does not hang: a bare loop's turn comes back `INTERRUPTED` and the
caller answers with `resume`; a session's approval is rejected after `agent.approval.time-limit`
(10 minutes; `0s` rejects at once — how a program without a user says that nobody will answer).

## Tools that need an approval

A tool call that has to ask first — a tool that changes things and no rule allows, a binding
marked `needsApproval`, an `ASK` rule — does not end the turn. The turn waits, nothing holds a thread, and
`run` returns it with what it asks:

```java
Turn turn = session.run(SessionTurnRequest.text("Restart billing."));
while (turn.waitsForAnswer()) {
    List<InterruptionAnswer> answers = new ArrayList<>();
    for (Interruption open : turn.interruptions()) {
        String tool = open.toolApproval().orElseThrow().toolName();   // open.question() for what an agent asks the user
        answers.add(askUser(tool, open.runsWith())               // the arguments with the binding's fixed ones in
                ? InterruptionAnswer.approve(open.id())          // approveForSession: for the rest of the session
                : InterruptionAnswer.reject(open.id(), "not now"));
    }
    turn = session.resume(answers);
}
```

`session.resume(answers)` (by id `turnService.resume(turnId, answers)`) answers the turn's own questions and those of a sub-agent it waits
for; interruptions left unanswered stay open, and the turn comes back with them. An answer is made
with `approve`, `approveForSession`, `reject` and `text` and read with `approved()`, `remember()` (an `Optional<Remember>`, `Remember.SESSION` after `approveForSession`) and
`text()`. It names its call and answers what that call asked last — a call that asks for approval and
then asks the user is answered twice under the same id — and it has the kind of its question:
`approve`, `approveForSession` and `reject` answer an approval, `text` every other question. An
interruption reads with `toolApproval()` (the call) and `question()` (what the agent asks the user).

The first answer to a question counts, whoever gives it. An answer that comes later — after somebody
else's or the time limit's — is not delivered, and neither is one of the wrong kind; the question of
a wrong answer stays open. `resume` passes over such an answer; `submitResume(turnId, answers)`, the
same without waiting, says what arrived in an `AnswerDelivery`: `turns()`, the turns that took an
answer and go on, and `notDelivered()`, those of your answers that were not delivered, each with its
reason: `NOT_WAITING` when nothing open asks under its id any more, `WRONG_KIND` when the question is
open but of the other kind. An answer to a
call the turn never had is an `IllegalArgumentException`, and nothing is delivered.

Whoever holds the session rather than the turn — a controller, a later process — answers by session:
`getOpenInterruptions(sessionId)` lists what waits in the whole session tree, each once, and
`submitResume(sessionId, answers)` finds the call each answer is for anywhere in it — in the session's
own turn, in a sub-agent's it waits for, or in a sub-agent's in the background. Here an answer to a
call nothing waits for is not delivered, and no exception.

An answer takes no listener: the turn exists, so whoever wants to hear how it goes on listens
first — `turnService.listen(turnId, listener)`, or to the session — and answers then; the listener
given with `submit` is still in place.

What a call asks is a message of the session that asked — type `INTERRUPTION`, with the call, the kind
and the details in its metadata (`TurnMessage.interruption(call, kind, details)`; `interruptionCall()` reads
the call with its arguments, `interruptionKind()`, `interruptionDetails()` and `interruptionAnswer()` the rest) —
and the answer is written onto that message. A question is open
while it has no answer and its call still waits, so a restart finds it where it was. The call that
asks waits by itself: the calls beside it run on, and each writes its result into the session the
moment it ends. `getMessages` holds the questions; no model is sent one, nor the dispatch markers
(`TurnHistory.asModelReadsIt`). The answered question is told again as a `message` event under the same
id: a message told again replaces the one told before. A bare loop keeps the same message in its
`TurnJournal`: `loop.resume(turn, answers)` writes the answer onto it — and refuses, with an
`IllegalArgumentException`, one that comes late or is of the wrong kind —, and any loop over that
journal, one made anew after a restart too, goes on from there.

Who runs the calls of a turn is an `AgentRoundToolExecutor`. It keeps nothing of a call: it is handed
the call with its state (`ToolCallState`, read from the messages by `TurnHistory.stateOf`) and tells a
`ToolCallListener` what the call asks or ends with, which writes the question or the result into the
journal. That the first answer counts rests on changing a stored message in one step: a `TurnJournal` of
your own does it in `updateMessageMetadata`, a session store in the message repository's `update`
([a store of your own](./persistence/custom-store.md)).

An answered turn goes on where it stood — until it completes or asks again — so the
question may be answered from anywhere, much later. A question a sub-agent
raises reaches the turn you ran. A listener is told the moment a call asks: an
`approval_requested` event for that call, once, then `onWaiting(turn)` once the turn stands still —
nothing of it works any more, so a turn two calls of which ask side by side tells it once, with
both — and `onWaiting(turn)` again when it stands still anew after an answer let it work on.

A session's listener is told `onWaiting(turn)` for every turn of its tree — a
sub-agent's too, also one that runs in the background and belongs to no turn you
ran. The turn carries what the answer needs, so a program answers without
searching: `turnService.submitResume(turn.id(), …)` for a turn without a parent
(`turn.parentId()`); a sub-agent's turn under another is answered through that
one, which is told to wait as well. `BackgroundApprovalDemo` shows it, and
[Listening](./streaming.md#listening) says who is told what.

An interruption has one id, `Interruption.id()` — the id of the call that waits — which an answer
names (`InterruptionAnswer.interruptionId()`) and the events carry as `interruptionId()`. A stored
event keeps it in its details as `callId`; an event an older version stored under
`requestId` reads back as well. Over REST an interruption carries it as `id` (and its call as
`call.callId`), an answer names it as `interruptionId`, and so does the `interruption_resolved` frame.

When the answer reaches the turn, `approval_resolved` says how: `APPROVED`,
`REJECTED` or `TIMED_OUT`. An approval nobody answers is rejected after
`PermissionPlugin.APPROVAL_TIME_LIMIT` (`agent.approval.time-limit`, 10
minutes by default; `0s` rejects at once, for a program without a user) —
the model reads that nobody answered within the limit. The time limit's answer is no
refusal by a person: the same call, made again in the turn, asks again.

A question that is no approval has no event of its own for its answer: the question told again
as a `message` with its answer says it, for every kind. A client that draws questions reads them
there: `TurnEventViewMapper` (`mc-agent-session-view`) makes `InterruptionRequested` of a question
told as it is asked and `InterruptionResolved` — `APPROVED`, `REJECTED`, `TIMED_OUT`, or `ANSWERED`
for a reply in words — of one told with its answer, which the REST API sends as
`interruption_requested` and `interruption_resolved` (its `status` in lower case there: `approved`,
`rejected`, `timed_out`, `answered`) and answers under
[`…/interruptions`](./rest-api.md#interruptions). A listener that wants these views of a turn extends
`TurnViewListener` from the same module and is handed each of them.

## A sub-agent's approval in the background

`BackgroundApprovalDemo`'s lead hands a restart to an operator in the background, and its own turn
ends. The operator's call asks; the lead's session listener hears the operator's turn wait and
answers it on the lead's session, which finds the turn in the tree:

```java
@Override
public void onWaiting(Turn turn) {
    if (turn.parentId().isPresent()) {
        return;
    }
    for (Interruption asked : turn.interruptions()) {
        System.out.printf("%n[approval asked in session %s] %s %s%n", asked.sessionId(),
            asked.call().toolName(), asked.runsWith());
    }
    session.submitResume(turn.interruptions().stream()
        .map(asked -> InterruptionAnswer.approve(asked.id())).toList());
    System.out.println("[approved]");
}
```

Waiting for a whole session tree, and the status it has meanwhile:
[Streaming and listening](./streaming.md#waiting-until-the-work-is-done).
