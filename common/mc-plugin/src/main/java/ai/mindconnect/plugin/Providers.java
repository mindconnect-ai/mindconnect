package ai.mindconnect.plugin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Who provides each service, and which of them the registry makes it with. What the host adds itself wins over
 * what the runtime brings — its own plugins and those found on the class path; a default loses to any provide.
 * Two providers that nothing tells apart are a conflict, said at the start, all of them at once. Guarded by the
 * registry.
 */
final class Providers {

    /** One provide: by which plugin, or the host itself, and whether the host added it. */
    private record Provider(String name, boolean host, Supplier<?> factory) {
    }

    private final Map<Class<?>, List<Provider>> provided = new LinkedHashMap<>();
    private final Map<Class<?>, List<Provider>> defaults = new LinkedHashMap<>();
    private final List<String> replaced = new ArrayList<>();

    /**
     * Notes a provide and answers the factory the type is made with from now on, or nothing where the one
     * there before stays.
     */
    Optional<Supplier<?>> provide(Class<?> type, String name, boolean host, Supplier<?> factory) {
        List<Provider> providers = provided.computeIfAbsent(type, t -> new ArrayList<>());
        Provider before = providers.isEmpty() ? null : winner(providers);
        // A plugin that provides a type again changes its own answer.
        providers.removeIf(provider -> provider.name().equals(name));
        providers.add(new Provider(name, host, factory));
        Provider now = winner(providers);
        // Said where it is decided, not where it is a conflict.
        if (before != null && !before.name().equals(now.name()) && now.host() != before.host()) {
            replaced.add(type.getSimpleName() + " from " + now.name() + " in place of the one from " + before.name());
        }
        return now.factory() == factory ? Optional.of(factory) : Optional.empty();
    }

    /** Notes a default; answers whether it is the first, the one the type is made with unless provided. */
    boolean provideDefault(Class<?> type, String name, Supplier<?> factory) {
        List<Provider> providers = defaults.computeIfAbsent(type, t -> new ArrayList<>());
        providers.removeIf(provider -> provider.name().equals(name));
        providers.add(new Provider(name, false, factory));
        return providers.size() == 1;
    }

    /** The host's, else the runtime's: the last of them until the start says. */
    private static Provider winner(List<Provider> providers) {
        boolean anyHost = providers.stream().anyMatch(Provider::host);
        List<Provider> candidates = providers.stream().filter(provider -> provider.host() == anyHost).toList();
        return candidates.get(candidates.size() - 1);
    }

    /** Which plugin's service each provided type is made with now. */
    Map<Class<?>, String> providedBy() {
        Map<Class<?>, String> by = new LinkedHashMap<>();
        provided.forEach((type, providers) -> by.put(type, winner(providers).name()));
        return by;
    }

    /** Which plugin's service another plugin's took the place of, in the order it happened. */
    List<String> replaced() {
        return List.copyOf(replaced);
    }

    /** Every double nothing decides. */
    List<String> conflicts() {
        List<String> conflicts = new ArrayList<>();
        provided.forEach((type, providers) -> {
            boolean anyHost = providers.stream().anyMatch(Provider::host);
            twice(type, providers.stream().filter(provider -> provider.host() == anyHost).toList()).ifPresent(conflicts::add);
        });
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
