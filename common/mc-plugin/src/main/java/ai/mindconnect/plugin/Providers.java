package ai.mindconnect.plugin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Who provides each service. A service has one provider: two plugins of different names that provide it are a
 * conflict, as are two defaults where nobody provides; a default loses to any provide. Said at the start, all of
 * them at once. Guarded by the registry.
 */
final class Providers {

    /** One provide: by which plugin, or the host itself. */
    private record Provider(String name, Supplier<?> factory) {
    }

    private final Map<Class<?>, List<Provider>> provided = new LinkedHashMap<>();
    private final Map<Class<?>, List<Provider>> defaults = new LinkedHashMap<>();

    /** Notes a provide; a plugin that provides a type again changes its own answer. */
    void provide(Class<?> type, String name, Supplier<?> factory) {
        note(provided, type, name, factory);
    }

    /** Notes a default; answers whether it is the first, the one the type is made with unless provided. */
    boolean provideDefault(Class<?> type, String name, Supplier<?> factory) {
        return note(defaults, type, name, factory) == 1;
    }

    private static int note(Map<Class<?>, List<Provider>> into, Class<?> type, String name, Supplier<?> factory) {
        List<Provider> providers = into.computeIfAbsent(type, t -> new ArrayList<>());
        providers.removeIf(provider -> provider.name().equals(name));
        providers.add(new Provider(name, factory));
        return providers.size();
    }

    /** Which plugin's service each provided type is made with now: the last, until the start says. */
    Map<Class<?>, String> providedBy() {
        Map<Class<?>, String> by = new LinkedHashMap<>();
        provided.forEach((type, providers) -> by.put(type, providers.get(providers.size() - 1).name()));
        return by;
    }

    /** Every double. */
    List<String> conflicts() {
        List<String> conflicts = new ArrayList<>();
        provided.forEach((type, providers) -> twice(type, providers).ifPresent(conflicts::add));
        defaults.forEach((type, providers) -> {
            if (!provided.containsKey(type)) {
                twice(type, providers).ifPresent(conflicts::add);
            }
        });
        return conflicts;
    }

    private static Optional<String> twice(Class<?> type, List<Provider> providers) {
        if (providers.size() < 2) {
            return Optional.empty();
        }
        List<String> names = providers.stream().map(provider -> "by " + provider.name()).toList();
        String by = String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.get(names.size() - 1);
        String times = providers.size() == 2 ? "twice" : providers.size() + " times";
        return Optional.of(type.getSimpleName() + " is provided " + times + ": " + by
                + ". Give them one name, as alternatives of each other, or leave one out.");
    }

    static String joined(List<String> conflicts) {
        return conflicts.stream().collect(Collectors.joining(" "));
    }
}
