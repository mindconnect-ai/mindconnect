- **agents:** **a document attached to a chat is no longer indexed unless
  asked.** It is copied for the document tools only — no vector store, no
  embedding call; `SessionAttachmentService.upload`/`attach` take an
  `Indexing`, the REST endpoint an optional `indexing=SEARCH_INDEX`. A failed
  ingestion leaves the file attached and says why.
