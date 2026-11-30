package ai.mindconnect.agent.management.builder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.plugin.Plugin;

/** What a program said to a {@link ManagementRuntimeBuilder} beyond what the session builder holds. */
final class ManagementPart {

    Path dataDirectory;
    /** {@code null} while the instruction files are off. */
    Path instructionDirectory;
    /** {@code null} while the skill files are off. */
    Path skillDirectory;
    /** {@code null} while the settings files are off. */
    Path settingsDirectory;
    boolean projectAgents;
    /** {@code null} while the user's agents are off. */
    Path userAgentDirectory;
    final List<Plugin> plugins = new ArrayList<>();
}
