package ai.mindconnect.agent.management.builder;

import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.agent.management.ManagementPlugin;
import ai.mindconnect.agent.management.adapter.file.FileAgentRepositoryPlugin;
import ai.mindconnect.agent.migration.plugin.FileMigrationPlugin;
import ai.mindconnect.agent.migration.plugin.MigrationPlugin;
import ai.mindconnect.agent.plugin.attachment.AttachmentPlugin;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.plugin.toolresult.ToolResultPlugin;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.skill.adapter.file.FileSkillRepositoryPlugin;
import ai.mindconnect.agent.tool.adapter.file.FileToolRepositoryPlugin;
import ai.mindconnect.agent.tools.todo.adapter.file.FileTodoListRepositoryPlugin;
import ai.mindconnect.agent.tools.todo.plugin.TodoPlugin;
import ai.mindconnect.agent.tools.usermemory.adapter.file.FileUserMemoryRepositoryPlugin;
import ai.mindconnect.agent.tools.usermemory.plugin.UserMemoryPlugin;
import ai.mindconnect.agent.trace.adapter.file.FileLlmCallTraceRepositoryPlugin;
import ai.mindconnect.agent.trace.plugin.LlmCallTracePlugin;
import ai.mindconnect.namespace.adapter.file.FileNamespacePlugin;
import ai.mindconnect.namespace.plugin.NamespacePlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.user.adapter.file.FileUserPlugin;
import ai.mindconnect.user.plugin.UserPlugin;

/**
 * The installation's own plugins, in the one order they are installed in after the session
 * runtime's: what they add to a prompt, to the tools offered and to a model call keeps that order.
 * The stores are the files under the data directory unless the program gave others; the namespaces
 * and the users come last, each with its store on files where the stores are files.
 */
final class InstallationPlugins {

    private InstallationPlugins() {
    }

    static List<Plugin> of(SessionRuntimeBuilder sessions, PluginRegistry registry, ManagementPart part) {
        boolean files = part.stores == null;
        List<Plugin> plugins = new ArrayList<>(List.of(new MigrationPlugin(), new LlmCallTracePlugin(),
                new ToolRegistryPlugin()));
        plugins.addAll(DirectoryPlugins.of(sessions, registry, part));
        plugins.addAll(List.of(new ManagementPlugin(), new AttachmentPlugin(), new ToolResultPlugin(),
                new TodoPlugin(), new UserMemoryPlugin()));
        plugins.addAll(files ? List.of(new FileSessionRepositoryPlugin(), new FileAgentRepositoryPlugin(),
                new FileSkillRepositoryPlugin(), new FileLlmCallTraceRepositoryPlugin(),
                new FileTodoListRepositoryPlugin(), new FileUserMemoryRepositoryPlugin(),
                new FileToolRepositoryPlugin(), new FileMigrationPlugin()) : part.stores);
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
