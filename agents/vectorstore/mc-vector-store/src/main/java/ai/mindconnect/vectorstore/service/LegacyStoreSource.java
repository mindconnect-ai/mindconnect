package ai.mindconnect.vectorstore.service;

import ai.mindconnect.agent.scope.Namespace;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Where a namespace kept its stores before 0.9, one chunk list per store: a {@code <store>.jsonl} file on
 * files, a {@code vs_<namespace>__<store>} table in Postgres. {@link LegacyImport} reads them once.
 */
@FunctionalInterface
public interface LegacyStoreSource {

    /** The old stores of {@code namespace} by the stem of their file or table name, each read only when imported. */
    Map<String, Supplier<List<LegacyChunk>>> stores(Namespace namespace);

    /** A chunk as the old stores wrote it. */
    record LegacyChunk(String id, String fileId, int ordinal, String text, Map<String, String> metadata,
                       float[] embedding) {}
}
