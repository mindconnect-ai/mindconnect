package ai.mindconnect.vectorstore.domain;

import java.util.List;

/** One page of chunks, and how many chunks match in all. */
public record ChunkPage(List<IndexedChunk> chunks, long total) {

    public ChunkPage {
        chunks = List.copyOf(chunks);
    }

    public static ChunkPage empty() {
        return new ChunkPage(List.of(), 0);
    }
}
