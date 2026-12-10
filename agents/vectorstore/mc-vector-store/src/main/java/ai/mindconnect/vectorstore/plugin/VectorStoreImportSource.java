package ai.mindconnect.vectorstore.plugin;

import java.util.function.Supplier;

/**
 * A place a namespace kept its vector stores before the persistence in use — the registry files, before
 * the stores moved into Postgres. A store plugin contributes it; the namespace's records are copied from
 * it once, while the persistence has none of that namespace. Opened when the vector stores are first used.
 */
public record VectorStoreImportSource(Supplier<VectorStorePersistence> persistence) {}
