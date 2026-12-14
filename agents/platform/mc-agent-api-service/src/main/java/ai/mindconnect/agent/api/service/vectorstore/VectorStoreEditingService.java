package ai.mindconnect.agent.api.service.vectorstore;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexView;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.domain.VectorStoreSpec;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * Creating stores and keeping indexes the way this installation does it, for the REST API
 * ({@link VectorStoreApiService}) and the admin screens alike: an index is shown without its password and saved
 * keeping the stored one where none is given.
 *
 * <p>Vector stores are optional in a host application: without them every method throws
 * {@link NotConfiguredException}.
 */
public class VectorStoreEditingService {

    /** What a password is shown as. */
    private static final String MASK = "***";

    private final ManagementRuntime runtime;

    public VectorStoreEditingService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    /** Made from {@code template}, the default where it is null; empty only if the store vanished at once. */
    public Optional<VectorStoreDefinition> createStore(String name, String template) {
        VectorStoreService stores = vectorStoreService();
        stores.getOrCreate(name.trim(), VectorStoreSpec.of().withTemplate(template));
        return stores.findDefinition(name.trim());
    }

    /** Each without its password, shown as {@code ***} where it has one. */
    public List<IndexView> indexes() {
        return vectorStoreService().findIndexes().stream().map(VectorStoreEditingService::withoutPassword).toList();
    }

    public Optional<IndexView> index(String name) {
        return vectorStoreService().findIndex(name).map(VectorStoreEditingService::withoutPassword);
    }

    /** A missing or masked password keeps the one stored under that name; one without a URL keeps none. */
    public IndexView saveIndex(IndexDefinition index) {
        VectorStoreService stores = vectorStoreService();
        if (index.url().isEmpty()) {
            index = index.withPassword(null);
        } else if (index.password().isEmpty() || index.password().get().equals(MASK)) {
            index = index.withPassword(stores.findIndex(index.name()).filter(i -> !i.builtIn())
                    .flatMap(i -> i.definition().password()).orElse(null));
        }
        return withoutPassword(stores.saveIndex(index));
    }

    private static IndexView withoutPassword(IndexView view) {
        IndexDefinition definition = view.definition();
        return new IndexView(definition.withPassword(definition.password().map(p -> MASK).orElse(null)),
                view.builtIn(), view.location());
    }

    private VectorStoreService vectorStoreService() {
        return runtime.find(VectorStoreService.class).orElseThrow(() -> new NotConfiguredException("Vector stores"));
    }
}
