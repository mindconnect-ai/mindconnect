package ai.mindconnect.agent.session.directory;

import java.nio.file.Path;
import java.util.List;

import ai.mindconnect.agent.session.port.out.SessionSubAgentSource;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;

/**
 * Lets an agent hand tasks to the agents the user keeps in their own
 * directory. Installed after {@link ProjectAgentPlugin}, a project's agent of
 * the same name stands in for the user's: the project is right about its own
 * reviewer.
 */
public final class UserAgentPlugin implements Plugin {

    /** The directory of the user's agents, one {@code <name>.md} each. Required. */
    public static final Setting<String> USER_AGENTS = Setting.text("agent.agents.user-dir",
            "the directory of the user's own agents, one <name>.md each");

    @Override
    public String name() {
        return "user-agents";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(USER_AGENTS);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.contribute(SessionSubAgentSource.class, new UserAgentFiles(Path.of(registry.getSetting(USER_AGENTS))));
    }
}
