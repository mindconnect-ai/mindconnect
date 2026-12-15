- **agents:** **a document attached to a chat is indexed only where its agent
  says so.** Otherwise it is copied for the document tools only — no vector
  store, no embedding call. The agent form's "Add uploaded files to the search
  index" sets it; `SessionAttachmentService.upload`/`attach` take an
  `Indexing` (`AS_AGENT`, `NONE`, `SEARCH_INDEX`), the REST endpoint an
  optional `indexing`. A failed ingestion leaves the file attached and says why.
