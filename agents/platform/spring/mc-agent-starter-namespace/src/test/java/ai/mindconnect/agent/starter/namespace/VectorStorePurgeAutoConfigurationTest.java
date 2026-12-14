package ai.mindconnect.agent.starter.namespace;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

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

    /** The checked stores ask for a manager of the purged namespace, which the system is; the namespace is not entered. */
    @Test
    void the_stores_are_purged_as_the_system() {
        Namespace gone = new Namespace("gone");
        Namespace elsewhere = new Namespace("elsewhere");
        ThreadBoundScopeSupplier scope = ThreadBoundScopeSupplier.strict();
        List<Scope> purgedIn = new ArrayList<>();
        VectorStoreService stores = mock(VectorStoreService.class);
        doAnswer(call -> purgedIn.add(scope.get())).when(stores).purge(any());

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(VectorStorePurgeAutoConfiguration.class))
                .withBean(ScopeSupplier.class, () -> scope)
                .withBean(VectorStoreService.class, () -> stores)
                .run(context -> scope.runIn(Scope.of(elsewhere, UserId.of("creator")),
                        () -> context.getBean(NamespacePurge.class).purge(gone)));

        assertThat(purgedIn).containsExactly(Scope.system(elsewhere));
    }
}
