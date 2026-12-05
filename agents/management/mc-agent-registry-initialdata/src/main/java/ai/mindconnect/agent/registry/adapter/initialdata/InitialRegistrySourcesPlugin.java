package ai.mindconnect.agent.registry.adapter.initialdata;

import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.domain.RegistrySourceId;
import ai.mindconnect.agent.registry.port.out.RegistrySourceRepository;
import ai.mindconnect.agent.registry.port.out.RegistrySourceSeed;
import ai.mindconnect.initialdata.ImportInitialDataInstaller;
import ai.mindconnect.initialdata.InitialData;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.InputStream;
import java.util.List;

/**
 * Seeds every namespace with the registries the host ships, each once: one
 * JSON file per registry under {@code initial-data/registries/}, a stored
 * registry whose id is the file name (an {@code id} in the file is ignored
 * rather than trusted to agree with it). Which files those are the host says:
 * a Spring host resolves {@link #LOCATION}, a plain one names them.
 *
 * <p>A registry that is already configured is left as it is — an operator who
 * pinned a tag or disabled it keeps that. One that was deleted comes back on
 * the next start, which a deleted seed agent does not.
 */
public final class InitialRegistrySourcesPlugin implements Plugin {

    /** Where applications put their registries; a Spring host resolves it into the entries. */
    public static final String LOCATION = "classpath*:initial-data/registries/*.json";

    private final List<InitialData> entries;

    public InitialRegistrySourcesPlugin(List<InitialData> entries) {
        this.entries = entries;
    }

    @Override
    public String name() {
        return "registry-sources-initial";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.contribute(RegistrySourceSeed.class, sources -> seed(sources, registry.get(JsonMapperFactory.class)));
    }

    /** @return the ids of the registry files that were newly installed */
    List<String> seed(RegistrySourceRepository repository, JsonMapperFactory json) {
        ObjectMapper mapper = json.create();
        return new ImportInitialDataInstaller(
                id -> repository.findById(RegistrySourceId.of(id)).isPresent(),
                (id, entry) -> {
                    JsonNode tree;
                    try (InputStream in = entry.open()) {
                        tree = mapper.readTree(in);
                    }
                    if (!(tree instanceof ObjectNode object)) {
                        throw new IllegalArgumentException("A registry file has to be a JSON object");
                    }
                    object.put("id", id);
                    object.remove("version");
                    repository.save(mapper.treeToValue(object, RegistrySource.class));
                })
                .install(entries);
    }
}
