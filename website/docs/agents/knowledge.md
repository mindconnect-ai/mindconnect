---
title: Knowledge (vector stores)
description: Let an agent answer from documents — index text into a vector store, give the agent the knowledge tools, and how the embedding index, stores and templates fit together.
---

# Knowledge (vector stores)

Demo: `KnowledgeDemo` in `agents/demo/mc-agent-management-demo`.

Needs: [`mc-agent-management-bundle`](./dependencies.md#the-bundles) and [`mc-agent-tools-vector` with `mc-vector-store-file` or `mc-vector-store-pgvector`](./dependencies.md#add-ons-without-a-bundle).

The knowledge layer of the agents area lives in `agents/vectorstore/` — small
modules that give agents semantic search over everything with text and an
id-addressed file storage for uploads:

| Module | What it is |
|--------|------------|
| `mc-vector-store-api` | Domain and ports: `VectorStoreService`, the `VectorStore` handle, `EmbeddingIndex`, `EntityRef`, `EntityType`, `EmbeddingQuery`, `MetadataField`, `TextChunker`. |
| `mc-vector-store` | Named stores (templates, definitions, member lists), `DefaultChunker`, the heap index and in-memory records, and `VectorStorePlugin`, which provides the `VectorStoreService`. |
| `mc-vector-store-file` | The stores and the index on files under the data directory. |
| `mc-vector-store-pgvector` | All Postgres: `PgEmbeddingIndex` in one pgvector table and the stores' records in tables, on plain JDBC. |
| `mc-agent-tools-vector` | The `knowledge` tool group (`vector_upsert`, `vector_search`, `vector_delete_file`, `vector_ingest_file`). |
| `mc-file-store` | Id-addressed file storage (OpenAI-Files-API style): save bytes once, read by id — on files with `mc-file-store-file` (`file`), in Postgres with `mc-file-store-pg`. |

## An agent that answers from a document

The knowledge tools come with `mc-agent-tools-vector` on the class path of an installation
(`ManagementRuntimeBuilder`, the Spring starters, the Admin UI): the tool registry offers
`vector_search` and the others to an agent that names them. They embed through an LLM config of
type `EMBEDDING`, by default the one named `embeddings` ([Embeddings](#embeddings)). `KnowledgeDemo`
states both models in code:

```java
try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder()
        .model(LlmConfig.of("gpt-6-luna", StandardLlmModelProvider.OPENAI, "gpt-6-luna")
                        .withApiKey(System.getenv("OPENAI_API_KEY")),
                LlmConfig.of("embeddings", StandardLlmModelProvider.OPENAI, "text-embedding-3-small")
                        .withType(LlmConfigType.EMBEDDING)
                        .withApiKey(System.getenv("OPENAI_API_KEY")))
        .dataDirectory(Files.createTempDirectory("knowledge-demo"))
        .build()) {
```

The program writes the staff handbook into the store `handbook`, in chunks of up to 60 tokens
([Splitting text](#splitting-text)). The runtime's `VectorStoreService` opens the same stores the
tools use; `index` embeds the chunks and lists the document in the store:

```java
static long index(LocalManagementRuntime runtime) {
    VectorStore handbook = runtime.get(VectorStoreService.class).getOrCreate(STORE, VectorStoreSpec.of());
    // The runtime's counter: JTokkit's with mc-agent-plugin-jtokkit, else the estimate of four characters a token.
    TextChunker chunker = DefaultChunker.of(runtime.get(TokenCounter.class)).withMaxTokens(60).withOverlapTokens(0);
    List<TextChunk> chunks = chunker.chunk(resource("/handbook.md")).stream()
            .map(text -> TextChunk.of(text).withMetadata(Map.of("source", "handbook.md")))
            .toList();
    return handbook.index(handbook.documentRef("handbook.md"), "1", chunks);
}
```

The agent names `vector_search` and is told which store to search:

```java
static final AgentDefinition HELPDESK = AgentDefinition.of("helpdesk", "gpt-6-luna")
        .withDescription("Answers questions about the staff handbook.")
        .withInstructions("Answer from the staff handbook in one sentence: search the vector store 'handbook' "
                + "with vector_search first.")
        .withTools("vector_search");
```

Asked how long before a holiday it must be booked, the agent searches the store and answers from
the chunk it finds. On file persistence the index is kept under the data directory, so a new
runtime over it finds the handbook again. `KnowledgeDemoTest` runs the same with a scripted model and
an embedding model of its own, without a network. An agent can also index for itself with
`vector_upsert` or `vector_ingest_file` ([The knowledge tools](#the-knowledge-tools)); in the Admin UI
the **[Vector Stores](./admin-ui/vector-stores.md)** section uploads files and runs searches.

## Splitting text

A document is embedded in pieces: a search finds the piece that answers, not the whole document. A
`TextChunker` splits a text — one method, `List<String> chunk(String text)` — and a program that cuts
its own way, by headings or pages, implements it. The one that comes with `mc-vector-store` is
`DefaultChunker`: chunks of at most `maxTokens` tokens, each beginning with up to `overlapTokens`
tokens of the one before — by default 800 and 400, as OpenAI's vector stores have it; an overlap not
set is half the maximum, and the two may be set in either order: an overlap not less than the maximum
is refused when the chunker is used. A chunk ends where a paragraph, a sentence, a line or a word
ends: the text is cut into paragraphs, a paragraph too long for a chunk into sentences (`。！？` end
one too), a sentence too long into lines, a line too long into words, and only a word longer than a
chunk is cut inside, never inside a character; then the pieces are packed into chunks in order,
joined by a line break where one was between them, so lists and tables keep their lines. Where the
pieces' counts add up to more than the maximum, the joined text is counted, so that many short words
still fill a chunk. The maximum is approximate below that: a tokenizer may count the joined text a
few tokens higher than its pieces.

Tokens are counted by a `TokenCounter`. The runtime has one: four characters a token by estimate, or
real counts with `JtokkitTokenizerPlugin` from `mc-agent-plugin-jtokkit` (`.plugin(new
JtokkitTokenizerPlugin())`; the Spring starters add it). `TokenCounter.ESTIMATE` is the estimate
for a program without a runtime. `KnowledgeDemo` takes the runtime's and makes the chunks small, since
the handbook is short:

```java
// The runtime's counter: JTokkit's with mc-agent-plugin-jtokkit, else the estimate of four characters a token.
TextChunker chunker = DefaultChunker.of(runtime.get(TokenCounter.class)).withMaxTokens(60).withOverlapTokens(0);
```

`vector_ingest_file`, and the Admin UI where a store names no ingestion workflow, chunk with
`DefaultChunker`'s defaults, counted by the runtime's `TokenCounter`. A file is embedded again when
its text changes or the chunker does — another tokenizer, another chunk size; a stored file, whose
text never changes, when the chunker does. A counter of its own names itself in `TokenCounter.name()`,
which the chunker's version carries; one that can count in more than one way names the way it counts.

## The embedding index

There is one **`EmbeddingIndex`** per namespace for everything with text —
stored files, mail, calendar events, todos, drive items, and documents written
straight into a store. Entries are keyed by an
`EntityRef(type, source, container, id)` and the embedding model, with the
owner and a version beside them, so an entity is embedded once per model and
only again when its version changes:

```java
EntityRef mail = EntityRef.of(EntityType.MAIL, "email.freemail", "1712345678-42").withContainer("INBOX");
index.replace(mail, Optional.of(alice), etag, model, chunks); // atomic, serialised per entity
index.relocate(mail, mail.movedTo("Archive", "1712345699-7")); // moved, not re-embedded
EntityRef file = EntityRef.file(storedFile.id().value());    // the same ref in every store that lists it
```

`EntityType` is the enum of the kinds this repository indexes (`file`, `document`,
`mail`, `calendar-event`, `todo`, `drive-item`); `EntityType.fromWire("…")` reads one
from that name. `source` is the account or store an
entity comes from, `container` where it lies in it — a mail folder, a calendar,
a todo list — so a search can take "Alice's mail in `INBOX`" without listing
ids.

The index knows no data pools, sessions or permissions. A search either names
its entities — a pool's or a chat session's files, as a list the caller has
already authorised — or narrows down by type, owner, source and container, and
must then say whose entries it means (`owner`, `ownerOrShared`, `sharedOnly`,
or deliberately `anyOwner`):

```java
index.search(EmbeddingQuery.of(model, sessionFiles), vector, 10);
index.search(EmbeddingQuery.ofTypes(model, EntityType.MAIL).owner(alice).in("email.freemail", "INBOX"), vector, 10);
index.search(EmbeddingQuery.ofTypes(model, EntityType.MAIL, EntityType.CALENDAR_EVENT, EntityType.FILE)
        .ownerOrShared(alice), vector, 10);
```

`index.list(query)` returns the same selection without ranking — what an admin
screen shows, with owner, version and chunk count per entity.

### Metadata filters and declared fields

Every chunk carries a small string map of metadata. `where(key, value)` filters
on equality, on any key. Ranges and lists need the key declared for its entity
type, once, at startup:

```java
index.declareField(MetadataField.of(EntityType.MAIL, "received_at", MetadataField.Kind.TIMESTAMP));
index.declareField(MetadataField.of(EntityType.TODO, "priority", MetadataField.Kind.NUMBER));

index.search(EmbeddingQuery.ofTypes(model, EntityType.MAIL).owner(alice)
        .atLeast("received_at", "2026-09-01T00:00:00Z")
        .whereIn("folder_kind", "inbox", "archive"), vector, 10);
```

A declared field's values are checked on the way in — a `NUMBER` must be a
number, a `TIMESTAMP` an ISO-8601 instant, stored in one fixed UTC form so that
its text sorts like time. `whereIn`, `atLeast`, `atMost` and `between` on a key
that is not declared for every type the search can reach are refused, so a
missing database index shows up as an error rather than a slow scan.

### Filter first, rank second

Every search compares only the selected entries with the query vector,
exactly. Filtering after a global nearest-neighbour search — what an HNSW index
invites — returns too few hits, or none, when the selection is a small part of
the table.

`PgEmbeddingIndex` keeps every namespace's entries in the one table
`mc_embedding` (created on first use; needs PostgreSQL 12+ with `vector`). The
selection runs in a `MATERIALIZED` CTE over the primary key (by ref), the owner
index (by attributes), the GIN index on the metadata (equality) or a declared
field's own partial index; there is deliberately no HNSW index. That is cheap
up to some tens of thousands of chunks per search. The `embedding` column has
no fixed dimension, so models of different sizes share the table. Declared
fields are kept in `mc_embedding_field`, for the whole table.

On file persistence the index is a `MemoryEmbeddingIndex` over a
`FileEntryStore`: one JSON file per entity and model under
`<data dir>/<namespace>/embeddings`, loaded onto the heap on first use — one
copy per directory and JVM.

## Vector stores

A **vector store** is a named list of entities — files, documents, mail — plus
its settings: the embedding model, an optional ingestion workflow, a scope and
an owner. The chunks are not the store's: they live once per entity in the
index, and a file listed by three stores, or attached to three chats, is
embedded once. `VectorStoreService.getOrCreate(…)` returns a `VectorStore` handle:

```java
VectorStore store = vectorStores.getOrCreate("handbook", VectorStoreSpec.of()
        .withTemplate("default").withScope(StoreScope.GLOBAL));   // or StoreScope.agent(…), StoreScope.session(…)
store.index(EntityRef.file(fileId), "1", chunks);   // embeds unless indexed already, then lists it
store.addMember(EntityRef.file(otherFileId));       // lists an entity that is indexed
store.search("cancellation period", 5, Optional.of(onlyTheseFiles), List.of(filter));
store.removeMember(ref);   // a document of the store leaves the index; a stored file stays for the others
```

A search only ever sees the store's members, and may narrow down further — to
some of them, by metadata.

The handle also chunks for itself and shows what it holds:

```java
EntityRef file = EntityRef.file(fileId);
if (!store.isIngested(file)) {
    String summary = store.ingest(file, "handbook.md", text);   // chunks, embeds and lists it
}
Set<EntityRef> picked = store.select(List.of(EntitySelector.of(fileId).withType(EntityType.FILE)));
ChunkPage page = store.findChunks(Optional.of(picked), Optional.of("holiday"), 0, 20);
List<IndexedEntity> members = store.findIndexedMembers();   // owner, version and chunk count of each
VectorStore uploads = vectorStores.getOrCreateChatStore(sessionId, Optional.of(userId));
```

- `ingest(ref, name, text)` chunks the text with `DefaultChunker`'s defaults
  ([Splitting text](#splitting-text)) and indexes it; each chunk carries `name` as its `file` metadata.
  It returns a sentence for people. A stored file indexed already is only listed.
- `isIngested(ref)` says whether `ingest` would embed nothing. Only a stored file can be told without
  its text: for a document it is always `false`. `isIndexed(ref)` asks at any version.
- `select(selectors)` returns the members an `EntitySelector` picks: by id, and by type, source or
  container where the id alone is ambiguous.
- `findChunks(within, text, offset, limit)` is one page of the members' chunks, among `within` only and
  containing `text`, both optional; `ChunkPage.total()` counts them all.
- `findIndexedMembers()` lists the members as the index knows them.
- `VectorStoreService.get(name)` reads a store and registers nothing: a name nobody registered answers an
  empty store of the default template, since a chat's store is searched before its first upload.
  `findDefinition(name)` tells a typo from an empty store.
- `VectorStoreService.getOrCreateChatStore(chat, user)` returns a chat's upload store, made from the
  `chat-uploads` template and owned by `user`
  ([A chat's upload store belongs to its user](#a-chats-upload-store-belongs-to-its-user)).

### Indexes

A store says what belongs together; an **index** says where its chunks are
kept. Each template names one (`index`), and its stores use it:

| Index | Where |
|-------|-------|
| `default` (built in) | `mc_embedding` — in the application's database when it has pgvector, in a database of its own with `mindconnect.vector-store.url`, else files under `<data dir>/<namespace>/embeddings` |
| `chat-uploads` (built in) | the same place, table `mc_embedding_chat` (files: `embeddings-chat-uploads`) — the files attached to chats, apart from the rest |
| your own | a pgvector table in the application's database — on file persistence the one `mindconnect.vector-store.url` names — or in another one (JDBC URL, user, password), or a directory of files |

A namespace defines its own indexes in the admin UI's **Indexes** tab or
through `PUT /api/vector-stores/indexes/{name}`; saving one under a built-in name
moves that index for the namespace — a tenant's `default` into a database of
its own, say. Passwords are stored encrypted like an LLM config's key; a
`${VAR}` placeholder is read from the environment. A pgvector index whose
database has no pgvector falls back to files, and says so where it is shown.

Indexes do not share their entries: a file in a chat and in a knowledge base on
another index is embedded in each. Within one index it is embedded once.

### Templates & instances

A **`VectorStoreTemplate`** is the policy for a family of stores: which
embedding model fills them and optionally which workflow ingests documents. A
concrete store is template + name and can be created on the fly. The host's
`mindconnect.vector-store.*` properties form the built-in `default` template,
so everything works before anyone defines templates — manage them in the Admin
UI's **Vector Stores** section (templates, stores, file upload, semantic
search). Where the vectors live is the template's index.

### Stores from before @mc.version@

Before @mc.version@ every store had storage of its own: a `<store>.jsonl` file on the
`memory` backend, a `vs_<namespace>__<store>` table on pgvector. When a
namespace is first opened, their chunks are read into the index once — as
documents of their store, the old per-store file id as the document's id — and
the store lists them. A store that lists something already is not imported
again; the old files and tables are left in place. The store lists its
documents only once all of them are in the index, so an import that breaks off
is repeated whole on the next start; a document the index refuses (an all-zero
vector, say) is skipped with a warning.

## Embeddings

Embedding happens **inside the tools** through the LLM gateway (`LlmEmbeddingGateway`). It needs an [LLM config](./llm-config-json.md) of `type: EMBEDDING` —
by default one named **`embeddings`** (`mindconnect.vector-store.embedding-config`).

:::info Two embedding configs are bundled
`embeddings` points at a local LM Studio server (`text-embedding-nomic-embed-text-v1.5`
at `http://localhost:1234`), `openai-embeddings` at OpenAI's
`text-embedding-3-small` with `OPENAI_API_KEY`. Stores are created with the
`embeddings` config; to use OpenAI instead, pick `openai-embeddings` in the
store template (Admin UI → Vector Stores → the `chat-uploads` template) or set
`mindconnect.vector-store.embedding-config`.

There is no dimension to configure: the index keeps each model's vectors
apart — by provider and model of the config, followed through aliases — so
switching a template's embedding config simply means the store's entities are
embedded again under the new model when they are next ingested.
:::

## The knowledge tools

All four tools take a `store` name and speak **text only**:

| Tool | Description |
|------|-------------|
| `vector_upsert` | Embeds one file's or document's chunks and lists it in the store, replacing what it had — unless the text is the same, which is not embedded again. `type: file` names a stored file by its id (shared with every store that lists it — once indexed, it is only listed and its text is never replaced), `document` (default) text of this store alone. |
| `vector_search` | Embeds the query, returns the top chunks of the store's entries with score and provenance — optionally among some `entities` only — by id, plus type, source or container where the id alone is ambiguous, as each hit names its entry — and `where` metadata has given values. |
| `vector_delete_file` | Takes one file or document off the store. A stored file stays searchable in the other stores and chats that list it. |
| `vector_ingest_file` | Path in, searchable content out: reads the file (docx/PDF/markdown via the document reader when `mc-agent-tools-document` is present, else plain text), chunks with `DefaultChunker` (800/400, [Splitting text](#splitting-text)) and embeds — the one-call ingestion for workflows (`glob → ForEach → vector_ingest_file`). |

The seeded `file-ingestion` workflow takes an optional `file_id`: the upload
paths pass the stored file's id, so an attached file is indexed once under it.

### A chat's upload store belongs to its user

Files attached to a chat are listed in that chat's store, `session-<sessionId>`,
registered with the `SESSION` scope and the chat's user as its **owner** — as
stored files, so a file attached to a second chat is not embedded again.
The tools reach such a store only when they run for that user: in the chat
itself, in another chat of the same user, in a sub-agent the chat started
(whose `vector_search` without a `store` searches the chat's uploads), or in a
workflow run on the user's behalf — the upload pipeline runs its ingestion
workflow that way, and a workflow used as an agent tool runs its tool steps for
the calling user and session. Everything else is refused, including a workflow
started from the workflow admin or `/api/workflows/{id}/run`: a run outside any
chat reaches no chat's store, whatever user it runs as. Knowledge bases
(`GLOBAL` and `AGENT` stores) stay open.

A `session-…` name nobody registered yet, and an upload store from before
owners were recorded, is reachable from its own chat only (through the API and
the Admin UI: by the user its chat belongs to); the latter records its owner the
next time its chat writes to it, by an upload or a tool call. A tool writing into
its own chat's store before any upload registers it as that chat's, owned by its
user. The owner keeps the store after the chat is deleted. A name counts as a
chat store's with leading blanks and in any case (` session-…`, `SESSION-…`).
The tools and the API apply one rule for all this, `ChatStorePolicy`.

## Configuration

| Property | Default | Notes |
|----------|---------|-------|
| `mindconnect.persistence.vector-store.kind` | `mindconnect.persistence.kind` | Where the stores' records and the embedding index live: `postgres`, `file` or `memory`, picked once at start. The index is in the database `vector-store.url` names when that is set, else in the application's database under `postgres` (pgvector), else in files, or on the heap under `memory`. Replaces `mindconnect.vector-store.backend`, which is no longer read. |
| `mindconnect.vector-store.url` / `.user` / `.password` | — | A pgvector database of the index's own; unset under Postgres persistence: the application's database. |
| `mindconnect.vector-store.embedding-config` | `embeddings` | Name of the `EMBEDDING` LLM config of the built-in template. |
| `mindconnect.file-store.persistence` | follows the persistence | Where the uploads go: `file`, `postgres` or a backend registered for the SPI. |

On file persistence everything lives next to the rest of the namespace under
`<mindconnect.data.base-dir>/<mindconnect.namespace>/`: the index in
`embeddings/`, the registry in `vector-stores/templates`, `vector-stores/instances`
and `vector-stores/members`, the files in `files/`. Under Postgres persistence
the registry is kept in `mc_vector_store_template`, `mc_vector_store_instance`
and `mc_vector_store_member` (filled once per namespace from those directories),
the index in `mc_embedding` and `mc_embedding_field`.

Files and images sent with a message, and how the model is told about an attachment:
[Images and documents](./images-and-documents.md).
