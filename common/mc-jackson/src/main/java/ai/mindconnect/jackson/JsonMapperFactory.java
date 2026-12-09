package ai.mindconnect.jackson;

import java.util.List;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;

/**
 * Where every {@link ObjectMapper} of an installation comes from, so that every
 * one knows the Jackson modules the installation brings — the ids of the agents
 * among them. A mapper built by hand misses a module without a word: an id is
 * then written as an object, and nothing fails.
 *
 * <p>The modules are given, not looked up: inside a runtime they are what its
 * plugins contribute ({@code JacksonPlugin} in mc-jackson-plugin).
 *
 * <p>Two things every mapper has besides: the {@link ConventionJsonModule}, ahead of the
 * given modules so that their explicit registrations win, and unknown properties are
 * ignored — a document written by a newer version, or carrying a property that is computed
 * on writing, still reads. Nothing else is set: each caller keeps the features it chose,
 * because mappers that differ today write different JSON, and that JSON is stored.
 */
public final class JsonMapperFactory {

    private final List<Module> modules;

    public JsonMapperFactory(List<? extends Module> modules) {
        this.modules = List.copyOf(modules);
    }

    /** A mapper with Jackson's defaults, the convention and the modules. */
    public ObjectMapper create() {
        return builder().build();
    }

    /** A mapper over another format, such as YAML, with the convention and the modules. */
    public ObjectMapper create(JsonFactory format) {
        return new ObjectMapper(format)
                .registerModule(new ConventionJsonModule())
                .registerModules(modules)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    /** For a caller that sets more: Jackson's defaults, the convention and the modules, the rest is the caller's. */
    public JsonMapper.Builder builder() {
        return JsonMapper.builder()
                .addModule(new ConventionJsonModule())
                .addModules(modules)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }
}
