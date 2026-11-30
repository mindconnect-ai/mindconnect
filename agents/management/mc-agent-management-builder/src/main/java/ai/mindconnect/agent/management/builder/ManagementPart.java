package ai.mindconnect.agent.management.builder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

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
    boolean userHomes;
    /** {@code null} for a registry of the runtime's own. */
    PluginRegistry registry;
    /** {@code null} for the calling thread's scope, the namespace {@code local} where none is bound. */
    ScopeSupplier scope;
    /** {@code null} while the stores are the files under the data directory. */
    List<Plugin> stores;
    final Set<Class<? extends Plugin>> left = new LinkedHashSet<>();
    final List<Tool> registryTools = new ArrayList<>();
    final List<Plugin> plugins = new ArrayList<>();
}
