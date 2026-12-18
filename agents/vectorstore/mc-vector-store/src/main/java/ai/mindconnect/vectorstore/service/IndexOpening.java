package ai.mindconnect.vectorstore.service;

import ai.mindconnect.vectorstore.port.out.EmbeddingIndex;

import java.util.Optional;

/**
 * An index opened for a definition and where it lives, for people ("Postgres (pgvector) …", "Files in …"),
 * or why it could not be opened.
 *
 * @param index the index; empty when it could not be opened
 * @param text  the location of an opened index, else the reason
 */
public record IndexOpening(Optional<EmbeddingIndex> index, String text) {

    public static IndexOpening opened(EmbeddingIndex index, String location) {
        return new IndexOpening(Optional.of(index), location);
    }

    public static IndexOpening refused(String reason) {
        return new IndexOpening(Optional.empty(), reason);
    }

    public boolean isOpen() {
        return index.isPresent();
    }

    /** The same opening with {@code reason} — why it lives where it does — added to its location. */
    public IndexOpening because(Optional<String> reason) {
        return reason.map(r -> new IndexOpening(index, text + " — " + r)).orElse(this);
    }
}
