package ai.mindconnect.extension.adapter.pg;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.extension.port.out.BrandActivationRepository;
import ai.mindconnect.extension.port.out.ExtensionActivationRepository;
import ai.mindconnect.extension.port.out.InstalledSeedRepository;
import ai.mindconnect.extension.plugin.ExtensionRepositoryFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The extensions' decisions in Postgres, on the data source their {@link PersistenceSetting} names: a row per
 * decision in {@code mc_extension_activation}, per bundled record a namespace got
 * in {@code mc_installed_seed}, per brand decision in {@code mc_extension_brand_activation}.
 */
public final class PgExtensionPlugin implements Plugin {

    /** The store this plugin keeps in Postgres, where its {@link PersistenceSetting} says {@code postgres}. */
    private static final String STORE = "extensions";

    @Override
    public String name() {
        return "extensions-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        PersistenceSetting persistence = registry.get(SettingService.class).get(PersistenceSetting.class, STORE);
        if (persistence.kind() != Persistence.POSTGRES) {
            return;
        }
        registry.provide(ExtensionRepositoryFactory.class, () -> stores(registry, registry.get(DataSourceService.class).sql(persistence.datasource(), registry.get(ObjectMapper.class))));
    }

    private static ExtensionRepositoryFactory stores(PluginRegistry registry, Sql sql) {
        ScopeSupplier scope = registry.get(ScopeSupplier.class);
        return new ExtensionRepositoryFactory() {
            @Override public ExtensionActivationRepository activations() {
                return new PgExtensionActivationRepository(sql, scope).initSchema();
            }
            @Override public InstalledSeedRepository installedSeeds() {
                return new PgInstalledSeedRepository(sql, scope).initSchema();
            }
            @Override public BrandActivationRepository brands() { return new PgBrandActivationRepository(sql).initSchema(); }
        };
    }
}
