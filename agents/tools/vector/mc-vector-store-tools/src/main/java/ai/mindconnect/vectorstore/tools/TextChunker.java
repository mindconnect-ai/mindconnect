package ai.mindconnect.vectorstore.tools;

import java.util.List;

/**
 * Splits a text into the pieces that are embedded one by one. An interface so that a program can cut
 * its own way — by headings, by pages — where {@link DefaultChunker} does not fit.
 */
public interface TextChunker {

    /** The pieces of {@code text}, in order; none for a blank text. */
    List<String> chunk(String text);
}
