# filestore

Uploaded files addressed by id: upload once, then reference the `FileId` from
chats, sessions and vector stores instead of passing the bytes along. Each file
records who stored it, so a host can let only that user read it by its id
(`StoredFile.readableBy`).

## Modules

| Module | What |
|---|---|
| `mc-file-store-api` | `FileStore`, `StoredFile`, `FileId`, `FileStoreFactory` and the `FileStoreBackend` SPI; no implementation |
| `mc-file-store` | `SpiFileStoreFactory`: finds the backend that a further module registers through the `ServiceLoader` by its type name, and opens it |
| `mc-file-store-file` | the store on the filesystem (`<namespace>/files/`), files written whole or not at all |
| `mc-file-store-pg` | the store in Postgres (`mc_file`, content as `bytea`), registered as the `postgres` backend |

Consumers depend on `mc-file-store-api` alone. A backend of your own
implements `FileStoreBackend` and registers it in
`META-INF/services/ai.mindconnect.filestore.port.out.FileStoreBackend`.

The area knows no agents and builds on its own with the few `common` modules
it needs:

    mvn -f filestore/pom.xml install

The stores ask `TenantScope` from `common/mc-scope` which namespace a call works
in. The agents' `ScopeSupplier` is a `TenantScope`, so a host passes its own in
directly, and an embedding with one namespace uses `TenantScope.fixed("local")`.
A file's creator is the plain user id; the store compares it and nothing else.

`agents` depends on `filestore`, never the other way round.
