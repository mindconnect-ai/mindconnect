package ai.mindconnect.plugin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The plugins added and not installed yet, by name: plugins of one name are alternatives of each other, and one
 * of them is installed — the only one added, else the one preferred. What that does not decide is a conflict, said
 * at the start, all of them at once. Guarded by the registry.
 */
final class Alternatives {

    private final Map<String, List<Plugin>> waiting = new LinkedHashMap<>();
    private final Map<String, String> preferred = new LinkedHashMap<>();
    /** The plugins installed, by name. */
    private final Map<String, Plugin> chosen = new LinkedHashMap<>();
    private final Set<String> conflicts = new LinkedHashSet<>();
    private final List<String> leftOut = new ArrayList<>();

    /** Notes a plugin; one added again — the same, or one equal to it — is kept once. */
    void add(Plugin plugin) {
        Plugin installed = chosen.get(plugin.name());
        if (installed != null) {
            if (!installed.equals(plugin)) {
                conflicts.add("Plugin " + plugin.name() + " is installed as " + installed.implementation() + " before "
                        + plugin.implementation() + " was added: add both before anything is asked of the registry.");
            }
            return;
        }
        List<Plugin> added = waiting.computeIfAbsent(plugin.name(), name -> new ArrayList<>());
        if (!added.contains(plugin)) {
            added.add(plugin);
        }
    }

    /**
     * For a plugin another installs inside its own install: whether to install it at once — so, where no plugin of
     * its name is added or installed; else it is noted as one more of that name.
     */
    boolean installsNow(Plugin plugin) {
        if (chosen.containsKey(plugin.name()) || waiting.containsKey(plugin.name())) {
            add(plugin);
            return false;
        }
        chosen.put(plugin.name(), plugin);
        return true;
    }

    void prefer(String name, String implementation) {
        preferred.put(name, implementation);
    }

    boolean waiting() {
        return !waiting.isEmpty();
    }

    /** The plugins to install now, one of each name, in the order their names were first added. */
    List<Plugin> choose() {
        List<Plugin> install = new ArrayList<>();
        waiting.forEach((name, added) -> {
            Plugin one = choose(name, added);
            chosen.put(name, one);
            install.add(one);
            added.stream().filter(other -> other != one).forEach(other -> leftOut.add("Plugin " + name + " ("
                    + one.implementation() + ") chosen, " + other.implementation() + " left out"));
        });
        waiting.clear();
        return install;
    }

    private Plugin choose(String name, List<Plugin> added) {
        String implementation = preferred.get(name);
        List<Plugin> candidates = implementation == null ? added
                : added.stream().filter(one -> one.implementation().equals(implementation)).toList();
        if (candidates.isEmpty()) {
            candidates = added;
        }
        if (candidates.size() > 1) {
            List<String> implementations = candidates.stream().map(Plugin::implementation).toList();
            conflicts.add(implementations.stream().distinct().count() < implementations.size()
                    ? "Plugin " + name + " is added " + candidates.size() + " times as " + String.join(" and as ", implementations)
                            + ": two plugins of one name and implementation. Give each its own implementation(), or leave one out."
                    : "Plugin " + name + " comes as " + String.join(" and as ", implementations)
                            + ". Choose one with preferPlugin(\"" + name + "\", \"" + implementations.get(implementations.size() - 1)
                            + "\"), or leave one out.");
        }
        // Until the start says so: the last, as a later plugin of a name once replaced the earlier.
        return candidates.get(candidates.size() - 1);
    }

    /** Which implementation of a name was chosen and which left out, to be said at the start. */
    List<String> leftOut() {
        return List.copyOf(leftOut);
    }

    /** What nothing decides, and every preference that names no plugin added. */
    List<String> conflicts() {
        List<String> all = new ArrayList<>(conflicts);
        preferred.forEach((name, implementation) -> {
            Plugin installed = chosen.get(name);
            if (installed == null || !implementation.equals(installed.implementation())) {
                all.add("preferPlugin(\"" + name + "\", \"" + implementation + "\") names no plugin added");
            }
        });
        return all;
    }
}
