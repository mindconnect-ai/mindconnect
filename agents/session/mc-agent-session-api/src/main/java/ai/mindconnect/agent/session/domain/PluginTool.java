package ai.mindconnect.agent.session.domain;

import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import ai.mindconnect.plugin.PluginRegistry;

/**
 * A tool a session plugin brings of its own, which no tool registry holds: the plugin contributes one per
 * such tool, so that pages and checks know the name without a list of their own.
 *
 * @param name     the tool's name
 * @param bindable whether an agent gets the tool by binding it, as {@code ask_user}; otherwise the plugin
 *                 offers it by itself where it applies, and an agent does not bind it
 */
public record PluginTool(String name, boolean bindable) {

    /** A tool the plugin offers by itself where it applies. */
    public static PluginTool offered(String name) {
        return new PluginTool(name, false);
    }

    /** A tool an agent gets by binding it. */
    public static PluginTool whenBound(String name) {
        return new PluginTool(name, true);
    }

    /** The names of the tools the plugins in {@code registry} bring. */
    public static Set<String> names(PluginRegistry registry) {
        return names(registry, tool -> true);
    }

    /** The names of the tools the plugins in {@code registry} offer by themselves, which an agent does not bind. */
    public static Set<String> offeredNames(PluginRegistry registry) {
        return names(registry, tool -> !tool.bindable());
    }

    private static Set<String> names(PluginRegistry registry, Predicate<PluginTool> which) {
        return registry.all(PluginTool.class).stream().filter(which).map(PluginTool::name)
                .collect(Collectors.toUnmodifiableSet());
    }
}
