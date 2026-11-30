package ai.mindconnect.agent.migration.namespace;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import ai.mindconnect.agent.migration.Migration;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Namespace documents in the form the record reads: the creator in
 * {@code createdBy}, which earlier versions called {@code owner}, and everyone
 * who works in the namespace in {@code users}, which earlier versions kept in
 * one list {@code members}. A {@code createdBy} that is there wins over an
 * {@code owner}; {@code members} join the {@code users}; both old fields go.
 *
 * <p>The documents are installation-wide while the migration runs once per
 * namespace: only documents that still carry {@code owner} or {@code members}
 * are touched, so the run in the second namespace finds nothing left to do.
 */
public final class NamespaceCreatorAndUsersMigration implements Migration {

    private static final String OWNER = "owner";
    private static final String MEMBERS = "members";
    private static final String CREATED_BY = "createdBy";
    private static final String USERS = "users";

    private final NamespaceDocuments documents;

    public NamespaceCreatorAndUsersMigration(NamespaceDocuments documents) {
        this.documents = documents;
    }

    @Override
    public String id() {
        return "namespace-created-by-and-users";
    }

    @Override
    public String version() {
        return "0.8.5";
    }

    @Override
    public String migrate() {
        Map<String, ObjectNode> found = documents.withOwnerOrMembers();
        found.forEach((id, document) -> documents.replace(id, migrated(document)));
        return "Rewrote " + found.size() + " namespace document(s) from owner and members to createdBy and users";
    }

    /** The document in the new form; every other field stays where it was. */
    static ObjectNode migrated(ObjectNode document) {
        JsonNode owner = document.get(OWNER);
        boolean ownerCreated = owner != null && !owner.isNull() && !document.hasNonNull(CREATED_BY);
        ObjectNode out = JsonNodeFactory.instance.objectNode();
        document.fields().forEachRemaining(field -> {
            switch (field.getKey()) {
                case OWNER -> {
                    if (ownerCreated && !document.has(CREATED_BY)) out.set(CREATED_BY, owner);
                }
                case CREATED_BY -> out.set(CREATED_BY, ownerCreated ? owner : field.getValue());
                case MEMBERS -> {
                    if (!document.has(USERS)) out.set(USERS, users(document));
                }
                case USERS -> out.set(USERS, users(document));
                default -> out.set(field.getKey(), field.getValue());
            }
        });
        return out;
    }

    /** The users, then the members that are not among them yet. */
    private static ArrayNode users(ObjectNode document) {
        Set<String> entries = new LinkedHashSet<>();
        for (String list : new String[] {USERS, MEMBERS}) {
            JsonNode values = document.get(list);
            if (values == null || !values.isArray()) continue;
            values.forEach(value -> {
                if (value.isTextual()) entries.add(value.asText());
            });
        }
        ArrayNode users = JsonNodeFactory.instance.arrayNode();
        entries.forEach(users::add);
        return users;
    }
}
