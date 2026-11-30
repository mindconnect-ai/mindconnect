package ai.mindconnect.agent.plugin.toolregistry;

import java.util.ArrayList;
import ai.mindconnect.plugin.Setting;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.session.api.domain.SessionHook;
import ai.mindconnect.agent.session.api.port.out.SessionCleanup;
import ai.mindconnect.agent.session.api.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.api.port.out.PermissionRuleSource;
import ai.mindconnect.agent.tool.service.ConfiguredToolRegistry;
import ai.mindconnect.agent.tool.service.OverlayToolRegistry;
import ai.mindconnect.agent.tool.service.SpiToolRegistry;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.service.ToolRegistryRef;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.agent.tool.port.out.UserToolSource;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The tools of an installation: every tool a module on the classpath
 * offers, less the ones the operator disabled, with the operator's settings
 * laid over them — and their way into the runtime, which resolves a tool an
 * agent binds through this registry.
 *
 * <p>A tool asks its environment for what it works with: a service of the
 * runtime, a service of the host, a setting.
 *
 * <p>A program that builds its runtime in code contributes its own tools under
 * {@link ToolFactory}: they join the classpath's, as if found there.
 */
public final class ToolRegistryPlugin implements Plugin {

    /**
     * A layer over the registry, for a plugin that has a say in which tools
     * there are: every contributed one wraps what the ones before it left,
     * so the last has the last word. What an operator set for a tool is
     * applied over all of them.
     */
    @FunctionalInterface
    public interface Layer {

        ToolRegistry over(ToolRegistry tools);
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

    private SpiToolRegistry tools;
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
        // The installation's settings under the tools' own keys, unless the host says otherwise.
        registry.provideDefault(ToolSettingSource.class, () -> key -> ToolSetting.of(registry, key));
        registry.provideDefault(HostServiceSource.class, () -> type -> Optional.empty());
        registry.provide(ToolEnvironment.class, () -> new ToolEnvironment() {
            @Override
            public <T> Optional<T> get(Class<T> type) {
                Optional<T> own = registry.find(type);
                return own.isPresent() ? own : registry.get(HostServiceSource.class).find(type).map(type::cast);
            }

            @Override
            public Optional<String> getString(String key) {
                return registry.get(ToolSettingSource.class).get(key).filter(value -> !value.isBlank());
            }

            @Override
            public <T> T setting(Setting<T> setting) {
                return registry.setting(setting);
            }
        });
        registry.provide(ToolRegistryPlugin.class, () -> this);
        registry.provide(ToolRegistryRef.class, ToolRegistryRef::new);
        registry.provide(ToolRegistry.class, () -> {
            // Deferred: the tools bind their providers on warmUp, once the host is up.
            tools = SpiToolRegistry.deferred(registry.get(ToolEnvironment.class),
                    registry.all(ToolFactory.class));
            ToolRegistry offered = ConfiguredToolRegistry.of(tools, blankToNull(registry.setting(DISABLED)));
            for (Layer layer : registry.all(Layer.class)) {
                offered = layer.over(offered);
            }
            // The operator's settings outermost: whoever shows them unwraps this one registry to see
            // the tools they were made for, the ones switched off included.
            ToolRegistry source = offered;
            ToolRegistry effective = registry.find(ToolRepository.class)
                    .<ToolRegistry>map(operator -> new OverlayToolRegistry(source, operator))
                    .orElse(source);
            registry.get(ToolRegistryRef.class).set(effective);
            return effective;
        });
        // A deleted session's tools let go of what they hold for it: pooled MCP connections, started
        // containers. Not at the end of a turn: the next turn of the session reuses them.
        registry.contribute(SessionCleanup.class,
                session -> registry.get(ToolRegistry.class).releaseSession(session.id()));
        // Whoever keeps tools in their own account: a service of the runtime or of the host, or nobody.
        ManagedToolResolver resolver = new ManagedToolResolver(registry.supplier(ToolRegistry.class),
                () -> registry.get(ToolEnvironment.class).get(UserToolSource.class).orElseGet(UserToolSource::none));
        registry.contribute(SessionToolResolver.class, resolver);
        // An offer starts from what the agent names; what its user brought along is added here.
        registry.after(SessionHook.TOOL_OFFER, (context, tools) -> {
            List<ToolDefinition> offered = new ArrayList<>(tools);
            resolver.added(context.agent(), context.session()).stream()
                    .filter(added -> offered.stream().noneMatch(tool -> tool.name().equals(added.name())))
                    .forEach(offered::add);
            return offered;
        });
        // A tool the session's user wants to be asked about asks, whatever the agent's entry says.
        registry.contribute(PermissionRuleSource.class, session -> session.agent() == null ? List.of()
                : resolver.asking(session.agent(), session).stream()
                        .map(tool -> new PermissionRule(tool, PermissionEffect.ASK)).toList());
    }

    /**
     * Every plugin is installed: the services the providers bind to are there, and every rule a
     * program or another plugin states has been contributed.
     */
    @Override
    public void start() {
        // A tool is switched on by the agent naming it; the registry already leaves out what is disabled.
        // Contributed only now, after every stated rule: the first rule that covers a tool decides, and
        // this one is for the tools nobody stated a rule about.
        installedIn.contribute(PermissionRuleSource.class,
                session -> List.of(new PermissionRule(PermissionRule.ANY, PermissionEffect.ALLOW)));
        if (installedIn.setting(WARM_UP_AT_START)) {
            warmUp();
        }
    }

    /** Binds the tools to their providers, once; call it once the host and its services are up. */
    public void warmUp() {
        installedIn.get(ToolRegistry.class);
        tools.warmUp();
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
