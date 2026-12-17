package ai.mindconnect.agent.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.web.SecurityFilterChain;

import ai.mindconnect.agent.security.ApiAuthentication;
import ai.mindconnect.agent.security.MindconnectSecurityAutoConfiguration;
import ai.mindconnect.agent.security.UserRecorder;
import ai.mindconnect.agent.starter.file.FilePersistenceAutoConfiguration;
import ai.mindconnect.agent.starter.postgres.PostgresPersistenceAutoConfiguration;
import ai.mindconnect.agent.starter.session.SessionAutoConfiguration;

/**
 * The security configuration is there where the persistence starter of the installation's kind keeps the
 * users — on files with {@code mc-agent-starter-file}, in Postgres with {@code mc-agent-starter-postgres} —
 * and away under memory or without that starter, as it was while those starters lifted the users into the
 * context. Only bean definitions are looked at: nothing is made, no database is asked.
 */
class SecurityWhereUsersAreKeptTest {

    @TempDir
    Path dataDirectory;

    @ParameterizedTest
    @CsvSource({
            "file,     ,         true",
            "file,     file,     false",
            "postgres, ,         true",
            "postgres, postgres, false",
            "memory,   ,         false"})
    void the_security_configuration_is_there_where_a_starter_keeps_the_users(String persistence, String withoutStarter,
                                                                             boolean expected) {
        List<Class<?>> configurations = new ArrayList<>(List.of(FilePersistenceAutoConfiguration.class,
                PostgresPersistenceAutoConfiguration.class, SessionAutoConfiguration.class,
                MindconnectSecurityAutoConfiguration.class));
        Class<?> hidden = withoutStarter == null ? Void.class
                : withoutStarter.equals("file") ? FilePersistenceAutoConfiguration.class : PostgresPersistenceAutoConfiguration.class;
        configurations.remove(hidden);
        new WebApplicationContextRunner()
                .withClassLoader(new FilteredClassLoader(hidden))
                .withConfiguration(AutoConfigurations.of(configurations.toArray(Class<?>[]::new)))
                .withPropertyValues("mindconnect.data.base-dir=" + dataDirectory,
                        "mindconnect.datasource.url=jdbc:postgresql://localhost:1/none",
                        "mindconnect.persistence.kind=" + persistence)
                .withBean(LazyInitializationBeanFactoryPostProcessor.class, LazyInitializationBeanFactoryPostProcessor::new)
                .withInitializer(SecurityWhereUsersAreKeptTest::withoutStartUpWork)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBeanNamesForType(ApiAuthentication.class)).hasSize(expected ? 1 : 0);
                    assertThat(context.getBeanNamesForType(UserRecorder.class)).hasSize(expected ? 1 : 0);
                    assertThat(context.getBeanNamesForType(SecurityFilterChain.class))
                            .as("the version's chain never stands alone, in the place of Spring Boot's default chain")
                            .isEmpty();
                });
    }

    /** What runs once the context is up would build the runtime; the bean definitions are all this asks. */
    private static void withoutStartUpWork(ConfigurableApplicationContext context) {
        context.addBeanFactoryPostProcessor(
                factory -> ((BeanDefinitionRegistry) factory).removeBeanDefinition("runtimeStart"));
    }
}
