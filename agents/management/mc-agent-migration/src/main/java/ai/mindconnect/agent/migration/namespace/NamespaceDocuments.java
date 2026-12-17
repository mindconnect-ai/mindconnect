package ai.mindconnect.agent.migration.namespace;

import java.util.Map;

import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The stored namespace documents of an installation, read and written as they
 * lie, without the namespace record: a migration rewrites what the record no
 * longer reads. The documents are installation-wide, not one namespace's.
 */
public interface NamespaceDocuments {

    /** Each document that still carries {@code owner} or {@code members}, under its id. */
    Map<String, ObjectNode> withOwnerOrMembers();

    /** Every document, under its id. */
    Map<String, ObjectNode> all();

    /** Writes {@code document} as the namespace {@code id}'s. */
    void replace(String id, ObjectNode document);

    /** Where no namespaces are stored. */
    static NamespaceDocuments none() {
        return new NamespaceDocuments() {
            @Override
            public Map<String, ObjectNode> withOwnerOrMembers() {
                return Map.of();
            }

            @Override
            public Map<String, ObjectNode> all() {
                return Map.of();
            }

            @Override
            public void replace(String id, ObjectNode document) {
                throw new IllegalStateException("No namespaces are stored here");
            }
        };
    }
}
