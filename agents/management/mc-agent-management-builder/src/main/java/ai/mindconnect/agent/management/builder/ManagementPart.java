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
    /** {@code null} for a registry of the runtime's own. */
    PluginRegistry registry;
    /** {@code null} for one the runtime makes: the calling thread's scope, {@code Scope.local()} where none is bound. */
    ThreadBoundScopeSupplier scope;
    /** Typed settings given in code, set on the registry before the installation's plugins are chosen. */
    final List<TypedSetting> typedSettings = new ArrayList<>();
    final Set<Class<? extends Plugin>> left = new LinkedHashSet<>();
    final List<Tool> registryTools = new ArrayList<>();
    final List<Plugin> plugins = new ArrayList<>();

    /** A record marked with {@code @SettingPrefix}, for {@code name} or unnamed ({@code null}). */
    record TypedSetting(String name, Object value) {
    }
}
