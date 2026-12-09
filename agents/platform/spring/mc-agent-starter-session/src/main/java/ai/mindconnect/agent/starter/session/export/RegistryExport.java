package ai.mindconnect.agent.starter.session.export;

import java.util.function.Function;

import org.springframework.beans.factory.support.AbstractBeanDefinition;

import ai.mindconnect.plugin.PluginRegistry;

/**
 * One service of the runtime's plugin registry that the application's own beans inject: the bean of
 * that name and type is the registry's service, asked when the bean is first wanted.
 *
 * @param name          the bean's name
 * @param type          the type the bean is injected as, and every type above it
 * @param lookup        how the service is found in the registry
 * @param yields        whether an application bean of the type takes its place
 * @param destroyMethod what the context calls when it closes; inferred ({@code close}, {@code shutdown})
 *                      as for a {@code @Bean} method, empty for nothing
 */
public record RegistryExport(String name, Class<?> type, Function<PluginRegistry, ?> lookup, boolean yields,
                             String destroyMethod) {

    /** The registry's service of the type, under the name. */
    public static RegistryExport of(String name, Class<?> type) {
        return new RegistryExport(name, type, registry -> registry.get(type), false,
                AbstractBeanDefinition.INFER_METHOD);
    }

    /** A bean of the type, found in the registry some other way: a concrete class, or nothing at all. */
    public static <T> RegistryExport of(String name, Class<T> type, Function<PluginRegistry, ? extends T> lookup) {
        return new RegistryExport(name, type, lookup, false, AbstractBeanDefinition.INFER_METHOD);
    }

    /** The same, unless the application defines a bean of the type itself. */
    public RegistryExport unlessPresent() {
        return new RegistryExport(name, type, lookup, true, destroyMethod);
    }

    /** The same, closed with the context by the method named. */
    public RegistryExport closedBy(String method) {
        return new RegistryExport(name, type, lookup, yields, method);
    }
}
