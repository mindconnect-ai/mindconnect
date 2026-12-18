package ai.mindconnect.agent.plugin.toolregistry;

import java.util.ArrayList;
import ai.mindconnect.agent.session.domain.TurnAgentContext;
import ai.mindconnect.plugin.setting.Setting;
import java.util.List;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolProvider;
import ai.mindconnect.agent.tool.port.out.ToolProviderSource;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.in.ToolSettingsService;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.agent.tool.service.DefaultToolSettingsService;
import ai.mindconnect.agent.tool.port.out.UserToolSource;
import ai.mindconnect.agent.tool.service.ConfiguredToolRegistry;
import ai.mindconnect.agent.tool.service.OverlayToolRegistry;
import ai.mindconnect.agent.tool.service.SpiToolRegistry;
import ai.mindconnect.agent.tool.service.ToolRegistryRef;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;

/**
 * The tools of an installation: every tool a module on the classpath
 * offers, less the ones the operator disabled, with the operator's settings
 * laid over them. Tools a program contributes under {@link ToolProvider}, or
 * makes later through a {@link ToolProviderSource}, join the classpath's, as if found there.
 */
public final class ToolRegistryPlugin implements Plugin {

    /**
     * A layer over the registry, for a plugin that has a say in which tools there are. Layers wrap
     * in order ({@code Ordered}, else as installed), so the last has the last word; the operator's
     * settings apply over all of them.
     */
    @FunctionalInterface
    public interface Layer {

        ToolRegistry over(ToolRegistry toolRegistry);
    }

    /** The names the installation switches off, comma-separated; blank for none. */
    public static final Setting<String> DISABLED = Setting.text("tools.disabled",
            "the tools the installation switches off, by name, comma-separated").defaultsTo("");

    /**
     * Whether the tools bind their providers when the runtime starts. A host whose services come from a
     * container that is still starting switches it off and calls {@link #warmUp()} once it is up.
     */
    public static final Setting<Boolean> WARM_UP_AT_START = Setting.flag("tools.warm-up-at-start",
            "whether the tools bind their providers when the runtime starts").defaultsTo(true);

    private SpiToolRegistry spiToolRegistry;
    private PluginRegistry installedIn;

    @Override
    public String name() {
        return "tool-registry";
    }

    @Override
    public List<Setting<?>> settings() {
        List<Setting<?>> settings = new ArrayList<>(ToolSetting.all());
        settings.add(DISABLED);
        settings.add(WARM_UP_AT_START);
        return settings;
    }

    @Override
    public void install(PluginRegistry registry) {
        installedIn = registry;
        registry.before(RegistryHook.START, RegistryHook.preparing(this::prepare));
        registry.after(RegistryHook.CLOSE, RegistryHook.closing(this::close));
        RegistryToolEnvironment.install(registry);
        registry.provide(ToolRegistryPlugin.class, () -> this);
        registry.provide(ToolRegistryRef.class, ToolRegistryRef::new);
        registry.provide(ToolRegistry.class, () -> {
            // Deferred: the tools bind their providers on warmUp, once the host is up.
            List<ToolProvider> given = new ArrayList<>(registry.all(ToolProvider.class));
            registry.all(ToolProviderSource.class).forEach(source -> given.addAll(source.providers()));
            spiToolRegistry = SpiToolRegistry.deferred(registry.get(ToolEnvironment.class), given);
            ToolRegistry offered = ConfiguredToolRegistry.of(spiToolRegistry, blankToNull(registry.getSetting(DISABLED)));
            for (Layer layer : registry.all(Layer.class)) {
                offered = layer.over(offered);
            }
            // The operator's settings outermost, so unwrapping this one registry shows the tools they
            // were made for, the ones switched off included.
            ToolRegistry source = offered;
            ToolRegistry effective = registry.find(ToolRepository.class)
                    .<ToolRegistry>map(operator -> new OverlayToolRegistry(source, operator))
                    .orElse(source);
            registry.get(ToolRegistryRef.class).set(effective);
            return effective;
        });
        // What the namespace decided about its tools, for whoever reads or changes it outside a turn.
        registry.provide(ToolSettingsService.class,
                () -> new DefaultToolSettingsService(() -> registry.find(ToolRepository.class)));
        // A deleted session's tools let go of what they hold for it: pooled MCP connections, started
        // containers. Not at the end of a turn: the next turn of the session reuses them.
        registry.contribute(SessionCleanup.class,
                session -> registry.get(ToolRegistry.class).releaseSession(session.id()));
        registry.contribute(SessionToolResolver.class, new ManagedToolResolver(registry.supplier(ToolRegistry.class)));
        // The user's own tools join the agent a turn runs as, so the offer, the rules and every hook of the
        // turn see one agent. Whoever keeps them: a service of the runtime or of the host, or nobody.
        registry.after(SessionHook.TURN_AGENT, (session, agent) -> withUserTools(agent, session,
                registry.get(ToolEnvironment.class).find(UserToolSource.class).orElseGet(UserToolSource::none)));
    }

    /**
     * {@code agent} with the tools the session's user keeps laid over its own, in a session that user chats
     * in. A sub-agent keeps its own, since somebody chose them for a narrow job.
     */
    static AgentDefinition withUserTools(AgentDefinition agent, TurnAgentContext session, UserToolSource userToolSource) {
        if (session.parentId().isPresent() || session.userId() == null) {
            return agent;
        }
        return agent.withToolBindings(userToolSource.apply(session.userId(), ManagedToolResolver.agentId(agent),
                agent.tools()));
    }

    /** Every plugin is installed: the services the providers bind to are there. */
    private void prepare() {
        if (installedIn.getSetting(WARM_UP_AT_START)) {
            warmUp();
        }
    }

    /** Binds the tools to their providers, once; call it once the host and its services are up. */
    public void warmUp() {
        installedIn.get(ToolRegistry.class);
        spiToolRegistry.warmUp();
    }

    /** Stops the warm-up and lets go of what the tools hold: pooled connections, started containers. */
    private void close() {
        if (spiToolRegistry != null) {
            spiToolRegistry.close();
        }
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
