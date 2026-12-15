package ai.mindconnect.plugin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The plugins added and not installed yet, by name: plugins of one name are alternatives of each other, and one
 * of them is installed. The only one added; else the one the host added; else the one the host prefers. What
 * nothing decides is a conflict, said at the start, all of them at once. Guarded by the registry.
 */
final class Alternatives {

    /** One plugin added, and whether the host added it rather than the runtime or the class path. */
    record Added(Plugin plugin, boolean host) {
    }

    private final Map<String, List<Added>> waiting = new LinkedHashMap<>();
    private final Map<String, String> preferred = new LinkedHashMap<>();
    /** The names installed, with the implementation chosen. */
    private final Map<String, String> chosen = new LinkedHashMap<>();
    private final Set<String> conflicts = new LinkedHashSet<>();
    private final List<String> leftOut = new ArrayList<>();

    /**
     * Notes a plugin; the same one, or one of the same name and implementation, is kept once — the host's where
     * the runtime brought one too.
     */
    void add(Plugin plugin, boolean host) {
        String installedAs = chosen.get(plugin.name());
        if (installedAs != null) {
            if (!installedAs.equals(plugin.implementation())) {
                conflicts.add("Plugin " + plugin.name() + " is installed as " + installedAs + " before "
                        + plugin.implementation() + " was added: add both before anything is asked of the registry.");
            }
            return;
        }
        List<Added> added = waiting.computeIfAbsent(plugin.name(), name -> new ArrayList<>());
        for (int at = 0; at < added.size(); at++) {
            Added one = added.get(at);
            if (one.plugin().implementation().equals(plugin.implementation())) {
                // Of one name and implementation the host's stands in for the runtime's; else the first stays.
                if (host && !one.host()) {
                    added.set(at, new Added(plugin, true));
                }
                return;
            }
        }
        added.add(new Added(plugin, host));
    }

    void prefer(String name, String implementation) {
        preferred.put(name, implementation);
    }

    boolean waiting() {
        return !waiting.isEmpty();
    }

    /** The plugins to install now, one of each name, in the order their names were first added. */
    List<Added> choose() {
        List<Added> install = new ArrayList<>();
        waiting.forEach((name, added) -> {
            Added one = choose(name, added);
            chosen.put(name, one.plugin().implementation());
            install.add(one);
            added.stream().filter(other -> other != one).forEach(other -> leftOut.add("Plugin " + name + " ("
                    + one.plugin().implementation() + ") chosen, " + other.plugin().implementation() + " left out"));
        });
        waiting.clear();
        return install;
    }

    private Added choose(String name, List<Added> added) {
        String implementation = preferred.get(name);
        if (implementation != null) {
            for (Added one : added) {
                if (one.plugin().implementation().equals(implementation)) {
                    return one;
                }
            }
        }
        if (added.size() == 1) {
            return added.get(0);
        }
        List<Added> host = added.stream().filter(Added::host).toList();
        if (host.size() == 1) {
            return host.get(0);
        }
        List<String> implementations = added.stream().map(one -> one.plugin().implementation()).toList();
        conflicts.add("Plugin " + name + " comes as " + String.join(" and as ", implementations)
                + ". Choose one with preferPlugin(\"" + name + "\", \"" + implementations.get(implementations.size() - 1)
                + "\"), or leave one out.");
        // Until the start says so: the last, as a later plugin of a name once replaced the earlier.
        return (host.isEmpty() ? added : host).get((host.isEmpty() ? added : host).size() - 1);
    }

    /** Which implementation of a name was chosen and which left out, to be said at the start. */
    List<String> leftOut() {
        return List.copyOf(leftOut);
    }

    /** What nothing decides, and every preference that names no plugin added. */
    List<String> conflicts() {
        List<String> all = new ArrayList<>(conflicts);
        preferred.forEach((name, implementation) -> {
            if (!implementation.equals(chosen.get(name))) {
                all.add("preferPlugin(\"" + name + "\", \"" + implementation + "\") names no plugin added");
            }
        });
        return all;
    }
}
