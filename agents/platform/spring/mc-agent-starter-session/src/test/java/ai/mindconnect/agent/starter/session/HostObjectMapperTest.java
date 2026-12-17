package ai.mindconnect.agent.starter.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The application's {@link ObjectMapper} stays the application's: Spring Boot's, made as {@code spring.jackson.*}
 * says, or a bean of its own; the runtime's mapper, which the starter's controllers and converters write with, is
 * the same whatever the application sets.
 */
class HostObjectMapperTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.withHome(new Namespace("test"));

    /** What a body of the REST API could be: its property names show which mapper wrote it. */
    record Probe(String someValue) { }

    @TempDir
    Path dataDirectory;

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SessionAutoConfiguration.class, JacksonAutoConfiguration.class))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory)
                .withBean(ScopeSupplier.class, () -> SCOPE);
    }

    @Test
    void spring_jackson_properties_shape_the_applications_mapper_and_not_the_runtimes() {
        runner().withPropertyValues("spring.jackson.property-naming-strategy=SNAKE_CASE").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(write(context.getBean(ObjectMapper.class))).isEqualTo("{\"some_value\":\"x\"}");
            assertThat(write(runtimeMapper(context))).isEqualTo("{\"someValue\":\"x\"}");
            assertThat(runtimeMapper(context)).isSameAs(context.getBean(PluginRegistry.class).get(ObjectMapper.class));
        });
    }

    @Test
    void an_application_defines_its_own_mapper_and_the_runtime_keeps_its_own() {
        ObjectMapper own = new ObjectMapper().setPropertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE);
        runner().withBean(ObjectMapper.class, () -> own).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(ObjectMapper.class)).isSameAs(own);
            assertThat(write(runtimeMapper(context))).isEqualTo("{\"someValue\":\"x\"}");
        });
    }

    private static ObjectMapper runtimeMapper(ApplicationContext context) {
        return context.getBean(SessionAutoConfiguration.OBJECT_MAPPER, ObjectMapper.class);
    }

    private static String write(ObjectMapper mapper) throws Exception {
        return mapper.writeValueAsString(new Probe("x"));
    }
}
