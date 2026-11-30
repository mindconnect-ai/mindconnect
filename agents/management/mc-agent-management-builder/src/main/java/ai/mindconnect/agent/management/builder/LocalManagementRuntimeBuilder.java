package ai.mindconnect.agent.management.builder;

import java.nio.file.Path;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.api.domain.LlmConfig;

/**
 * An installation for one person on one machine, everything under one home directory: the user's
 * {@code AGENTS.md}, their skills in {@code skills/}, their agents in {@code agents/}, their
 * permission rules and model settings in {@code settings.json} and the data in {@code data/}. Every
 * session reads the files around it — the {@code AGENTS.md}, {@code .mindconnect/skills},
 * {@code .mindconnect/agents} and {@code .mindconnect/settings.json} of its working directory; the
 * project's agent or setting wins over the home's. An approval for always is written to the
 * project's {@code settings.json}, or the home's for a session without a working directory. The user
 * is {@code SessionSpec.LOCAL_USER}, the one a session opened with {@code SessionSpec.of(agent)}
 * belongs to.
 *
 * <pre>{@code
 * try (ManagementRuntime runtime = new LocalManagementRuntimeBuilder().model(config).agent(coder).build()) {
 *     Session session = runtime.sessionRuntime().sessionService()
 *             .open(SessionSpec.of(coder).inDirectory(project));
 * }
 * }</pre>
 *
 * <p>The same installation as {@link ManagementRuntimeBuilder} builds, with its choices made.
 */
public final class LocalManagementRuntimeBuilder {

    /** The home unless {@link #home} says otherwise. */
    public static final Path DEFAULT_HOME = Path.of(System.getProperty("user.home"), ".mindconnect");

    private final ManagementRuntimeBuilder installation = new ManagementRuntimeBuilder();
    private Path home = DEFAULT_HOME;

    /** As {@link ManagementRuntimeBuilder#model}. */
    public LocalManagementRuntimeBuilder model(LlmConfig... config) {
        installation.model(config);
        return this;
    }

    /** As {@link ManagementRuntimeBuilder#chatGateway}. */
    public LocalManagementRuntimeBuilder chatGateway(LlmChatGateway gateway) {
        installation.chatGateway(gateway);
        return this;
    }

    /** As {@link ManagementRuntimeBuilder#defaultModel}. */
    public LocalManagementRuntimeBuilder defaultModel(String configName) {
        installation.defaultModel(configName);
        return this;
    }

    /** As {@link ManagementRuntimeBuilder#modelGateway}. */
    public LocalManagementRuntimeBuilder modelGateway(ModelGateway gateway) {
        installation.modelGateway(gateway);
        return this;
    }

    /** Where the user's files and the data live; {@code ~/.mindconnect} unless said otherwise. */
    public LocalManagementRuntimeBuilder home(Path home) {
        this.home = home;
        return this;
    }

    /** As {@link ManagementRuntimeBuilder#agent}. */
    public LocalManagementRuntimeBuilder agent(AgentDefinition agent) {
        installation.agent(agent);
        return this;
    }

    /** As {@link ManagementRuntimeBuilder#permissionRule}. */
    public LocalManagementRuntimeBuilder permissionRule(PermissionRule... rule) {
        installation.permissionRule(rule);
        return this;
    }

    public ManagementRuntime build() {
        return installation.dataDirectory(home.resolve("data"))
                .instructionFiles(home)
                .skillFiles(home.resolve("skills"))
                .settingsFiles(home)
                .projectAgents()
                .userAgents(home.resolve("agents"))
                .build();
    }
}
