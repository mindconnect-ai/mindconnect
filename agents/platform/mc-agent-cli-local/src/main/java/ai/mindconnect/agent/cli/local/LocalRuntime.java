package ai.mindconnect.agent.cli.local;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.cli.local.file.FileAgentResolver;
import ai.mindconnect.agent.cli.local.file.FileApprovalMemory;
import ai.mindconnect.agent.cli.local.file.FileSourcePlugin;
import ai.mindconnect.agent.cli.local.file.HarnessDirectories;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.agent.session.api.port.out.SessionStore;
import ai.mindconnect.agent.session.api.port.out.SessionAgentResolver;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.session.adapter.file.FileSessionMessageRepository;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepository;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;

/**
 * The runtime as the local harness wants it: the SDK's runtime with files
 * in place of memory — sessions under the home directory, agents, skills,
 * settings and permissions from {@code .mc} folders — and an agent to
 * start with for a directory that defines none.
 */
public final class LocalRuntime {

    /** The agent used when none is named: enough to look around a project and change it. */
    public static final String DEFAULT_AGENT = "assistant";

    /** One user on one machine: everything the harness keeps is in one namespace. */
    private static final String NAMESPACE = "default";

    private static final AgentDefinition BUILT_IN = new AgentDefinition(DEFAULT_AGENT,
            "A coding assistant working in the project directory.",
            "You are a coding assistant working in the user's project directory. Look at the files "
                    + "before you answer questions about them, and say what you changed.",
            ModelSettings.NONE,
            ToolBinding.allOf("read_file", "write_file", "list_files", "search_files", "ask_user"),
            30, Map.of());

    private final Path home;
    private final JsonMapperFactory json;

    public LocalRuntime(Path home, JsonMapperFactory json) {
        this.home = home;
        this.json = json;
    }

    /** A builder that lacks only the model. */
    public SessionRuntimeBuilder builder() {
        ObjectMapper json = this.json.create().registerModule(new JavaTimeModule());
        HarnessDirectories directories = new HarnessDirectories(home);
        ScopeSupplier scope = ScopeSupplier.fixed(new Namespace(NAMESPACE));
        Path data = home.resolve(".mc").resolve("data");
        SessionStore sessions = new DefaultSessionStore(new FileSessionRepository(data, json, scope),
                new FileSessionMessageRepository(data, json, scope, Clock.systemUTC()));
        return new SessionRuntimeBuilder()
                // One namespace of its own, and the sessions on files in the user's home.
                .plugin(provides("local", registry -> {
                    registry.provide(ScopeSupplier.class, () -> scope);
                    registry.provide(SessionStore.class, () -> sessions);
                    registry.provide(HarnessDirectories.class, () -> directories);
                }))
                .approvalMemory(new FileApprovalMemory(() -> sessions, directories, json))
                // Writing is the one thing here that cannot be taken back by reading again.
                .permissionRule(PermissionRule.ask("write_file"))
                .plugin(new FileSourcePlugin())
                // After the files: an agent of this name in a .mc folder replaces the built-in one.
                .plugin(provides("agent-built-in", registry -> registry.contribute(SessionAgentResolver.class,
                        SessionAgentResolver.of(AgentResolver.of(BUILT_IN)))));
    }

    /**
     * A session that works in a directory: where its files are, and whose
     * {@code .mc} folder holds for it. The agent is looked up once, here —
     * the session keeps it as it was found.
     */
    public SessionSpec sessionIn(Path workingDirectory, UserId userId, String agentName) {
        Path directory = workingDirectory.toAbsolutePath();
        HarnessDirectories directories = new HarnessDirectories(home);
        AgentDefinition agent = FileAgentResolver.in(directories.configDirectories(directory))
                .resolve(agentName)
                .or(() -> DEFAULT_AGENT.equals(agentName) ? Optional.of(BUILT_IN) : Optional.empty())
                .orElseThrow(() -> new IllegalArgumentException("There is no agent " + agentName));
        return new SessionSpec(userId, null, agent,
                Map.of(HarnessDirectories.WORKING_DIRECTORY, directory.toString()));
    }

    private static Plugin provides(String name, java.util.function.Consumer<PluginRegistry> install) {
        return new Plugin() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public void install(PluginRegistry registry) {
                install.accept(registry);
            }
        };
    }
}
