package ai.mindconnect.agent.registry.adapter.pg;

import ai.mindconnect.plugin.setting.SharedSetting;
import java.util.List;

import ai.mindconnect.agent.registry.port.out.RegistrySourceRepository;
import ai.mindconnect.agent.registry.port.out.RegistrySourceSeed;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;

/**
 * The registry sources in Postgres, a row per registry in {@code mc_registry_source} on the registry's
 * {@link Sql}, in the namespace of the call. A namespace without rows takes over the files it kept
 * under {@code <data.base-dir>/<namespace>/system/registries/} the first time it is used — read
 * directly, the file store is never opened.
 */
public final class PgRegistrySourcePlugin implements Plugin {


    /** Where the store on files keeps a namespace's registries, below the namespace's folder. */
    private static final String FILES = "system/registries";

    @Override
    public String name() {
        return "registry-sources-pg";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(SharedSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(RegistrySourceRepository.class,
                () -> new PgRegistrySourceRepository(registry.get(Sql.class), registry.get(ScopeSupplier.class)).initSchema());
        // Before the other seeds: what the files kept comes first.
        registry.contribute(RegistrySourceSeed.class, sources -> {
            if (sources instanceof PgRegistrySourceRepository pgRegistrySourceRepository) {
                pgRegistrySourceRepository.importFiles(registry.setting(SharedSetting.DATA_DIRECTORY)
                        .resolve(registry.get(ScopeSupplier.class).namespace().value()).resolve(FILES));
            }
        });
    }
}
