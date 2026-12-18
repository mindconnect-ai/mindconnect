package ai.mindconnect.vectorstore.port.out;

import java.util.List;

/**
 * Splits a text into the pieces that are embedded one by one. An interface so that a program can cut
 * its own way — by headings, by pages — where {@link DefaultChunker} does not fit.
 */
public interface TextChunker {

    /** The pieces of {@code text}, in order; none for a blank text. */
    List<String> chunk(String text);

    /**
     * What decides how a text is cut: part of the version a text is stored at, so that a text is chunked
     * and embedded again when the chunker changes, not only when the text does. By default the class:
     * a chunker with settings that change its chunks — a size, a rule where to cut — names them here too,
     * else a changed setting leaves texts cut the old way.
     */
    default String version() {
        return getClass().getName();
    }
}
