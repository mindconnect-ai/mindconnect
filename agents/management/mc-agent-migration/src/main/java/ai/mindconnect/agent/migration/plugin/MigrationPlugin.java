package ai.mindconnect.agent.migration.plugin;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.management.format.AgentJson;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.migration.adapter.memory.InMemoryMigrationLog;
import ai.mindconnect.agent.migration.Migration;
import ai.mindconnect.agent.migration.MigrationLog;
import ai.mindconnect.agent.migration.MigrationRunner;
import ai.mindconnect.agent.migration.earlier.EarlierRuntimeData;
import ai.mindconnect.agent.migration.earlier.EarlierRuntimeMigration;
import ai.mindconnect.agent.migration.earlier.SessionConversationsMigration;
import ai.mindconnect.agent.migration.namespace.NamespaceCreatorAndUsersMigration;
import ai.mindconnect.agent.migration.namespace.NamespaceDocuments;
import ai.mindconnect.agent.migration.keys.StoredDocuments;
import ai.mindconnect.agent.migration.keys.StoredKeysMigration;
import ai.mindconnect.agent.migration.keys.InlineMediaKeysMigration;
import ai.mindconnect.agent.migration.keys.ToolCallKeysMigration;
import ai.mindconnect.agent.migration.keys.TurnTaskInlineMediaMigration;
import ai.mindconnect.agent.migration.keys.TurnTaskKeysMigration;
import ai.mindconnect.agent.migration.memory.FormWindowMemoryMigration;
import ai.mindconnect.agent.migration.workflow.WorkflowStepTypesMigration;
import ai.mindconnect.agent.session.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The migrations of an installation and the runner that applies them: the
 * ones of this module, and whatever other plugins contribute as
 * {@link Migration}. Where the log, the earlier runtime's data, the stored namespaces and the stored
 * sessions, agents, workflows and tasks are kept,
 * the place's plugin provides; without one, the log lasts as long as the process and there
 * is no earlier data. The host says when the runner runs, and in which
 * namespace.
 */
public final class MigrationPlugin implements Plugin {

    @Override
    public String name() {
        return "migrations";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(MigrationRunner.class, () -> {
            EarlierRuntimeData earlier = registry.find(EarlierRuntimeData.class).orElseGet(EarlierRuntimeData::none);
            ObjectMapper json = registry.get(ObjectMapper.class);
            List<Migration> migrations = new ArrayList<>(registry.all(Migration.class));
            migrations.add(new EarlierRuntimeMigration(earlier, registry.get(AgentRepository.class),
                    registry.get(SessionRepository.class), registry.get(SessionMessageRepository.class),
                    new AgentJson(json), json, Clock.systemUTC()));
            migrations.add(new SessionConversationsMigration(earlier, registry.get(SessionRepository.class),
                    registry.get(SessionMessageRepository.class), json, Clock.systemUTC()));
            migrations.add(new NamespaceCreatorAndUsersMigration(
                    registry.find(NamespaceDocuments.class).orElseGet(NamespaceDocuments::none)));
            StoredDocuments stored = registry.find(StoredDocuments.class).orElseGet(StoredDocuments::none);
            migrations.add(new StoredKeysMigration(stored));
            migrations.add(new ToolCallKeysMigration(stored));
            migrations.add(new WorkflowStepTypesMigration(stored));
            migrations.add(new FormWindowMemoryMigration(stored));
            migrations.add(new TurnTaskKeysMigration(stored));
            migrations.add(new InlineMediaKeysMigration(stored));
            migrations.add(new TurnTaskInlineMediaMigration(stored));
            return new MigrationRunner(migrations, registry.find(MigrationLog.class)
                    .orElseGet(() -> new InMemoryMigrationLog(registry.get(ScopeSupplier.class))), Clock.systemUTC());
        });
    }
}
