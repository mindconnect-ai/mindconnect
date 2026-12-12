package ai.mindconnect.agent.migration.keys;

import java.util.Set;

import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.agent.migration.keys.StoredDocuments.Kind;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * {@link InlineMediaKeysMigration} for the turn tasks: {@code data} becomes {@code base64Data} in the
 * content of the user message a turn task carries in its payload and of the answer its state keeps.
 *
 * <p>The tasks are the installation's, not a namespace's: it runs once, before the queue opens. What it
 * finds renamed already it leaves.
 */
public final class TurnTaskInlineMediaMigration implements Migration {

    private final StoredDocuments documents;

    public TurnTaskInlineMediaMigration(StoredDocuments documents) {
        this.documents = documents;
    }

    @Override
    public String id() {
        return "turn-task-inline-media-follows-java-names";
    }

    @Override
    public boolean installationWide() {
        return true;
    }

    @Override
    public String version() {
        return "0.9.0";
    }

    @Override
    public String migrate() {
        int tasks = documents.rewrite(Kind.TASK, Set.of(InlineMediaKeysMigration.INLINE),
                TurnTaskInlineMediaMigration::task);
        return "Renamed the data of inline media to base64Data in " + tasks + " turn task(s)";
    }

    /** A turn task: its user message and its answer. */
    static boolean task(ObjectNode task) {
        if (!TurnTaskKeysMigration.TURN.equals(task.path("type").asText())) {
            return false;
        }
        boolean changed = InlineMediaKeysMigration.content(task.path("payload").path("userMessage").get("content"));
        return InlineMediaKeysMigration.content(task.path("state").path("outcome").path("answer").get("content"))
                | changed;
    }
}
