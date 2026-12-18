package ai.mindconnect.agent.session.directory;

import ai.mindconnect.agent.session.port.out.SessionSubAgentSource;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** Lets an agent hand tasks to the agents the project it works in keeps beside its code. */
public final class ProjectAgentPlugin implements Plugin {

    /** Where a project keeps its agents, one {@code <name>.md} each, relative to the working directory. */
    public static final String AGENT_DIRECTORY = SettingsFilePlugin.DIRECTORY_NAME + "/agents";

    @Override
    public String name() {
        return "project-agents";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.contribute(SessionSubAgentSource.class, new ProjectAgentFiles());
    }
}
