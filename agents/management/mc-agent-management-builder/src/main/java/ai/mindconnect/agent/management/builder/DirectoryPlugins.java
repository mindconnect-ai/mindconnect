package ai.mindconnect.agent.management.builder;

import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.agent.management.directory.DirectoryPlugin;
import ai.mindconnect.agent.management.directory.SkillSourcePlugin;
import ai.mindconnect.agent.session.port.out.SessionSkillResolver;
import ai.mindconnect.agent.session.directory.DirectoryPromptPlugin;
import ai.mindconnect.agent.session.directory.ProjectAgentPlugin;
import ai.mindconnect.agent.session.directory.SettingsFilePlugin;
import ai.mindconnect.agent.session.directory.UserAgentPlugin;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The plugins that read the files around a session, each only where the program switched it on: a
 * server does not read the directories its users work in unless it was told to. The users' homes
 * bring the instruction files, the skill files and a project's agents along, at the places the
 * settings name where the program named none.
 */
final class DirectoryPlugins {

    private DirectoryPlugins() {
    }

    static List<Plugin> of(PluginRegistry registry, ManagementPart part) {
        List<Plugin> plugins = new ArrayList<>();
        if (part.userHomes) {
            // Installs the instruction files with the homes.
            plugins.add(new DirectoryPlugin());
        } else if (part.instructionDirectory != null) {
            plugins.add(new DirectoryPromptPlugin());
        }
        if (part.userHomes || part.skillDirectory != null) {
            plugins.add(new SkillSourcePlugin());
        } else {
            // The stored skills alone, without the files of a user or a project; in memory where no store keeps them.
            registry.provideDefault(SkillRepository.class, () -> new InMemorySkillRepository(registry.get(ScopeSupplier.class)));
            registry.contribute(SessionSkillResolver.class, SkillSourcePlugin.stored(registry));
        }
        if (part.settingsDirectory != null) {
            plugins.add(new SettingsFilePlugin());
        }
        if (part.userHomes || part.projectAgents) {
            plugins.add(new ProjectAgentPlugin());
        }
        // After the project's: a project's agent of the same name stands in for the user's.
        if (part.userAgentDirectory != null) {
            plugins.add(new UserAgentPlugin());
        }
        return plugins;
    }
}
