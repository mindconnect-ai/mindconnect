package ai.mindconnect.agent.starter.session.setting;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.env.MockEnvironment;

import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.SharedSetting;

/**
 * The settings the Spring side reads before the runtime is built resolve as the property
 * expressions they replace did: the key, the former key, the default.
 */
class PropertySettingTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "-", value = {
            // new key  | former key | what the stores are
            "-          | -          | FILE",
            "file       | -          | FILE",
            "postgres   | -          | POSTGRES",
            "memory     | -          | MEMORY",
            "-          | file       | FILE",
            "-          | postgres   | POSTGRES",
            "-          | memory     | MEMORY",
            // The new key wins over the former one, as ${kind:${persistence:file}} did.
            "file       | postgres   | FILE",
            "postgres   | file       | POSTGRES"})
    void the_persistence_is_the_new_key_else_the_former_one_else_files(String kind, String former, Persistence expected) {
        MockEnvironment environment = new MockEnvironment();
        if (kind != null) {
            environment.setProperty("mindconnect.persistence.kind", kind);
        }
        if (former != null) {
            environment.setProperty("mindconnect.persistence", former);
        }
        assertThat(PropertySetting.persistence(environment)).isEqualTo(expected);
    }

    @Test
    void the_namespace_is_the_property_else_local() {
        assertThat(PropertySetting.read(new MockEnvironment(), SharedSetting.NAMESPACE)).isEqualTo("local");
        assertThat(PropertySetting.read(new MockEnvironment().withProperty("mindconnect.namespace", "acme"),
                SharedSetting.NAMESPACE)).isEqualTo("acme");
    }

    @Test
    void the_data_directory_is_the_property_else_data() {
        assertThat(PropertySetting.read(new MockEnvironment(), InstallationSetting.DATA_DIRECTORY))
                .isEqualTo(Path.of("data"));
        assertThat(PropertySetting.read(new MockEnvironment().withProperty("mindconnect.data.base-dir", "/srv/mc"),
                InstallationSetting.DATA_DIRECTORY)).isEqualTo(Path.of("/srv/mc"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "mindconnect.unrelated=x               | true  | false",
            "mindconnect.persistence.kind=file     | true  | false",
            "mindconnect.persistence=file          | true  | false",
            "mindconnect.persistence.kind=postgres | false | true",
            "mindconnect.persistence=postgres      | false | true",
            "mindconnect.persistence.kind=memory   | false | false",
            "mindconnect.persistence=memory        | false | false"})
    void a_configuration_applies_for_its_persistence(String property, boolean onFiles, boolean inPostgres) {
        new ApplicationContextRunner().withUserConfiguration(OnFiles.class, InPostgres.class, AsBefore.class)
                .withPropertyValues(property)
                .run(context -> {
                    assertThat(context.containsBean("onFiles")).isEqualTo(onFiles);
                    assertThat(context.containsBean("inPostgres")).isEqualTo(inPostgres);
                    // The same as the expression every starter carried before.
                    assertThat(context.containsBean("onFilesAsBefore")).isEqualTo(onFiles);
                    assertThat(context.containsBean("inPostgresAsBefore")).isEqualTo(inPostgres);
                });
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnPersistence(Persistence.FILE)
    static class OnFiles {
        @Bean
        String onFiles() {
            return "files";
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class AsBefore {
        @Bean
        @ConditionalOnExpression("'${mindconnect.persistence.kind:${mindconnect.persistence:file}}' == 'file'")
        String onFilesAsBefore() {
            return "files";
        }

        @Bean
        @ConditionalOnExpression("'${mindconnect.persistence.kind:${mindconnect.persistence:file}}' == 'postgres'")
        String inPostgresAsBefore() {
            return "postgres";
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class InPostgres {
        @Bean
        @ConditionalOnPersistence(Persistence.POSTGRES)
        String inPostgres() {
            return "postgres";
        }
    }
}
