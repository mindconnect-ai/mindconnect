package ai.mindconnect.agent.starter.namespace;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.service.ConfinedToolRegistry;
import ai.mindconnect.agent.tool.service.ToolPathConfinement;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SharedSetting;

/**
 * On a server with namespaces a tool's files stay in its namespace: the path overrides of a tool
 * binding lie in {@code <data.base-dir>/<namespace>/}, and a call without a working directory works
 * in {@code <data.base-dir>/<namespace>/tools} — not in {@code tools.base-dir}, which every
 * namespace would share.
 */
public final class NamespaceToolPaths implements Plugin {

    /** Whether tools stay in their namespace's directory; the admin app on one's own machine turns it off. */
    public static final Setting<Boolean> CONFINED = Setting.flag("tools.namespace-confined",
            "keep a tool's path overrides and default directory inside <data.base-dir>/<namespace>;"
                    + " off, an agent's baseDir may name any directory of the host").defaultsTo(true);

    /** The area of the namespace a call works in, asked per call; empty where tools are not confined. */
    public static Optional<ToolPathConfinement> confinement(PluginRegistry registry) {
        if (!registry.getSetting(CONFINED)) return Optional.empty();
        return Optional.of(new ToolPathConfinement(() -> registry.getSetting(SharedSetting.DATA_DIRECTORY)
                .resolve(registry.get(ScopeSupplier.class).namespace().value())));
    }

    @Override
    public String name() {
        return "namespace-tool-paths";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(CONFINED);
    }

    @Override
    public void install(PluginRegistry registry) {
        // Where an agent's tools are saved, the same area refuses an override outside it: a setting of the
        // application, there while the plugin installs.
        confinement(registry).ifPresent(confinement ->
                registry.provide(ToolPathConfinement.class, () -> confinement));
        // The setting is read when the tools are built, once every setting source is in place.
        registry.contribute(ToolRegistryPlugin.Layer.class, tools -> confinement(registry)
                .<ToolRegistry>map(confinement -> new ConfinedToolRegistry(tools, confinement)).orElse(tools));
    }
}
