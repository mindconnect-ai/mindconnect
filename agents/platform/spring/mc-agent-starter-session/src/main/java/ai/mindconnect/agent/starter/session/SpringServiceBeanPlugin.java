package ai.mindconnect.agent.starter.session;

import java.util.List;
import java.util.Objects;

import org.springframework.context.ApplicationContext;

import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The application's service beans the runtime may see, listed by type: each one a service of the registry,
 * fetched from the context when it is first asked for, so an offered bean may itself need the runtime.
 */
public final class SpringServiceBeanPlugin implements Plugin {

    private final String name;
    private final ApplicationContext context;
    private final List<Class<?>> types;

    public SpringServiceBeanPlugin(String name, ApplicationContext context, Class<?>... types) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A SpringServiceBeanPlugin needs a name, such as \"office-services\"");
        }
        if (types.length == 0) {
            throw new IllegalArgumentException("SpringServiceBeanPlugin " + name + " lists no bean type");
        }
        this.name = name;
        this.context = Objects.requireNonNull(context, "context");
        this.types = List.of(types);
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String implementation() {
        return "spring";
    }

    @Override
    public void install(PluginRegistry registry) {
        types.forEach(type -> provideBean(registry, type));
    }

    private <T> void provideBean(PluginRegistry registry, Class<T> type) {
        registry.provide(type, () -> context.getBean(type));
    }
}
