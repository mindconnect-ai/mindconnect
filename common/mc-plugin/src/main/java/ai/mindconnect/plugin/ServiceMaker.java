package ai.mindconnect.plugin;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * The services of a registry, each made once, by the thread that first asks for it; a factory that
 * makes {@code null} says the service is not there after all. One lock holds
 * for making any of them: two factories that need each other's service on two threads would wait
 * for each other for good if each service had its own. A service that is there is found without it.
 */
final class ServiceMaker {

    private final Map<Class<?>, Supplier<?>> factories = new ConcurrentHashMap<>();
    private final Map<Class<?>, Supplier<?>> defaults = new ConcurrentHashMap<>();
    private final Map<Class<?>, Object> services = new ConcurrentHashMap<>();
    /** What wraps each service once it is made, in the order registered: the first innermost. */
    private final Map<Class<?>, List<UnaryOperator<Object>>> decorators = new ConcurrentHashMap<>();
    /** Kept for a service whose factory made {@code null}: asked again, it is not there. */
    private static final Object NONE = new Object();
    private final ReentrantLock making = new ReentrantLock();
    /** The types whose factories run now, each asked for by the one before it; guarded by {@link #making}. */
    private final Set<Class<?>> typesUnderway = new LinkedHashSet<>();

    void provide(Class<?> type, Supplier<?> factory) {
        making.lock();
        try {
            factories.put(type, factory);
            services.remove(type);
        } finally {
            making.unlock();
        }
    }

    void provideDefault(Class<?> type, Supplier<?> factory) {
        defaults.putIfAbsent(type, factory);
    }

    /** Wraps the service of {@code type} whenever it is made; one made already is made again, wrapped. */
    void decorate(Class<?> type, UnaryOperator<Object> decorator) {
        making.lock();
        try {
            decorators.computeIfAbsent(type, t -> new CopyOnWriteArrayList<>()).add(decorator);
            services.remove(type);
        } finally {
            making.unlock();
        }
    }

    /** Whether the type is provided, other than by a default. */
    boolean chosen(Class<?> type) {
        return factories.containsKey(type);
    }

    boolean provides(Class<?> type) {
        return factories.containsKey(type) || defaults.containsKey(type);
    }

    <T> Optional<T> find(Class<T> type) {
        Object service = services.get(type);
        if (service == null && provides(type)) {
            service = made(type);
        }
        return service == NONE ? Optional.empty() : Optional.ofNullable(type.cast(service));
    }

    /** The service, made here unless another thread made it meanwhile. */
    private Object made(Class<?> type) {
        making.lock();
        try {
            Object service = services.get(type);
            if (service != null) {
                return service;
            }
            if (!typesUnderway.add(type)) {
                throw new IllegalStateException("Service " + type.getSimpleName() + " is needed to make itself: "
                        + typesUnderway.stream().map(Class::getSimpleName).collect(Collectors.joining(" -> "))
                        + " -> " + type.getSimpleName());
            }
            try {
                service = (factories.containsKey(type) ? factories : defaults).get(type).get();
                if (service == null) {
                    services.put(type, NONE);
                    return NONE;
                }
                for (UnaryOperator<Object> decorator : decorators.getOrDefault(type, List.of())) {
                    service = decorator.apply(service);
                }
                services.put(type, service);
                return service;
            } finally {
                typesUnderway.remove(type);
            }
        } finally {
            making.unlock();
        }
    }
}
