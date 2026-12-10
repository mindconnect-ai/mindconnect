package ai.mindconnect.vectorstore.domain;

/**
 * An index as people see it: its definition, whether it is one of the host's built-in ones not
 * redefined by the namespace, and where it lives ("Postgres (pgvector) …" or "Files in …", and why).
 */
public record IndexView(IndexDefinition definition, boolean builtIn, String location) {

    public String name() {
        return definition.name();
    }
}
