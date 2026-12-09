package ai.mindconnect.agent.starter.namespace;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/** The vector stores' purge comes with the starter, and a host without stores still starts and purges. */
class VectorStorePurgeAutoConfigurationTest {

    @Test
    void the_purge_is_there_and_tolerates_a_host_without_vector_stores() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(VectorStorePurgeAutoConfiguration.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasBean("vectorStorePurge");
                    assertThatCode(() -> context.getBean(NamespacePurge.class).purge(new Namespace("gone")))
                            .doesNotThrowAnyException();
                });
    }
}
