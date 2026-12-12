- **agents, workflow:** **four gaps beside the access checks are closed.** The
  Admin UI showed, continued and deleted a run under any workflow's address;
  a run now exists only under its own workflow. A deleted workflow takes its
  runs along, so a later one of the same id no longer inherits them.
  `VectorStoreService.purge` asks `MANAGE` on the namespace. An upload's
  ingestion workflow is the store template's choice and needs no right on the
  workflow: a grant on it no longer breaks uploads.
