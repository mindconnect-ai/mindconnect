package ai.mindconnect.vectorstore.tools;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.port.out.TokenCounter;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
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

    public static DirectIngestion of(TextChunker chunker) {
        return new DirectIngestion(chunker);
    }

    /**
     * {@link DefaultChunker}'s 800/400 chunks, counted by the environment's {@link TokenCounter} — the
     * runtime's tokenizer where it has one — else by {@link TokenCounter#ESTIMATE}.
     */
    public static DirectIngestion fromEnvironment(ToolEnvironment env) {
        return of(DefaultChunker.of(env.get(TokenCounter.class).orElse(TokenCounter.ESTIMATE)));
    }

    /**
     * Chunks {@code text} as {@code ref}'s content, embeds it unless the index
     * already has {@code ref} at {@code version}, and lists {@code ref} in the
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
