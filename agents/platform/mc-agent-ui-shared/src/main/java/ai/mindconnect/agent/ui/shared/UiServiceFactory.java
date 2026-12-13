package ai.mindconnect.agent.ui.shared;

import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Admin and chat UI on any host: builds a UI service from its one public constructor, each parameter
 * taken by type from the host's values, the UI services built already, the plugin registry or the host; the
 * LLM configs and workflows only from the host, read-checked as it hands them to its doors, never the
 * registry's unfiltered ones the runtime resolves through. Made with {@link #of}, it has no registry and
 * the values are the host.
 */
public final class UiServiceFactory {

    public static final Set<Class<?>> DOORS = Set.of(LlmConfigService.class, WorkflowDataRepository.class);

    private final List<String> uiPackages;
    private final Map<Class<?>, Object> values;
    private final PluginRegistry registry;
    private final Function<Class<?>, Optional<Object>> host;
    private final Map<Class<?>, Object> built = new HashMap<>();
    private final List<Class<?>> building = new ArrayList<>();

    public UiServiceFactory(List<String> uiPackages, Map<Class<?>, Object> values, PluginRegistry registry,
                            Function<Class<?>, Optional<Object>> host) {
        this.uiPackages = List.copyOf(uiPackages);
        this.values = Map.copyOf(values);
        this.registry = registry;
        this.host = host;
    }

    public static UiServiceFactory of(List<String> uiPackages, Map<Class<?>, Object> values) {
        return new UiServiceFactory(uiPackages, values, null, type -> Optional.ofNullable(values.get(type)));
    }

    public synchronized <T> T get(Class<T> type) {
        if (values.containsKey(type)) {
            return type.cast(values.get(type));
        }
        Object made = built.get(type);
        if (made != null) {
            return type.cast(made);
        }
        if (building.contains(type)) {
            throw new IllegalStateException("UI services depend on each other in a cycle: " + cycle(type));
        }
        building.add(type);
        try {
            T service = construct(type);
            built.put(type, service);
            return service;
        } finally {
            building.remove(type);
        }
    }

    public boolean builds(Class<?> type) {
        return !type.isInterface() && !Modifier.isAbstract(type.getModifiers())
                && uiPackages.stream().anyMatch(ui -> type.getPackageName().equals(ui)
                || type.getPackageName().startsWith(ui + "."));
    }

    private <T> T construct(Class<T> type) {
        Constructor<?>[] constructors = type.getConstructors();
        if (constructors.length != 1) {
            throw new IllegalStateException("Cannot build " + type.getName() + ": it needs exactly one public"
                    + " constructor, it has " + constructors.length);
        }
        Parameter[] parameters = constructors[0].getParameters();
        Object[] arguments = new Object[parameters.length];
        for (int i = 0; i < parameters.length; i++) {
            arguments[i] = argument(type, parameters[i]);
        }
        try {
            return type.cast(constructors[0].newInstance(arguments));
        } catch (InvocationTargetException e) {
            throw new IllegalStateException("Building " + type.getName() + " failed", e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot build " + type.getName(), e);
        }
    }

    private Object argument(Class<?> service, Parameter parameter) {
        Type type = parameter.getParameterizedType();
        if (rawOf(type) == Optional.class && argumentOf(type) instanceof Class<?> wanted) {
            return find(wanted);
        }
        if (rawOf(type) == Supplier.class && rawOf(argumentOf(type)) == Optional.class
                && argumentOf(argumentOf(type)) instanceof Class<?> wanted) {
            return (Supplier<Optional<Object>>) () -> find(wanted);
        }
        if (type instanceof Class<?> wanted && !wanted.isPrimitive()) {
            return find(wanted).orElseThrow(() -> missing(service, parameter, "nothing of type "
                    + wanted.getName() + " is a value, a UI service, in the plugin registry or in the host"));
        }
        throw missing(service, parameter, "only a class, Optional<X> or Supplier<Optional<X>> is looked up;"
                + " pass the service among the host's values instead");
    }

    private Optional<Object> find(Class<?> type) {
        if (DOORS.contains(type)) {
            return Optional.of(host.apply(type).orElseThrow(() -> new IllegalStateException("The host hands out no "
                    + type.getName() + " to its doors; the registry's is not read-checked")));
        }
        if (values.containsKey(type)) {
            return Optional.of(values.get(type));
        }
        if (builds(type)) {
            return Optional.of(get(type));
        }
        if (type == PluginRegistry.class) {
            return Optional.ofNullable(registry);
        }
        Optional<?> provided = registry == null ? Optional.empty() : registry.find(type);
        return provided.isPresent() ? Optional.of(provided.get()) : host.apply(type);
    }

    private String cycle(Class<?> again) {
        List<String> names = new ArrayList<>();
        building.subList(building.indexOf(again), building.size()).forEach(type -> names.add(type.getSimpleName()));
        names.add(again.getSimpleName());
        return String.join(" -> ", names);
    }

    private static IllegalStateException missing(Class<?> service, Parameter parameter, String why) {
        return new IllegalStateException("Cannot build " + service.getName() + ": parameter '" + parameter.getName()
                + "' (" + parameter.getParameterizedType().getTypeName() + "): " + why);
    }

    private static Type rawOf(Type type) {
        return type instanceof ParameterizedType generic ? generic.getRawType() : type;
    }

    private static Type argumentOf(Type type) {
        return type instanceof ParameterizedType generic && generic.getActualTypeArguments().length == 1
                ? generic.getActualTypeArguments()[0] : null;
    }
}
