package ai.mindconnect.agent.migration.keys;

import java.util.Set;

import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.agent.migration.keys.StoredDocuments.Kind;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * An answer kept on a stored question says how long an approval holds as the wire and the Java enum do: in a
 * message's {@code metadata.answer}, {@code remember: true} becomes {@code remember: "session"}. An answer that
 * says {@code session} already is left as it is, so a run that broke off runs again without harm.
 */
public final class RememberSessionMigration implements Migration {

    static final String SESSION = "session";

    private final StoredDocuments documents;

    public RememberSessionMigration(StoredDocuments documents) {
        this.documents = documents;
    }

    @Override
    public String id() {
        return "remembered-approvals-say-session";
    }

    @Override
    public String version() {
        return "0.9.0";
    }

    @Override
    public String migrate() {
        int messages = documents.rewrite(Kind.MESSAGE, Set.of("remember"), RememberSessionMigration::message);
        return "Wrote remember as session in the answers in " + messages + " message(s)";
    }

    /** A stored message: the answer in its metadata. */
    static boolean message(ObjectNode message) {
        JsonNode answer = message.path("metadata").path("answer");
        if (answer instanceof ObjectNode given && given.path("remember").isBoolean()) {
            if (given.get("remember").booleanValue()) {
                given.put("remember", SESSION);
            } else {
                given.remove("remember");
            }
            return true;
        }
        return false;
    }
}
