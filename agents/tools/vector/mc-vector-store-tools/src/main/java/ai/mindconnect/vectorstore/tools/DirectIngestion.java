package ai.mindconnect.vectorstore.tools;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.port.out.TokenCounter;
import ai.mindconnect.vectorstore.embedding.EntityRef;

import java.util.List;
import java.util.Map;

/**
 * Workflow-free ingestion: plain text in, embedded chunks in the index out —
 * a {@link TextChunker} instead of a pipeline. The default whenever a store's
 * template names no ingestion workflow; templates that do name one keep the
 * fully customisable workflow path.
 */
public final class DirectIngestion {

    private final TextChunker chunker;

    private DirectIngestion(TextChunker chunker) {
        this.chunker = chunker;
    }

    /**
     * Ingestion that cuts with {@code chunker}; {@link #countingWith} for the default chunker.
     */
    public static DirectIngestion of(TextChunker chunker) {
        return new DirectIngestion(java.util.Objects.requireNonNull(chunker, "chunker"));
    }

    /**
     * Ingestion with {@link DefaultChunker}'s defaults, counted by {@code counter} — the runtime's
     * tokenizer where it provides one, as {@code registry.find(TokenCounter.class)} answers — else by
     * {@link TokenCounter#ESTIMATE}.
     */
    public static DirectIngestion countingWith(java.util.Optional<TokenCounter> counter) {
        return of(DefaultChunker.of(counter.orElse(TokenCounter.ESTIMATE)));
    }

    /**
     * The version to {@link #ingest} {@code text} at: changes with the text and with the chunker
     * ({@link TextChunker#version()}), so that a new tokenizer or chunk size cuts and embeds it again.
     */
    public String version(String text) {
        return VectorTools.version(List.of(VectorStore.TextChunk.of(text)
                .withMetadata(Map.of("chunker", chunker.version()))));
    }

    /**
     * The version to {@link #ingest} a text at that never changes — a stored file, known by its id:
     * changes with the chunker alone, so that the file is embedded once, and again when the chunker changes.
     */
    public String version() {
        return "1:" + chunker.version();
    }

    /**
     * Chunks {@code text} as {@code ref}'s content, embeds it unless the index
     * already has {@code ref} at {@code version} — see {@link #version(String)}, and lists {@code ref} in the
     * store. Returns a human-readable summary.
     *
     * @param name what the chunks name as their file — shown with every search hit
     */
    public String ingest(VectorStore store, EntityRef ref, UserId owner, String version, String name, String text) {
        List<String> pieces = chunker.chunk(text);
        if (pieces.isEmpty()) {
            return name + ": no text content to ingest.";
        }
        long chunks = store.put(ref, owner, version, pieces.stream()
                .map(piece -> VectorStore.TextChunk.of(piece).withMetadata(Map.of("file", name)))
                .toList());
        return "Stored " + chunks + " chunk(s) for file '" + name + "' in store '" + store.name() + "'.";
    }
}
