package ai.mindconnect.agent.management.builder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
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
    /** Whether the program named the model: configs, a chat gateway or a model gateway. */
    boolean modelGiven;
    /** {@code null} for one the runtime makes: the calling thread's scope, {@code Scope.local()} where none is bound. */
    ThreadBoundScopeSupplier scope;
    final Set<Class<? extends Plugin>> left = new LinkedHashSet<>();
    final List<Tool> registryTools = new ArrayList<>();
    final List<Plugin> plugins = new ArrayList<>();
}
