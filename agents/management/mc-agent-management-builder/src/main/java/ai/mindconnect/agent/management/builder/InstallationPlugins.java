package ai.mindconnect.agent.management.builder;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.namespace.access.plugin.AccessPlugin;
import ai.mindconnect.agent.management.agent.AgentEditingPlugin;
import ai.mindconnect.agent.management.plugin.ManagementPlugin;
import ai.mindconnect.agent.management.retention.SessionRetentionPlugin;
import ai.mindconnect.agent.management.skill.SkillEditingPlugin;
import ai.mindconnect.agent.management.vectorstore.VectorStoreEditingPlugin;
import ai.mindconnect.agent.migration.plugin.MigrationPlugin;
import ai.mindconnect.agent.plugin.attachment.AttachmentPlugin;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.plugin.toolresult.ToolResultPlugin;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.taskqueue.adapter.file.FileTaskQueuePlugin;
import ai.mindconnect.agent.tool.adapter.file.FileToolRepositoryPlugin;
import ai.mindconnect.agent.tools.todo.plugin.TodoPlugin;
import ai.mindconnect.agent.tools.usermemory.plugin.UserMemoryPlugin;
import ai.mindconnect.agent.plugin.llmtrace.LlmCallTracePlugin;
import ai.mindconnect.namespace.adapter.file.FileNamespacePlugin;
import ai.mindconnect.namespace.plugin.NamespacePlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.user.adapter.file.FileUserPlugin;
import ai.mindconnect.user.plugin.UserPlugin;

/**
 * The installation's own plugins, in the one order they are installed in after the session
 * runtime's: what they add to a prompt, to the tools offered and to a model call keeps that order.
 * The stores are found on the class path and each follows its {@link PersistenceSetting}; on files
 * — the default — the turns' task queue, the tool settings, the namespaces and the users are kept on
 * files too, and sessions in memory are kept a day.
 */
final class InstallationPlugins {

    private InstallationPlugins() {
    }

    static List<Plugin> of(SessionRuntimeBuilder sessionRuntimeBuilder, PluginRegistry registry, ManagementPart part) {
        SettingService settingService = registry.get(SettingService.class);
        boolean files = settingService.get(PersistenceSetting.class).kind() == Persistence.FILE;
        List<Plugin> plugins = new ArrayList<>(List.of(new MigrationPlugin(), new LlmCallTracePlugin(),
                new ToolRegistryPlugin()));
        plugins.addAll(DirectoryPlugins.of(sessionRuntimeBuilder, registry, part));
        // Sessions in memory, kept a day unless set otherwise.
        Duration sessionRetention = settingService.get(PersistenceSetting.class, "sessions").kind() == Persistence.MEMORY
                ? SessionRetentionPlugin.IN_MEMORY_RETENTION : Duration.ZERO;
        plugins.addAll(List.of(new ManagementPlugin(), new AgentEditingPlugin(), new SkillEditingPlugin(),
                new VectorStoreEditingPlugin(), new AccessPlugin(), new SessionRetentionPlugin(sessionRetention), new AttachmentPlugin(), new ToolResultPlugin(),
                new TodoPlugin(), new UserMemoryPlugin()));
        if (files) {
            // A turn waiting for an answer outlives the process.
            plugins.addAll(List.of(new FileTaskQueuePlugin(), new FileToolRepositoryPlugin()));
        }
        plugins.add(new NamespacePlugin());
        if (files) {
            plugins.add(new FileNamespacePlugin());
        }
        plugins.add(new UserPlugin());
        if (files) {
            plugins.add(new FileUserPlugin());
        }
        return plugins.stream().filter(plugin -> !part.left.contains(plugin.getClass())).toList();
    }
}
