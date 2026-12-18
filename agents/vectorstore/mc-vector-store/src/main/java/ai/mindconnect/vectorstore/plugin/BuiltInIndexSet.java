package ai.mindconnect.vectorstore.plugin;

import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.vectorstore.domain.IndexDefinition;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The host's two indexes, {@value IndexDefinition#DEFAULT} and {@value IndexDefinition#CHAT_UPLOADS} (in a
 * table of its own), from the settings: pgvector in the database {@code vector-store.url} names, else in
 * the application's database under Postgres persistence, else files.
 *
 * @param definitions the two definitions, the default first
 * @param fileReason  why they are files, when they are
 */
public record BuiltInIndexSet(List<IndexDefinition> definitions, Optional<String> fileReason) {

    /** The built-in chat-uploads index's table, apart from everything else. */
    public static final String CHAT_TABLE = "mc_embedding_chat";

    /**
     * @param persistence where the vector stores keep their records
     * @param url         {@code vector-store.url}; blank for none
     */
    public static BuiltInIndexSet of(Persistence persistence, String url, String user, String password) {
        if (!url.isBlank()) {
            return new BuiltInIndexSet(List.of(
                    IndexDefinition.pgvector(IndexDefinition.DEFAULT).withDatabase(url, user, password)
                            .withDescription(DEFAULT_TEXT),
                    IndexDefinition.pgvector(IndexDefinition.CHAT_UPLOADS).withDatabase(url, user, password)
                            .withTable(CHAT_TABLE).withDescription(CHAT_TEXT)), Optional.empty());
        }
        if (persistence == Persistence.POSTGRES) {
            return new BuiltInIndexSet(List.of(
                    IndexDefinition.pgvector(IndexDefinition.DEFAULT).withDescription(DEFAULT_TEXT),
                    IndexDefinition.pgvector(IndexDefinition.CHAT_UPLOADS).withTable(CHAT_TABLE)
                            .withDescription(CHAT_TEXT)), Optional.empty());
        }
        return new BuiltInIndexSet(List.of(
                IndexDefinition.file(IndexDefinition.DEFAULT).withDescription(DEFAULT_TEXT),
                IndexDefinition.file(IndexDefinition.CHAT_UPLOADS).withDescription(CHAT_TEXT)),
                Optional.of(persistence.name().toLowerCase(Locale.ROOT) + " persistence"));
    }

    private static final String DEFAULT_TEXT = "Built-in: everything that names no index of its own";
    private static final String CHAT_TEXT = "Built-in: the files attached to chats, apart from the rest";
}
