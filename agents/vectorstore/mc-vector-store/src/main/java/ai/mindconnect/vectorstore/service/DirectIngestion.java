package ai.mindconnect.vectorstore.service;

import ai.mindconnect.agent.session.port.out.TokenCounter;
import ai.mindconnect.vectorstore.domain.EntityRef;
import ai.mindconnect.vectorstore.domain.EntityType;
import ai.mindconnect.vectorstore.domain.TextChunk;
import ai.mindconnect.vectorstore.port.in.VectorStore;
import ai.mindconnect.vectorstore.port.out.TextChunker;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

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
        return new DirectIngestion(Objects.requireNonNull(chunker, "chunker"));
    }

    /**
     * Ingestion with {@link DefaultChunker}'s defaults, counted by {@code counter} — the runtime's
     * tokenizer where it provides one, as {@code registry.find(TokenCounter.class)} answers — else by
     * {@link TokenCounter#ESTIMATE}.
     */
    public static DirectIngestion countingWith(Optional<TokenCounter> counter) {
        return of(DefaultChunker.of(counter.orElse(TokenCounter.ESTIMATE)));
    }

    /**
     * The version to ingest {@code text} as {@code ref} at. A stored file never changes under its id:
     * its version changes with the chunker alone, so that it is embedded once, and again when the
     * chunker changes. Anything else changes with the text too ({@link TextChunker#version()}), so that
     * a new text, tokenizer or chunk size cuts and embeds it again.
     */
    public String versionFor(EntityRef ref, String text) {
        if (ref.type() == EntityType.FILE) {
            return "1:" + chunker.version();
        }
        return version(List.of(TextChunk.of(text).withMetadata(Map.of("chunker", chunker.version()))));
    }

    /** What changes when the text does — the same chunks indexed again are not embedded again. */
    public static String version(List<TextChunk> chunks) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (TextChunk chunk : chunks) {
                digest.update(chunk.text().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                digest.update(new TreeMap<>(chunk.metadata()).toString().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
            }
            return HexFormat.of().formatHex(digest.digest()).substring(0, 32);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Chunks {@code text} as {@code ref}'s content, embeds it unless the index already has {@code ref}
     * at {@code version}, and lists {@code ref} in the store.
     *
     * @param name what the chunks name as their file — shown with every search hit
     * @return a summary for people
     */
    public String ingest(VectorStore store, EntityRef ref, String version, String name, String text) {
        List<String> pieces = chunker.chunk(text);
        if (pieces.isEmpty()) {
            return name + ": no text content to ingest.";
        }
        long chunks = store.index(ref, version, pieces.stream()
                .map(piece -> TextChunk.of(piece).withMetadata(Map.of("file", name)))
                .toList());
        return "Stored " + chunks + " chunk(s) for file '" + name + "' in store '" + store.name() + "'.";
    }
}
