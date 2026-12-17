# mc-agent-management-demo

**Platform user:** A Java developer who runs one installation for many users — namespaces, stored
agents, per-user tools, access rules — without a server.

`ManagementRuntimeBuilder` (`mc-agent-management-bundle`) puts the installation together on files; the
program stores agents through the management API and opens sessions on them in the scope of a namespace
and a user. Every demo is one class with a `main`.

| Class | What it shows |
|-------|---------------|
| [`NamespaceDemo`](src/main/java/ai/mindconnect/demo/management/NamespaceDemo.java) | two namespaces, each with an agent named `assistant` and instructions of its own; anna asks both the same question and gets two answers. The namespace is the scope the call runs in, not a field of the session or the agent |
| [`StoredAgentDemo`](src/main/java/ai/mindconnect/demo/management/StoredAgentDemo.java) | a session opened on a stored agent (`openSession(agent.id())`) keeps the agent as it began: after the instructions change, the session still answers in English and says its agent is `outdated()`; a fork with `useAgent` answers in German with the history |
| [`ManagedSubAgentDemo`](src/main/java/ai/mindconnect/demo/management/ManagedSubAgentDemo.java) | two stored agents, one the other's sub-agent via `withSubAgents` and `run_agent`; a question on its own is waited for, one among others goes to the researcher in the background, and the program waits with `ManagedSessionHandle.awaitIdle` |
| [`SessionStatusDemo`](src/main/java/ai/mindconnect/demo/management/SessionStatusDemo.java) | a user's sessions with what each waits for — idle, `NEEDS_APPROVAL`, `NEEDS_INPUT` — answered by session through `TurnService.submitResume` |
| [`SessionEditingDemo`](src/main/java/ai/mindconnect/demo/management/SessionEditingDemo.java) | `SessionManagement`: sessions listed and one renamed, the agent changed mid-conversation (`changeAgent`), messages deleted from the second question on (`deleteMessagesFrom`) and the question asked again |
| [`UserToolDemo`](src/main/java/ai/mindconnect/demo/management/UserToolDemo.java) | `order_status` from the tool registry switched on for anna alone by a row in her tool account; bob has no tool. The row is kept on files and survives a new runtime |
| [`ToolBindingDemo`](src/main/java/ai/mindconnect/demo/management/ToolBindingDemo.java) | one tool, `search_archive`, under two names with `collection` fixed in advance: `search_contracts` with a description of its own, `search_invoices` with `year` made required. The model never sees `collection` |
| [`KnowledgeDemo`](src/main/java/ai/mindconnect/demo/management/KnowledgeDemo.java) | the staff handbook written into the vector store `handbook` in chunks, and an agent that answers with `vector_search` |
| [`AccessDemo`](src/main/java/ai/mindconnect/demo/management/AccessDemo.java) | who may do what with a session: ben neither finds nor lists anna's session, carol the admin reads and deletes it but may not ask in it, sam of the group `support` (a group provider and a rule of the program's plugin) reads it and changes nothing |
| [`GrantsDemo`](src/main/java/ai/mindconnect/demo/management/GrantsDemo.java) | stored groups and grants, no code of the admin's own: the agent `helpdesk` for the group `support` alone; sam lists and asks it, ben neither lists nor runs it; `writer`, without grants, is open to both |
| [`ToolAccessDemo`](src/main/java/ai/mindconnect/demo/management/ToolAccessDemo.java) | a rule of the program's plugin gives the `bank_*` tools to the group `trading` alone: ada is offered all three tools, bob only `weather`, and bob's call of `bank_transfer` is answered in the tool's place before the tool runs |

How the levels compare and which demo answers which question: [the demo index](../README.md).

## Run

Each demo makes paid calls to OpenAI; `KnowledgeDemo` to a chat and an embedding model. From the
repository root:

```bash
export OPENAI_API_KEY=...
mvn -q -f agents/demo/mc-agent-management-demo/pom.xml compile exec:java -Dexec.mainClass=ai.mindconnect.demo.management.NamespaceDemo
```

## Tests

`NamespaceDemoTest`, `SessionEditingDemoTest`, `ToolBindingDemoTest`, `KnowledgeDemoTest`,
`AccessDemoTest`, `GrantsDemoTest` and `ToolAccessDemoTest` run their demo with a scripted model (and,
for `KnowledgeDemoTest`, an embedder without network) and check what the demo claims; no model call, no
key. `ManagementBundleTest` checks that `mc-agent-management-bundle` alone builds an installation on
files.

```bash
mvn -q -f agents/demo/mc-agent-management-demo/pom.xml test
```
