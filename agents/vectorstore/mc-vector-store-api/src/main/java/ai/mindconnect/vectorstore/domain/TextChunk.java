package ai.mindconnect.vectorstore.domain;

import java.util.Map;

/** One piece of text to embed, with the metadata a search can filter on. */
public record TextChunk(String text, Map<String, String> metadata) {

    public TextChunk {
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    /** {@code text} without metadata. */
    public static TextChunk of(String text) {
        return new TextChunk(text, Map.of());
    }

    public TextChunk withMetadata(Map<String, String> metadata) {
        return new TextChunk(text, metadata);
    }
}
