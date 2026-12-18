- **agents:** **one vector-store API: stores list entities, indexes hold their chunks — breaking.**
  `VectorStore`, `VectorChunk` and `VectorStoreBackend` (with the `memory` and
  `pgvector` backends) are gone. A vector store is now a named list of
  `EntityRef`s — stored files, documents of the store, mail, … — whose chunks
  live once per entity in an `EmbeddingIndex`: a file attached to three chats
  or listed by three stores on one index is embedded once. `EntityType` is a
  type of its own; `EmbeddingQuery` narrows a search by refs or by type, owner,
  source and container, and by metadata — `where` on any key, `whereIn`,
  `atLeast`, `atMost`, `between` on keys declared with
  `EmbeddingIndex.declareField` (Postgres keeps a partial index per field).
  Where chunks are kept is the index a template names: the built-in `default`
  (`mc_embedding`) and `chat-uploads` (`mc_embedding_chat` — chat uploads apart
  from the rest), and indexes a namespace defines itself — another table in the
  application's database (on file persistence: the one
  `mindconnect.vector-store.url` names), a database of its own (JDBC URL, user,
  encrypted password), or files — in the admin UI's new Indexes tab, where
  *Database* picks the application's or asks for the URL, or
  `…/api/vector-stores/indexes`. A database of its own that cannot be reached
  or has no pgvector makes its index unavailable, with the reason, instead of
  quietly falling back to files. Indexes do not
  share entries.
  `vector_search` takes `entities` (id, plus type, source, container where
  needed) and `where`; `vector_upsert` a `type` (`file` for a stored file's id)
  and a `name` — a stored file that is indexed already is only listed, its
  text is never replaced by the chunks a call brings; the seeded
  `file-ingestion` workflow a `file_id`. REST:
  `…/chunks` is replaced by `PUT …/documents/{id}`, new `GET`/`DELETE
  …/entries`, search takes `entities` and `filters`, hits name their entity.
  Templates and instances lose `backend` and `backendConfig` and gain `index`;
  `mindconnect.persistence.vector-store.kind` (was `mindconnect.vector-store.backend`, no longer read) picks `postgres`, `file` or `memory`; unset, `mindconnect.persistence.kind`. A store's
  page has Entries and Chunks tabs with search and paging; the Files tab says
  where each file is used. On first use of a namespace the stores kept before
  — JSONL files and `vs_*` tables — are imported into their indexes once and
  left in place; a store lists its documents only when all of them are in, so
  an import that breaks off is repeated whole on the next start.
