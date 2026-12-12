package ai.mindconnect.agent.migration.turn;

import java.util.Set;

import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.migration.keys.StoredDocuments.Kind;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * A message waiting to steer a session that was stored before steering took content parts kept its words
 * in {@code text}: they become its {@code content}, one text part, and {@code text} goes — also the
 * {@code null} every message stored since carries.
 *
 * <p>A message whose content is there already keeps it, so a run that broke off runs again without harm.
 */
public final class SteeringContentMigration implements Migration {

    private final StoredDocuments documents;

    public SteeringContentMigration(StoredDocuments documents) {
        this.documents = documents;
    }

    @Override
    public String id() {
        return "steering-text-becomes-content";
    }

    @Override
    public String version() {
        return "0.9.0";
    }

    @Override
    public String migrate() {
        int sessions = documents.rewrite(Kind.STEERING, Set.of("text"), SteeringContentMigration::steering);
        return "Moved the text of waiting messages into their content in the steering of " + sessions + " session(s)";
    }

    /** A session's steering: each waiting message that still has {@code text}. */
    static boolean steering(ObjectNode steering) {
        boolean changed = false;
        for (JsonNode node : steering.path("waiting")) {
            if (node instanceof ObjectNode waiting && waiting.has("text")) {
                JsonNode text = waiting.remove("text");
                if (!waiting.path("content").isArray() && text.isTextual()) {
                    ArrayNode content = waiting.arrayNode();
                    content.addObject().put("kind", "text").put("text", text.asText());
                    waiting.set("content", content);
                }
                changed = true;
            }
        }
        return changed;
    }
}
