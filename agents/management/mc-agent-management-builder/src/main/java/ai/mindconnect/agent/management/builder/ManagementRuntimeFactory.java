package ai.mindconnect.agent.management.builder;

import java.util.List;

import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.management.ManagementPlugin;
import ai.mindconnect.agent.management.adapter.file.FileAgentRepositoryPlugin;
import ai.mindconnect.agent.management.directory.DirectoryPromptPlugin;
import ai.mindconnect.agent.management.directory.ProjectAgentPlugin;
import ai.mindconnect.agent.management.directory.SettingsFilePlugin;
import ai.mindconnect.agent.management.directory.SkillSourcePlugin;
import ai.mindconnect.agent.management.directory.UserAgentPlugin;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.api.port.in.SessionEventListener;
import ai.mindconnect.agent.session.api.port.out.SessionSkillResolver;
import ai.mindconnect.agent.session.api.port.out.SessionStore;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.skill.adapter.file.FileSkillRepositoryPlugin;
import ai.mindconnect.agent.skill.domain.Skill;
import ai.mindconnect.agent.skill.port.out.SkillRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Makes the installation from what the program said: the session runtime with the management, the
 * stores on files and the directory plugins switched on, in the order the server installs them, on a
 * registry of its own that the management API is then asked from.
 */
final class ManagementRuntimeFactory {

    private ManagementRuntimeFactory() {
    }

    static PluginManagementRuntime create(SessionRuntimeBuilder sessions, ManagementPart part) {
        if (part.dataDirectory == null) {
            throw new IllegalStateException("An installation keeps its sessions and agents on files: "
                    + "call dataDirectory(Path) before build()");
        }
        PluginRegistry registry = new DefaultPluginRegistry();
        UserEventHub userEvents = new UserEventHub(registry.supplier(SessionStore.class),
                registry.supplier(ScopeSupplier.class));
        registry.contribute(SessionEventListener.class, userEvents);
        // In a session, the tools work in the session's working directory.
        sessions.registry(registry).tools(BuiltInTools.all());
        if (part.instructionDirectory != null) {
            sessions.plugin(new DirectoryPromptPlugin())
                    .setting(DirectoryPromptPlugin.USER_INSTRUCTIONS, part.instructionDirectory.toString());
        }
        if (part.skillDirectory != null) {
            sessions.plugin(new SkillSourcePlugin())
                    .setting(SkillSourcePlugin.USER_SKILLS, part.skillDirectory.toString());
        } else {
            // The stored skills alone, without the files of a user or a project.
            registry.contribute(SessionSkillResolver.class, SessionSkillResolver.of(() -> enabled(registry)));
        }
        if (part.settingsDirectory != null) {
            sessions.plugin(new SettingsFilePlugin())
                    .setting(SettingsFilePlugin.USER_SETTINGS, part.settingsDirectory.toString());
        }
        if (part.projectAgents) {
            sessions.plugin(new ProjectAgentPlugin());
        }
        // After the project's: a project's agent of the same name stands in for the user's.
        if (part.userAgentDirectory != null) {
            sessions.plugin(new UserAgentPlugin())
                    .setting(UserAgentPlugin.USER_AGENTS, part.userAgentDirectory.toString());
        }
        sessions.plugin(new ManagementPlugin())
                .plugin(new FileSessionRepositoryPlugin())
                .plugin(new FileAgentRepositoryPlugin())
                .plugin(new FileSkillRepositoryPlugin());
        part.plugins.forEach(sessions::plugin);
        return new PluginManagementRuntime(sessions.build(), registry, userEvents);
    }

    private static List<SkillDefinition> enabled(PluginRegistry registry) {
        return registry.get(SkillRepository.class).findAll().stream()
                .filter(Skill::enabled).map(Skill::definition).toList();
    }
}
