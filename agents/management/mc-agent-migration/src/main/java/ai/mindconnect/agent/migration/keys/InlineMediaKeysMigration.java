package ai.mindconnect.agent.migration.keys;

import java.util.Map;
import java.util.Set;

import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.agent.migration.keys.StoredDocuments.Kind;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * A media source kept inline names its bytes as {@code MediaSource.Inline} does: {@code data} becomes
 * {@code base64Data}, in the content of a namespace's stored messages and of the messages waiting to steer
 * its sessions. The turn tasks, which are the installation's, {@link TurnTaskInlineMediaMigration} rewrites.
 *
 * <p>A source that has {@code base64Data} already keeps it and loses {@code data}, so a run that broke off
 * runs again without harm.
 */
public final class InlineMediaKeysMigration implements Migration {

    static final String INLINE = "inline";
    static final Map<String, String> SOURCE = Map.of("data", "base64Data");

    private final StoredDocuments documents;

    public InlineMediaKeysMigration(StoredDocuments documents) {
        this.documents = documents;
    }

    @Override
    public String id() {
        return "inline-media-follows-java-names";
    }

    @Override
    public String version() {
        return "0.9.0";
    }

    @Override
    public String migrate() {
        int messages = documents.rewrite(Kind.MESSAGE, Set.of(INLINE), message -> content(message.get("content")));
        int steering = documents.rewrite(Kind.STEERING, Set.of(INLINE), InlineMediaKeysMigration::steering);
        return "Renamed the data of inline media to base64Data in " + messages + " message(s) and the steering of "
                + steering + " session(s)";
    }

    /** The waiting messages of a session's steering: the content of each. */
    static boolean steering(ObjectNode steering) {
        boolean changed = false;
        for (JsonNode waiting : steering.path("waiting")) {
            changed |= content(waiting.get("content"));
        }
        return changed;
    }

    /** A message's content: the source of each part that keeps its bytes inline. */
    static boolean content(JsonNode content) {
        boolean changed = false;
        if (content != null && content.isArray()) {
            for (JsonNode part : content) {
                JsonNode source = part.get("source");
                if (source != null && INLINE.equals(source.path("kind").asText())) {
                    changed |= StoredKeysMigration.renamed(source, SOURCE);
                }
            }
        }
        return changed;
    }
}
