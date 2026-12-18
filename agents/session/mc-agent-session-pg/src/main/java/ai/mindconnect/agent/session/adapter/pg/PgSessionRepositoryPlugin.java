package ai.mindconnect.agent.session.adapter.pg;

import java.time.Clock;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.port.in.AccessFilterSupplier;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Sessions and their messages in the Postgres database the {@link Sql} works on, created on first use. */
public final class PgSessionRepositoryPlugin implements Plugin {

    /**
     * The store this plugin keeps in Postgres, where its {@link PersistenceSetting} says {@code postgres},
     * on the data source the setting names.
     */
    private static final String STORE = "sessions";

    @Override
    public String name() {
        return "session-repository-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        PersistenceSetting persistence = registry.get(SettingService.class).get(PersistenceSetting.class, STORE);
        if (persistence.kind() != Persistence.POSTGRES) {
            return;
        }
        Supplier<Sql> sql = () -> registry.get(DataSourceService.class).sql(persistence.datasource(),
                registry.get(ObjectMapper.class));
        registry.provide(SessionRepository.class,
                () -> new PgSessionRepository(sql.get(), registry.get(ScopeSupplier.class),
                        AccessFilterSupplier.installed(() -> registry.find(AccessFilterSupplier.class))).initSchema());
        registry.provide(SessionMessageRepository.class, () -> new PgSessionMessageRepository(sql.get(),
                registry.get(ScopeSupplier.class), Clock.systemUTC()).initSchema());
    }
}
