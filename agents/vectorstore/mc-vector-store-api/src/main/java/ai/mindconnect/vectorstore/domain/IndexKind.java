package ai.mindconnect.vectorstore.domain;

import java.util.Arrays;

/** Where an index keeps its chunks; in JSON its wire name. */
public enum IndexKind {
    /** A pgvector table. */
    PGVECTOR("pgvector"),
    /** A directory of files, held in memory while the runtime runs. */
    FILE("file");

    private final String wireName;

    IndexKind(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }

    public static IndexKind fromWire(String wireName) {
        return Arrays.stream(values()).filter(kind -> kind.wireName.equals(wireName)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("An index is 'pgvector' or 'file', not '" + wireName + "'"));
    }

    @Override
    public String toString() {
        return wireName;
    }
}
