package ai.mindconnect.vectorstore.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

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

    /** What changes when the text does — the same chunks indexed again are not embedded again. */
    public static String versionOf(List<TextChunk> chunks) {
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
}
