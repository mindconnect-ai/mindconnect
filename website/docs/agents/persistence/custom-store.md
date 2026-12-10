---
title: A store of your own
description: Keep sessions in a database of your own behind the session ports, check it with the store contract, and other databases behind the remaining ports.
---

# A store of your own

Demo: `OwnStorageDemo` in `agents/demo/mc-agent-session-demo`.

Every store is a port — a plain interface ([How persistence works](./how-it-works.md#ports-and-adapters)) —
so a program can keep its data where it already keeps everything else.

## Sessions in your own database

A program that keeps sessions in a database of its own implements the two session ports — often in
one object — and hands them to `SessionRuntimeBuilder` in a plugin without a class of its own.
`OwnStorageDemo` keeps them in a few maps, its `UserStore`, which implements `SessionRepository` and
`SessionMessageRepository`:

```java
try (SessionRuntime runtime = new SessionRuntimeBuilder()
    .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
        .withApiKey(System.getenv("OPENAI_API_KEY")))
    // In place of the sessions in memory: the program's own store, for both ports.
    .plugin(Plugin.of("user-store", registry -> {
        registry.provide(SessionRepository.class, () -> store);
        registry.provide(SessionMessageRepository.class, () -> store);
    }))
    .build();
     SessionHandle session = runtime.openSession(SessionSpec.of(assistant))) {
```

That is thirteen methods: seven of `SessionRepository` (`insert`, `findById`, `update`, `findAll`,
`deleteById`, `getSteering`, `updateSteering`) and six of `SessionMessageRepository`
(`findBySession`, `findByTurn`, `append`, `restore`, `update`, `deleteRange`). `findByTurn` is read
at every step of a turn, so it answers without reading the rest of the session. `findByUser` and
`findByParent` are read from `findAll`, and `deleteBySession` is `deleteRange` over every place; a
store that can ask its database for them overrides them, as the Postgres adapters do. The runtime
gives each message its id before it is appended and puts what it reads in the order of the places,
so a store neither makes ids nor sorts.

## What remains the store's

- `insert` fails with an `IllegalStateException` for an id that exists already;
- `update`, `updateSteering` and the message `update` read, change and write as **one step**, so
  two callers take turns instead of overwriting each other — one transaction, or a lock. The change
  is handed what is stored at that moment, has no effect beyond what it returns, and may be run again
  by a store that retries. The answer to what a tool call asks relies on the message `update`: it is
  written onto the question only where the stored question has none, so of two answers given at once
  the first counts — with a store that reads and writes in two steps both would be delivered. A bare
  loop's `TurnJournal` promises the same of its `updateMessageMetadata`, for the same reason;
- `deleteById` removes the session's waiting steering messages too; `getSteering` answers
  `SessionSteering.none(id)` for a session that has none;
- a waiting steering message keeps its content parts — an image, a document — as they were said;
  a store that writes JSON writes `StoredSteering`, whose parts name their kind;
- `append` gives each message the session's **next place**, as one step per session, and a place
  once given — appended, restored, then removed — is **never given again**; `restore` keeps the
  places it is given and raises the last one;
- `deleteRange` removes the places between both, included, and says how many.

## Checking it

`SessionStoreContract`, published in the test-jar of `mc-agent-session`, checks all of this: a test
of the program extends it and returns `new DefaultSessionStore(store, store)`, as the test of
`OwnStorageDemo` does. A store that serves several namespaces asks the `ScopeSupplier` on every
call, as the shipped adapters do.

## Other databases

Every storage concept is a port, so a third backend means implementing those interfaces — the
Postgres adapters are the template: a few dozen lines each on top of `mc-jdbc`, provided by a plugin
that reads its `PersistenceSetting` and provides its store only for its own kind
([how a store is chosen](./how-it-works.md#how-a-store-is-chosen)). Because each port is independent
you can also move incrementally, one store at a time.

## Next

- [How persistence works](./how-it-works.md) — the ports and the plugins that provide them.
- [Sessions](../sessions.md).
