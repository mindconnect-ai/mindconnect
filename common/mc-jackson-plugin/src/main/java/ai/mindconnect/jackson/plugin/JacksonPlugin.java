package ai.mindconnect.jackson.plugin;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * Provides the {@link JsonMapperFactory} with every contributed {@link Module}, and
 * the host's shared {@link ObjectMapper} built from it: {@code java.time} as ISO
 * text, then the host's {@link JsonMapperCustomizer}s in order.
 *
 * <p>Both are made when first asked for, after every plugin is installed: a
 * plugin contributes its modules in {@link Plugin#install}, and a module
 * contributed later than the first mapper is in no mapper.
 */
public final class JacksonPlugin implements Plugin {

    @Override
    public String name() {
        return "jackson";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(JsonMapperFactory.class, () -> new JsonMapperFactory(registry.all(Module.class)));
        registry.provide(ObjectMapper.class, () -> {
            var mapper = registry.get(JsonMapperFactory.class).builder().addModule(new JavaTimeModule())
                    .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
            for (JsonMapperCustomizer customizer : registry.all(JsonMapperCustomizer.class)) {
                mapper = customizer.customize(mapper);
            }
            return mapper.build();
        });
    }
}
