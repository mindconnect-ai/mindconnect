package ai.mindconnect.agent.admin.ui.vectorstore;

import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.jackson.JsonMapperFactory;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** A runtime without vector stores gets an overview that says so in a sentence, not the registry's lookup error. */
class VectorStoreOverviewLoaderTest {

    @Test
    void without_vector_stores_the_overview_says_they_are_not_set_up() throws Exception {
        VectorStoreOverviewLoader loader = new VectorStoreOverviewLoader(null, null, null, runtimeWithoutServices());

        String page = new JsonMapperFactory(List.of()).create().writeValueAsString(loader.page(null));

        assertThat(page).contains(VectorStoreOverviewPage.NOT_INSTALLED).doesNotContain("No service provided");
    }

    private static LocalManagementRuntime runtimeWithoutServices() {
        return (LocalManagementRuntime) Proxy.newProxyInstance(LocalManagementRuntime.class.getClassLoader(),
                new Class<?>[] {LocalManagementRuntime.class}, (proxy, method, args) -> {
                    if (method.getName().equals("find")) {
                        return Optional.empty();
                    }
                    throw new IllegalStateException("No service provided: " + method.getName());
                });
    }
}
