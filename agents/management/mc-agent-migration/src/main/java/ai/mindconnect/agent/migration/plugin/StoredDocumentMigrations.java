package ai.mindconnect.agent.migration.plugin;

import java.util.List;

import ai.mindconnect.agent.migration.Migration;
import java.time.Clock;

import ai.mindconnect.agent.migration.chat.ChatMarkMigration;
import ai.mindconnect.agent.migration.keys.InlineMediaKeysMigration;
import ai.mindconnect.agent.migration.keys.RememberSessionMigration;
import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.migration.keys.StoredKeysMigration;
import ai.mindconnect.agent.migration.keys.ToolCallKeysMigration;
import ai.mindconnect.agent.migration.keys.TurnTaskInlineMediaMigration;
import ai.mindconnect.agent.migration.keys.TurnTaskKeysMigration;
import ai.mindconnect.agent.migration.memory.FormWindowMemoryMigration;
import ai.mindconnect.agent.migration.turn.SteeringContentMigration;
import ai.mindconnect.agent.migration.turn.TurnTaskOutcomeMigration;
import ai.mindconnect.agent.migration.workflow.WorkflowStepTypesMigration;

/** The migrations that rewrite stored documents as they lie, on the documents of the place's plugin. */
final class StoredDocumentMigrations {

    private StoredDocumentMigrations() {
    }

    static List<Migration> of(StoredDocuments stored) {
        return List.of(
                new StoredKeysMigration(stored),
                new ToolCallKeysMigration(stored),
                new RememberSessionMigration(stored),
                new WorkflowStepTypesMigration(stored),
                new FormWindowMemoryMigration(stored),
                new TurnTaskKeysMigration(stored),
                new InlineMediaKeysMigration(stored),
                new TurnTaskInlineMediaMigration(stored),
                new SteeringContentMigration(stored),
                new TurnTaskOutcomeMigration(stored),
                new ChatMarkMigration(stored, Clock.systemUTC()));
    }
}
