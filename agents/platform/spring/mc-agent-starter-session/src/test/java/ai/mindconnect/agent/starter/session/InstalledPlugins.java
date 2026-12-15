package ai.mindconnect.agent.starter.session;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * What a started registry holds, as text to compare: the plugins in their order, which plugin
 * provides each service, the defaults, every contribution and hook in its order by the class that
 * made it — with {@code @order} behind one that stands at another order than the default — and the
 * settings. The registry says none of it, so it is read off its fields.
 */
final class InstalledPlugins {

    private InstalledPlugins() {
    }

    @SuppressWarnings("unchecked")
    static String of(PluginRegistry registry) throws ReflectiveOperationException {
        StringBuilder out = new StringBuilder("== plugins\n");
        ((Map<String, Plugin>) field(registry, "plugins")).forEach((name, plugin) -> out.append(name).append(' ')
                .append(plugin.getClass().isAnonymousClass() ? "(anonymous)" : plugin.getClass().getName()).append('\n'));
        section(out, "provided by", ((Map<Class<?>, String>) field(registry, "providedBy")).entrySet().stream()
                .map(entry -> entry.getKey().getName() + " <- " + entry.getValue()).toList());
        // What the start log says, in the order it says it.
        out.append("== in place of\n");
        ((List<String>) field(registry, "replaced")).forEach(line -> out.append(line).append('\n'));
        lifecycle(out, ((Map<String, Plugin>) field(registry, "plugins")).values());
        section(out, "defaults", ((Map<Class<?>, ?>) field(field(registry, "serviceMaker"), "defaults")).keySet().stream()
                .map(Class::getName).toList());
        List<String> contributions = new ArrayList<>();
        for (Map.Entry<Class<?>, List<?>> entry : ((Map<Class<?>, List<?>>) field(registry, "contributions")).entrySet()) {
            contributions.add(entry.getKey().getName() + " " + ordered(entry.getValue()));
        }
        section(out, "contributions", contributions);
        List<String> hooks = new ArrayList<>();
        for (Map.Entry<String, Object> point : ((Map<String, Object>) field(registry, "hooks")).entrySet()) {
            List<String> kinds = new ArrayList<>();
            for (String kind : List.of("before", "after", "around")) {
                kinds.add(kind + "=" + ordered((List<?>) field(point.getValue(), kind)));
            }
            kinds.add("listeners=" + ((List<?>) field(point.getValue(), "listeners")).stream()
                    .map(InstalledPlugins::origin).toList());
            hooks.add(point.getKey() + " " + kinds);
        }
        section(out, "hooks", hooks);
        section(out, "values", ((Map<String, Object>) field(field(registry, "settingReader"), "values")).entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue()).toList());
        section(out, "settings", registry.settings().stream().map(setting -> setting.key()).toList());
        return out.toString();
    }

    /** Which plugins start, take up work and close, each in the order the registry calls them. */
    private static void lifecycle(StringBuilder out, java.util.Collection<Plugin> plugins) throws ReflectiveOperationException {
        out.append("== lifecycle\n");
        for (String step : List.of("start", "startWork", "close")) {
            List<String> names = new ArrayList<>();
            for (Plugin plugin : plugins) {
                if (plugin.getClass().getMethod(step).getDeclaringClass() != Plugin.class) {
                    names.add(plugin.name());
                }
            }
            if (step.equals("close")) {
                java.util.Collections.reverse(names);
            }
            out.append(step).append(' ').append(names).append('\n');
        }
    }

    /** {@code text}, also written to {@code target/installed-plugins/<name>.txt}: what to compare a snapshot with. */
    static String keptAs(String name, String text) throws java.io.IOException {
        java.nio.file.Path file = java.nio.file.Path.of("target", "installed-plugins", name + ".txt");
        java.nio.file.Files.createDirectories(file.getParent());
        java.nio.file.Files.writeString(file, text);
        return text;
    }

    private static void section(StringBuilder out, String name, List<String> lines) {
        out.append("== ").append(name).append('\n');
        lines.stream().sorted().forEach(line -> out.append(line).append('\n'));
    }

    /** What the registry keeps with its order, each by its origin and {@code @order} where that is not the default. */
    private static List<String> ordered(List<?> entries) throws ReflectiveOperationException {
        List<String> lines = new ArrayList<>();
        for (Object entry : entries) {
            int order = (int) field(entry, "order");
            lines.add(origin(field(entry, "value")) + (order == Ordered.DEFAULT ? "" : " @" + order));
        }
        return lines;
    }

    /** The class that made a contribution or a hook: a lambda's declaring class, an anonymous class's outer one. */
    private static String origin(Object made) {
        String name = made.getClass().getName();
        int lambda = name.indexOf("$$Lambda");
        return (lambda >= 0 ? name.substring(0, lambda) : name).replaceAll("\\$[0-9]+", "\\$anonymous");
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Field field = (owner instanceof DefaultPluginRegistry ? DefaultPluginRegistry.class : owner.getClass())
                .getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
}
